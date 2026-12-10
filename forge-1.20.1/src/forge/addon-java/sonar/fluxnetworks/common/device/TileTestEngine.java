package sonar.fluxnetworks.common.device;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.network.NetworkHooks;
import sonar.fluxnetworks.api.FluxCapabilities;
import sonar.fluxnetworks.api.energy.BigNumber;
import sonar.fluxnetworks.api.energy.IFNEnergyStorage;
import sonar.fluxnetworks.common.connection.FluxNetworkData;
import sonar.fluxnetworks.common.connection.TestEngineMenu;
import sonar.fluxnetworks.common.device.energy.TestEngineOutputScheduler;
import sonar.fluxnetworks.common.device.energy.TestEngineOutputScheduler.ContainerTarget;
import sonar.fluxnetworks.common.device.energy.UltimateEnergyStorage;
import sonar.fluxnetworks.common.device.energy.container.ContainerState;
import sonar.fluxnetworks.common.integration.energy.MekanismEnergyTarget;
import sonar.fluxnetworks.register.RegistryBlockEntityTypes;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.function.Consumer;

public final class TileTestEngine extends BlockEntity implements MenuProvider {

    private static final String NBT_AUTHORIZED = "authorized";
    private static final String NBT_ENABLED = "enabled";
    private static final String NBT_OUTPUT_PER_TICK = "output_per_tick";
    private static final String NBT_NEXT_START_SIDE = "next_start_side";
    private static final String NBT_LAST_TICK_OUTPUT = "last_tick_output";
    private static final String NBT_ENERGY = "energy";
    private static final String NBT_NETWORK_ID = "network_id";

    private static final BlockEntityTicker<TileTestEngine> SERVER_TICKER =
            (level, pos, state, engine) -> engine.serverTick();

    private final UltimateEnergyStorage mEnergy = new UltimateEnergyStorage();
    private boolean mAuthorized;
    private boolean mEnabled;
    private final BigNumber mOutputPerTick = new BigNumber(0);
    private int mNextStartSide;
    private BigNumber mLastTickOutput = new BigNumber(0);
    private int mNetworkId;
    private boolean mDispatchingExternalEnergy;

    public TileTestEngine(BlockPos pos, BlockState state) {
        super(RegistryBlockEntityTypes.TEST_ENGINE.get(), pos, state);
    }

