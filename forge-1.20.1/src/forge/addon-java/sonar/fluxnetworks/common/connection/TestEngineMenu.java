package sonar.fluxnetworks.common.connection;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import sonar.fluxnetworks.api.device.IFluxProvider;
import sonar.fluxnetworks.api.energy.BigNumber;
import sonar.fluxnetworks.common.device.TileTestEngine;
import sonar.fluxnetworks.common.device.energy.container.ContainerState;
import sonar.fluxnetworks.register.RegistryMenuTypes;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

public final class TestEngineMenu extends FluxMenu {

    private final BlockPos mPos;
    @Nullable private final TileTestEngine mEngine;
    private boolean mEnabled;
    private final BigNumber mOutputPerTick = new BigNumber(0);
    private boolean mAuthorized;
    private final BigNumber mLastTickOutput = new BigNumber(0);
    private final BigNumber mNeighborReceivable = new BigNumber(0);
    private String mLastTickOutputDisplay = "0 FE";
    private String mNeighborReceivableDisplay = "0 FE";
    private ContainerState mEnergyState;
    private int mNetworkId;

    public TestEngineMenu(int containerId, Inventory inventory, TileTestEngine engine) {
        super(RegistryMenuTypes.TEST_ENGINE_MENU.get(), containerId, inventory,
                new TestEngineProvider(engine.getNetworkId()));
        mPos = engine.getBlockPos().immutable();
        mEngine = engine;
        update(engine.isEnabled(), engine.getOutputPerTick(), engine.isAuthorized(), engine.getLastTickOutput(),
                engine.getNeighborReceivable(), engine.getEnergyState(), engine.getNetworkId());
    }

    public TestEngineMenu(int containerId, Inventory inventory, BlockPos pos, boolean enabled,
                          ContainerState outputPerTickState, boolean authorized, ContainerState lastTickOutputState,
                          ContainerState neighborReceivableState, ContainerState state, int networkId) {
        super(RegistryMenuTypes.TEST_ENGINE_MENU.get(), containerId, inventory,
                new TestEngineProvider(networkId));
        mPos = pos.immutable();
        mEngine = inventory.player.level().getBlockEntity(pos) instanceof TileTestEngine engine ? engine : null;
        update(enabled, outputPerTickState, authorized, lastTickOutputState,
                neighborReceivableState, state, networkId);
    }

    public void update(boolean enabled, BigNumber outputPerTick, boolean authorized, BigNumber lastTickOutput,
                       BigNumber neighborReceivable, ContainerState state, int networkId) {
        update(enabled, outputPerTick.toContainerState(), authorized, lastTickOutput.toContainerState(),
                neighborReceivable.toContainerState(), state, networkId);
    }

    public void update(boolean enabled, ContainerState outputPerTickState, boolean authorized,
                       ContainerState lastTickOutputState, ContainerState neighborReceivableState,
                       ContainerState state, int networkId) {
        mEnabled = enabled;
        mOutputPerTick.fromContainerState(outputPerTickState);
        mAuthorized = authorized;
        mLastTickOutput.fromContainerState(lastTickOutputState);
        mNeighborReceivable.fromContainerState(neighborReceivableState);
        mLastTickOutputDisplay = mLastTickOutput.toCalculationString();
        mNeighborReceivableDisplay = mNeighborReceivable.toCalculationString();
        setNetworkId(networkId);
        mEnergyState = state;
    }

    @Override
    public boolean stillValid(@Nonnull Player player) {
        if (mEngine == null || mEngine.isRemoved() || mEngine.getLevel() != player.level()
                || !player.level().hasChunkAt(mPos) || player.level().getBlockEntity(mPos) != mEngine) return false;
        return player.distanceToSqr(mPos.getX() + 0.5, mPos.getY() + 0.5, mPos.getZ() + 0.5) <= 64.0;
    }

    @Nonnull
    @Override
    public ItemStack quickMoveStack(@Nonnull Player player, int index) {
        return ItemStack.EMPTY;
    }

    public BlockPos getBlockPos() { return mPos; }
    public boolean isEnabled() { return mEnabled; }
    public BigNumber getOutputPerTick() { return mOutputPerTick.deepCopy(); }
    public boolean isAuthorized() { return mAuthorized; }
    public BigNumber getLastTickOutput() { return mLastTickOutput.deepCopy(); }
    public BigNumber getNeighborReceivable() { return mNeighborReceivable.deepCopy(); }
    public String getLastTickOutputDisplay() { return mLastTickOutputDisplay; }
    public String getNeighborReceivableDisplay() { return mNeighborReceivableDisplay; }
    public ContainerState getEnergyState() { return mEnergyState; }
    public int getNetworkId() { return mNetworkId; }
    public void setNetworkId(int networkId) {
        mNetworkId = networkId;
        ((TestEngineProvider) mProvider).mNetworkId = networkId;
    }

    private static final class TestEngineProvider implements IFluxProvider {

        private int mNetworkId;

        private TestEngineProvider(int networkId) {
            mNetworkId = networkId;
        }

        @Override
        public int getNetworkID() {
            return mNetworkId;
        }

        @Override
        public void onPlayerOpened(@Nonnull Player player) {
        }

        @Override
        public void onPlayerClosed(@Nonnull Player player) {
        }

        @Nullable
        @Override
        public AbstractContainerMenu createMenu(int containerId, @Nonnull Inventory inventory,
                                                @Nonnull Player player) {
            return null;
        }
    }
}
