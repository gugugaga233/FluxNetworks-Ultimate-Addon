package sonar.fluxnetworks.common.device;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.energy.IEnergyStorage;
import sonar.fluxnetworks.api.FluxCapabilities;
import sonar.fluxnetworks.api.FluxConstants;
import sonar.fluxnetworks.api.energy.IFNEnergyStorage;
import sonar.fluxnetworks.api.energy.IBigNumberEnergyStorage;
import sonar.fluxnetworks.common.util.FluxGuiStack;
import sonar.fluxnetworks.register.RegistryBlockEntityTypes;
import sonar.fluxnetworks.register.RegistryBlocks;
import sonar.fluxnetworks.api.energy.BigNumber;
import sonar.fluxnetworks.common.device.energy.container.ContainerState;
import sonar.fluxnetworks.register.RegistryItems;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.math.BigInteger;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class TileUltimateFluxStorage extends TileFluxStorage {

    private static final String SAVED_DATA_ID_KEY = "ultimate_saved_data_id";
    private UUID savedDataId;
    private boolean savedDataAttached;
    private boolean loadedEmbeddedState;
    private long missingStateFallbackEnergy;

    public TileUltimateFluxStorage(@Nonnull BlockPos pos, @Nonnull BlockState state) {
        super(RegistryBlockEntityTypes.ULTIMATE_FLUX_STORAGE.get(), pos, state,
                new FluxStorageHandler.Ultimate());
        getUltimateHandler().setExternalizedPersistence(true);
    }

    @Override
    protected void onFirstTick() {
        ensureSavedDataAttached();
        super.onFirstTick();
    }

    @Override
    public void writeCustomTag(@Nonnull CompoundTag tag, byte type) {
        if (type == FluxConstants.NBT_SAVE_ALL && level instanceof ServerLevel) {
            ensureSavedDataAttached();
        }
        super.writeCustomTag(tag, type);
        if (type == FluxConstants.NBT_SAVE_ALL && savedDataId != null
                && level instanceof ServerLevel) {
            tag.putUUID(SAVED_DATA_ID_KEY, savedDataId);
        }
    }

    @Override
    public void readCustomTag(@Nonnull CompoundTag tag, byte type) {
        if (type == FluxConstants.NBT_SAVE_ALL) {
            savedDataId = tag.hasUUID(SAVED_DATA_ID_KEY) ? tag.getUUID(SAVED_DATA_ID_KEY) : null;
            loadedEmbeddedState = UltimateFluxStorageHandler.hasPersistentState(tag);
            missingStateFallbackEnergy = Math.max(0L, tag.getLong(FluxConstants.ENERGY));
        }
        super.readCustomTag(tag, type);
    }

    @Override
    public void onChunkUnloaded() {
        detachSavedData(false);
        super.onChunkUnloaded();
    }

    @Override
    public void setRemoved() {
        boolean blockWasBroken = level != null && level.isLoaded(worldPosition)
                && !level.getBlockState(worldPosition).is(RegistryBlocks.ULTIMATE_FLUX_STORAGE.get());
        detachSavedData(blockWasBroken);
        super.setRemoved();
    }

    private void ensureSavedDataAttached() {
        if (savedDataAttached || !(level instanceof ServerLevel serverLevel)) return;
        UltimateFluxStorageSavedData data = UltimateFluxStorageSavedData.get(serverLevel);
        boolean durableStateExists = data.contains(savedDataId);
        UltimateFluxStorageHandler handler = getUltimateHandler().getUltimateHandler();
        if (!durableStateExists && !loadedEmbeddedState && missingStateFallbackEnergy > 0
                && handler.getContainer().isEmpty()) {
            handler.setEnergy(java.math.BigInteger.valueOf(missingStateFallbackEnergy));
        }
        savedDataId = data.attach(savedDataId, savedDataOwner(), handler);
        savedDataAttached = true;
        loadedEmbeddedState = false;
        missingStateFallbackEnergy = 0L;
    }

    private void detachSavedData(boolean remove) {
        if (!savedDataAttached || savedDataId == null || !(level instanceof ServerLevel serverLevel)) return;
        UltimateFluxStorageSavedData data = UltimateFluxStorageSavedData.get(serverLevel);
        UltimateFluxStorageHandler handler = getUltimateHandler().getUltimateHandler();
        if (remove) data.remove(savedDataId, handler);
        else data.detach(savedDataId, handler);
        savedDataAttached = false;
    }

    private String savedDataOwner() {
        return level.dimension().location() + "@" + worldPosition.asLong();
    }

    @Override
    public long getMaxTransferLimit() {
        return Long.MAX_VALUE;
    }

    @Nonnull
    @Override
    public ItemStack getDisplayStack() {
        ItemStack stack = new ItemStack(RegistryItems.ULTIMATE_FLUX_STORAGE.get());
        CompoundTag data = stack.getOrCreateTagElement(FluxConstants.TAG_FLUX_DATA);
        data.putLong(FluxConstants.ENERGY, getTransferHandler().getBuffer());
        data.putByteArray(UltimateFluxStorageHandler.PERSISTENT_STATE_KEY,
                getUltimateHandler().getUltimateHandler().snapshotEncodedState());
        if (level != null && !level.isClientSide) {
            data.putInt(FluxConstants.CLIENT_COLOR, getNetwork().getNetworkColor());
        }
        return stack;
    }

    public FluxStorageHandler.Ultimate getUltimateHandler() {
        return (FluxStorageHandler.Ultimate) getTransferHandler();
    }

    public BigInteger getStoredEnergyBigInteger() {
        return getUltimateHandler().getStoredEnergyBigInteger();
    }

    public int getEnergyStateLevel() {
        return getUltimateHandler().getStateLevel();
    }

    public long getEnergyOverflowCount() {
        return getUltimateHandler().getOverflowCount();
    }

    public BigNumber getContainer() {
        return getUltimateHandler().getUltimateHandler().getContainer();
    }

    public ContainerState getContainerState() {
        return getUltimateHandler().getUltimateHandler().getContainerState();
    }

    public boolean isInfinite() {
        return getUltimateHandler().isInfinite();
    }

    public boolean isUncountable() {
        return getUltimateHandler().isUncountable();
    }

    public long getSwallowedCount() {
        return getUltimateHandler().getSwallowedCount();
    }

    // ==================== Capability Support ====================

    private final Map<Direction, LazyOptional<EnergyStorage>> mEnergyStorage = new HashMap<>();
    private final Map<Direction, LazyOptional<BigNumberEnergyStorage>> mBigNumberEnergyStorage = new HashMap<>();

    @SuppressWarnings("NonExtendableApiUsage")
    public void invalidateCaps() {
        mEnergyStorage.values().forEach(LazyOptional::invalidate);
        mBigNumberEnergyStorage.values().forEach(LazyOptional::invalidate);
        mEnergyStorage.clear();
        mBigNumberEnergyStorage.clear();
        super.invalidateCaps();
    }

    @Override
    public <T> LazyOptional<T> getCapability(Capability<T> cap, @Nullable Direction side) {
        if (!isRemoved()) {
            Direction capabilitySide = side != null ? side : Direction.from3DDataValue(0);
            if (cap == FluxCapabilities.BIG_NUMBER_ENERGY) {
                return mBigNumberEnergyStorage.computeIfAbsent(capabilitySide,
                        direction -> LazyOptional.of(() -> new BigNumberEnergyStorage(direction))).cast();
            }
            if (cap == ForgeCapabilities.ENERGY || cap == FluxCapabilities.FN_ENERGY_STORAGE) {
                return mEnergyStorage.computeIfAbsent(capabilitySide,
                        direction -> LazyOptional.of(() -> new EnergyStorage(direction))).cast();
            }
        }
        return super.getCapability(cap, side);
    }

    @Override
    public boolean canPlayerAccess(Player player) {
        return true;
    }

    private class EnergyStorage implements IFNEnergyStorage, IEnergyStorage {

        @Nonnull
        private final Direction mSide;

        public EnergyStorage(@Nonnull Direction side) {
            mSide = side;
        }

        @Override public int receiveEnergy(int maxReceive, boolean simulate) { return 0; }
        @Override public int extractEnergy(int maxExtract, boolean simulate) {
            return (int) Math.min(extractEnergyL(maxExtract, simulate), Integer.MAX_VALUE);
        }
        @Override public int getEnergyStored() { return (int) Math.min(getEnergyStoredL(), Integer.MAX_VALUE); }
        @Override public int getMaxEnergyStored() { return Integer.MAX_VALUE; }

        // ---- IFNEnergyStorage ----

        @Override
        public long receiveEnergyL(long maxReceive, boolean simulate) {
            // Storage can only receive from internal network; external receive returns 0
            // The network side manages injection through TileUltimateFluxPlug
            return 0;
        }

        @Override
        public long extractEnergyL(long maxExtract, boolean simulate) {
            if (!getNetwork().isValid()) return 0;
            long toExtract = Math.min(maxExtract, getUltimateHandler().getUltimateHandler().quoteChunk(maxExtract));
            if (toExtract <= 0) return 0;
            if (!simulate) {
                getUltimateHandler().getUltimateHandler().extractChunk(toExtract);
                getNetwork().getStatistics().recordExternalOutput(BigNumber.valueOf(toExtract));
                markUltimateEnergyChanged();
            }
            return toExtract;
        }

        @Override
        public long getEnergyStoredL() {
            return getUltimateHandler().getBuffer();
        }

        @Override
        public long getMaxEnergyStoredL() {
            return Long.MAX_VALUE;
        }

        @Override
        public boolean canExtract() {
            return getNetwork().isValid();
        }

        @Override
        public boolean canReceive() {
            return false;
        }

    }

    private class BigNumberEnergyStorage implements IBigNumberEnergyStorage {

        @SuppressWarnings("unused")
        private final Direction mSide;

        private BigNumberEnergyStorage(Direction side) {
            mSide = side;
        }

        @Override
        public BigNumber receiveEnergy(BigNumber maximum, boolean simulate) {
            if (maximum == null || maximum.signum() <= 0) return new BigNumber(0);
            BigNumber accepted = maximum.deepCopy();
            if (!simulate) {
                getUltimateHandler().getUltimateHandler().addEnergyContainer(accepted.deepCopy());
                if (getNetwork().isValid()) getNetwork().getStatistics().recordExternalInput(accepted);
                markUltimateEnergyChanged();
            }
            return accepted;
        }

        @Override
        public BigNumber extractEnergy(BigNumber maximum, boolean simulate) {
            if (maximum == null || maximum.signum() <= 0) return new BigNumber(0);
            if (simulate) return getUltimateHandler().getUltimateHandler().quoteContainer(maximum);
            BigNumber extracted = getUltimateHandler().getUltimateHandler().extractContainer(maximum.deepCopy());
            if (!extracted.isEmpty()) {
                if (getNetwork().isValid()) getNetwork().getStatistics().recordExternalOutput(extracted);
                markUltimateEnergyChanged();
            }
            return extracted;
        }

        @Override
        public BigNumber getEnergyStored() {
            return getContainer().deepCopy();
        }

        @Override public boolean canExtract() { return true; }
        @Override public boolean canReceive() { return true; }
    }

    private void markUltimateEnergyChanged() {
        if (level != null && !level.isClientSide) markEnergyChanged();
    }
}