    @Nullable
    @SuppressWarnings("unchecked")
    public static <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level) {
        return level.isClientSide ? null : (BlockEntityTicker<T>) SERVER_TICKER;
    }

    private TestEngineOutputScheduler.Target[] findTargets(@Nullable ContainerTarget[] excludedBigNumberTargets) {
        TestEngineOutputScheduler.Target[] targets = new TestEngineOutputScheduler.Target[6];
        if (!canOutput()) return targets;
        for (Direction direction : Direction.values()) {
            int side = direction.get3DDataValue();
            if (excludedBigNumberTargets == null || excludedBigNumberTargets[side] == null) {
                targets[side] = findTarget(direction);
            }
        }
        return targets;
    }

    private ContainerTarget[] findContainerTargets() {
        ContainerTarget[] targets = new ContainerTarget[6];
        if (!canOutput()) return targets;
        if (mNetworkId > 0) {
            var network = FluxNetworkData.getNetwork(mNetworkId);
            if (network.isValid()) {
                targets[0] = network::addEnergyContainer;
                return targets;
            }
        }
        for (Direction direction : Direction.values()) {
            var storage = getBlockEntity(worldPosition.relative(direction)).map(entity ->
                    entity.getCapability(FluxCapabilities.BIG_NUMBER_ENERGY, direction.getOpposite()).orElse(null))
                    .orElse(null);
            if (storage != null && storage.canReceive()) {
                targets[direction.get3DDataValue()] = guardContainerTarget(storage::receiveEnergy);
            }
        }
        return targets;
    }

    private boolean canOutput() {
        return mAuthorized && mEnabled && !mOutputPerTick.isEmpty() && level != null;
    }

    private void serverTick() {
        if (mDispatchingExternalEnergy) return;
        BigNumber transferred = new BigNumber(0);
        if (canOutput()) {
            int startSide = mNextStartSide;
            ContainerTarget[] containerTargets = findContainerTargets();
            if (hasTarget(containerTargets)) {
                TestEngineOutputScheduler.ContainerResult result = TestEngineOutputScheduler.transferToContainer(
                        mOutputPerTick, true, true, startSide, containerTargets);
                transferred = result.transferred();
                mNextStartSide = result.nextStartSide();
            }
            if (!hasValidNetwork() && transferred.compareTo(mOutputPerTick) < 0) {
                BigNumber remaining = mOutputPerTick.deepCopy();
                remaining.subtract(transferred);
                TestEngineOutputScheduler.Result result = TestEngineOutputScheduler.transferGenerated(
                        true, true, remaining, startSide, findTargets(containerTargets));
                transferred.addEnergy(result.transferred());
                mNextStartSide = result.nextStartSide();
            }
        }

        if (mLastTickOutput.compareTo(transferred) != 0) {
            mLastTickOutput = transferred;
            setChanged();
        }
    }

    private static boolean hasTarget(Object[] targets) {
        for (Object target : targets) {
            if (target != null) return true;
        }
        return false;
    }

    private boolean hasValidNetwork() {
        return mNetworkId > 0 && FluxNetworkData.getNetwork(mNetworkId).isValid();
    }

    @Nullable
    private TestEngineOutputScheduler.Target findTarget(Direction direction) {
        BlockPos targetPos = worldPosition.relative(direction);
        Direction targetSide = direction.getOpposite();

        boolean mekanismTarget = "mekanism".equals(BuiltInRegistries.BLOCK
                .getKey(level.getBlockState(targetPos).getBlock()).getNamespace());
        if (mekanismTarget && ModList.get().isLoaded("mekanism")) {
            TestEngineOutputScheduler.Target strictEnergy = MekanismEnergyTarget.find(level, targetPos, targetSide);
            if (strictEnergy != null) return guardTarget(strictEnergy);
            var forgeEnergy = getBlockEntity(targetPos).map(entity ->
                    entity.getCapability(ForgeCapabilities.ENERGY, targetSide).orElse(null)).orElse(null);
            if (forgeEnergy != null) {
                return guardTarget((amount, simulate) -> forgeEnergy.receiveEnergy(
                        (int) Math.min(amount, Integer.MAX_VALUE), simulate));
            }
        }

        IFNEnergyStorage fnEnergy = getBlockEntity(targetPos).map(entity ->
                entity.getCapability(FluxCapabilities.FN_ENERGY_STORAGE, targetSide).orElse(null)).orElse(null);
        if (fnEnergy != null) return guardTarget(fnEnergy::receiveEnergyL);
        var forgeEnergy = getBlockEntity(targetPos).map(entity ->
                entity.getCapability(ForgeCapabilities.ENERGY, targetSide).orElse(null)).orElse(null);
        if (forgeEnergy == null) return null;
        return guardTarget((amount, simulate) -> forgeEnergy.receiveEnergy(
                (int) Math.min(amount, Integer.MAX_VALUE), simulate));
    }

    private TestEngineOutputScheduler.Target guardTarget(TestEngineOutputScheduler.Target target) {
        return (amount, simulate) -> {
            if (mDispatchingExternalEnergy) return 0;
            mDispatchingExternalEnergy = true;
            try {
                return target.receive(amount, simulate);
            } finally {
                mDispatchingExternalEnergy = false;
            }
        };
    }

    private ContainerTarget guardContainerTarget(ContainerTarget target) {
        return (amount, simulate) -> {
            if (mDispatchingExternalEnergy) return new BigNumber(0);
            mDispatchingExternalEnergy = true;
            try {
                return target.receive(amount, simulate);
            } finally {
                mDispatchingExternalEnergy = false;
            }
        };
    }

    public void openMenu(Player player) {
        if (level == null || level.isClientSide || !canPlayerAccess(player)) return;
        Consumer<FriendlyByteBuf> writer = buffer -> {
            buffer.writeBlockPos(worldPosition);
            buffer.writeBoolean(mEnabled);
            ContainerState.STREAM_CODEC.encode(buffer, mOutputPerTick.toContainerState());
            buffer.writeBoolean(mAuthorized);
            ContainerState.STREAM_CODEC.encode(buffer, mLastTickOutput.toContainerState());
            ContainerState.STREAM_CODEC.encode(buffer, getNeighborReceivable().toContainerState());
            ContainerState.STREAM_CODEC.encode(buffer, mEnergy.getContainer().toContainerState());
            buffer.writeInt(mNetworkId);
        };
        NetworkHooks.openScreen((ServerPlayer) player, this, writer);
    }

    @Nonnull
    @Override
    public Component getDisplayName() {
        return Component.translatable("block.fluxnetworks.test_engine");
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int containerId, Inventory inventory, Player player) {
        return new TestEngineMenu(containerId, inventory, this);
    }

    public void applyAuthorizedFromItemStack(net.minecraft.world.item.ItemStack stack) {
        mAuthorized = sonar.fluxnetworks.common.item.TestEngineItem.isAuthorized(stack);
        setChanged();
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.putBoolean(NBT_AUTHORIZED, mAuthorized);
        tag.putBoolean(NBT_ENABLED, mEnabled);
        tag.put(NBT_OUTPUT_PER_TICK, mOutputPerTick.toContainerState().toTag());
        tag.putInt(NBT_NEXT_START_SIDE, mNextStartSide);
        tag.put(NBT_LAST_TICK_OUTPUT, mLastTickOutput.toContainerState().toTag());
        tag.put(NBT_ENERGY, mEnergy.getContainer().toContainerState().toTag());
        tag.putInt(NBT_NETWORK_ID, mNetworkId);
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        mAuthorized = tag.getBoolean(NBT_AUTHORIZED);
        mEnabled = tag.getBoolean(NBT_ENABLED);
        if (tag.contains(NBT_OUTPUT_PER_TICK, Tag.TAG_COMPOUND)) {
            mOutputPerTick.fromContainerState(ContainerState.fromTag(tag.getCompound(NBT_OUTPUT_PER_TICK)));
        }
        mNextStartSide = Math.floorMod(tag.getInt(NBT_NEXT_START_SIDE), 6);
        mLastTickOutput = parseBigNumber(tag, NBT_LAST_TICK_OUTPUT);
        if (tag.contains(NBT_ENERGY, Tag.TAG_COMPOUND)) {
            mEnergy.getContainer().fromContainerState(ContainerState.fromTag(tag.getCompound(NBT_ENERGY)));
        }
        mNetworkId = tag.getInt(NBT_NETWORK_ID);
    }

    public void applyConfiguration(boolean enabled, ContainerState outputPerTickState, int networkId) {
        mOutputPerTick.fromContainerState(outputPerTickState);
        mEnabled = enabled;
        mNetworkId = networkId;
        setChanged();
    }

    /**
     * Binary-compatible 8.0.x entry point. The client state is intentionally
     * ignored because internal generator energy is owned by the server.
     */
    @Deprecated
    public void applyConfiguration(boolean enabled, ContainerState outputPerTickState,
                                   ContainerState ignoredClientState, int networkId) {
        applyConfiguration(enabled, outputPerTickState, networkId);
    }

    public boolean isAuthorized() { return mAuthorized; }
    public boolean isEnabled() { return mEnabled; }
    public BigNumber getOutputPerTick() { return mOutputPerTick.deepCopy(); }
    public int getNextStartSide() { return mNextStartSide; }
    public BigNumber getLastTickOutput() { return mLastTickOutput.deepCopy(); }

    public BigNumber getNeighborReceivable() {
        ContainerTarget[] containerTargets = findContainerTargets();
        BigNumber receivable = TestEngineOutputScheduler.previewContainer(mOutputPerTick, mAuthorized, mEnabled,
                mNextStartSide, containerTargets);
        if (!hasValidNetwork() && receivable.compareTo(mOutputPerTick) < 0) {
            BigNumber remaining = mOutputPerTick.deepCopy();
            remaining.subtract(receivable);
            receivable.addEnergy(TestEngineOutputScheduler.previewGenerated(mAuthorized, mEnabled, remaining,
                    mNextStartSide, findTargets(containerTargets)));
        }
        return receivable;
    }

    public ContainerState getEnergyState() { return mEnergy.getContainer().toContainerState(); }
    public UltimateEnergyStorage getEnergyStorage() { return mEnergy; }
    public int getNetworkId() { return mNetworkId; }
    public void setNetworkId(int networkId) {
        if (mNetworkId != networkId) {
            mNetworkId = networkId;
            setChanged();
        }
    }

    public boolean canPlayerAccess(Player player) {
        if (mNetworkId <= 0) return true;
        var network = FluxNetworkData.getNetwork(mNetworkId);
        return network.isValid() && network.canPlayerAccess(player);
    }

    private static BigNumber parseBigNumber(CompoundTag tag, String key) {
        if (tag.contains(key, Tag.TAG_COMPOUND)) {
            BigNumber value = new BigNumber(0);
            value.fromContainerState(ContainerState.fromTag(tag.getCompound(key)));
            return value;
        }
        if (tag.contains(key, Tag.TAG_STRING)) {
            try {
                return new BigNumber(tag.getString(key));
            } catch (NumberFormatException ignored) {
                return new BigNumber(0);
            }
        }
        return BigNumber.valueOf(tag.getLong(key));
    }

    private java.util.Optional<BlockEntity> getBlockEntity(BlockPos pos) {
        return level == null ? java.util.Optional.empty() : java.util.Optional.ofNullable(level.getBlockEntity(pos));
    }
}
