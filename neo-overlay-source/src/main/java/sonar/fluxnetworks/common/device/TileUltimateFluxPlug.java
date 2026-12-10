package sonar.fluxnetworks.common.device;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.capabilities.BlockCapability;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.energy.IEnergyStorage;
import sonar.fluxnetworks.api.FluxCapabilities;
import sonar.fluxnetworks.api.FluxDataComponents;
import sonar.fluxnetworks.api.device.FluxDeviceType;
import sonar.fluxnetworks.api.device.IFluxPlug;
import sonar.fluxnetworks.api.energy.IFNEnergyStorage;
import sonar.fluxnetworks.api.energy.BigNumber;
import sonar.fluxnetworks.api.energy.IBigNumberEnergyStorage;
import sonar.fluxnetworks.common.data.SymbolEnergyComponent;
import sonar.fluxnetworks.common.util.FluxGuiStack;
import sonar.fluxnetworks.common.util.FluxUtils;
import sonar.fluxnetworks.register.RegistryBlockEntityTypes;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.math.BigInteger;
import java.util.HashMap;
import java.util.Map;

public class TileUltimateFluxPlug extends TileFluxConnector implements IFluxPlug {

    private final UltimateFluxConnectorHandler mHandler;
    private final int mEnergyState;
    private final Map<Direction, EnergyStorage> mEnergyStorage = new HashMap<>();
    private final Map<Direction, BigNumberEnergyStorage> mBigNumberEnergyStorage = new HashMap<>();
    private boolean mReceivingEnergy;

    public TileUltimateFluxPlug(int energyState, @Nonnull BlockPos pos, @Nonnull BlockState state) {
        super(RegistryBlockEntityTypes.ULTIMATE_FLUX_PLUGS[energyState].get(), pos, state);
        mEnergyState = energyState;
        mHandler = new UltimateFluxConnectorHandler(energyState);
        mHandler.setDeviceType(FluxDeviceType.PLUG);
    }

    @Nonnull
    @Override
    public FluxDeviceType getDeviceType() {
        return FluxDeviceType.PLUG;
    }

    @Nonnull
    @Override
    public UltimateFluxConnectorHandler getTransferHandler() {
        return mHandler;
    }

    @Nonnull
    @Override
    public ItemStack getDisplayStack() {
        return FluxGuiStack.FLUX_PLUG.copy();
    }

    public int getEnergyState() {
        return mEnergyState;
    }

    public BigInteger getStoredEnergyBigInteger() {
        return mHandler.getStoredEnergyBigInteger();
    }

    public int getStateLevel() {
        return mHandler.getStateLevel();
    }

    public boolean isInfinite() {
        return mHandler.isInfinite();
    }

    public boolean isUncountable() {
        return mHandler.isUncountable();
    }

    @Override
    protected void applyImplicitComponents(DataComponentInput componentInput) {
        super.applyImplicitComponents(componentInput);
        SymbolEnergyComponent symbol = componentInput.get(FluxDataComponents.SYMBOL_ENERGY);
        if (symbol != null) {
            mHandler.getUltimateHandler().getContainer().fromContainerState(symbol.containerState());
        }
    }

    @Override
    protected void collectImplicitComponents(DataComponentMap.Builder components) {
        super.collectImplicitComponents(components);
        components.set(FluxDataComponents.SYMBOL_ENERGY,
                SymbolEnergyComponent.of(mHandler.getBufferContainer()));
    }

    @Override
    public boolean isUltimateConnector() {
        return true;
    }

    @Override
    public String getLimitDisplayText() {
        return "你一辈子也无法理解这个数字有多大";
    }

    @Override
    @SuppressWarnings("NonExtendableApiUsage")
    public void invalidateCapabilities() {
        mEnergyStorage.clear();
        mBigNumberEnergyStorage.clear();
        super.invalidateCapabilities();
    }

    @Override
    public <T> T getEnergyCapability(BlockCapability<T, Direction> cap, @Nullable Direction side) {
        if (!isRemoved()) {

            Direction capabilitySide = side != null ? side : Direction.from3DDataValue(0);
            if (cap == FluxCapabilities.BIG_NUMBER_BLOCK) {
                return (T) mBigNumberEnergyStorage.computeIfAbsent(capabilitySide, BigNumberEnergyStorage::new);
            }
            EnergyStorage storage = mEnergyStorage.computeIfAbsent(capabilitySide, EnergyStorage::new);
            if (cap == Capabilities.EnergyStorage.BLOCK) {
                return (T) storage;
            } else if (cap == FluxCapabilities.BLOCK) {
                return (T) storage;
            }
        }
        return null;
    }

    @Override
    public boolean canPlayerAccess(@Nonnull net.minecraft.world.entity.player.Player player) {
        return true;
    }

    private class EnergyStorage implements IEnergyStorage, IFNEnergyStorage {

        @Nonnull
        private final Direction mSide;

        public EnergyStorage(@Nonnull Direction side) {
            mSide = side;
        }

        @Override
        public int receiveEnergy(int maxReceive, boolean simulate) {
            return (int) receiveEnergyL(maxReceive, simulate);
        }

        @Override
        public int extractEnergy(int maxExtract, boolean simulate) {
            return 0;
        }

        @Override
        public int getEnergyStored() {
            return (int) Math.min(getEnergyStoredL(), Integer.MAX_VALUE);
        }

        @Override
        public int getMaxEnergyStored() {
            return (int) Math.min(getMaxEnergyStoredL(), Integer.MAX_VALUE);
        }

        @Override
        public boolean canExtract() {
            return false;
        }

        @Override
        public boolean canReceive() {
            return getNetwork().isValid();
        }

        @Override
        public long receiveEnergyL(long maxReceive, boolean simulate) {
            if (!getNetwork().isValid() || mReceivingEnergy) return 0;
            mReceivingEnergy = true;
            try {
                long accepted = mHandler.receive(maxReceive, mSide, simulate, getNetwork().getBufferLimiter());
                if (!simulate && accepted > 0) markEnergyChanged();
                return accepted;
            } finally {
                mReceivingEnergy = false;
            }
        }

        @Override
        public long extractEnergyL(long maxExtract, boolean simulate) {
            return 0;
        }

        @Override
        public long getEnergyStoredL() {
            return mHandler.getBuffer();
        }

        @Override
        public long getMaxEnergyStoredL() {
            return Math.max(mHandler.getBuffer(), mHandler.getLimit());
        }

    }

    private class BigNumberEnergyStorage implements IBigNumberEnergyStorage {

        @Nonnull
        private final Direction mSide;

        private BigNumberEnergyStorage(@Nonnull Direction side) {
            mSide = side;
        }

        @Override
        public BigNumber receiveEnergy(BigNumber maximum, boolean simulate) {
            if (!getNetwork().isValid() || maximum == null || maximum.signum() <= 0 || mReceivingEnergy) {
                return new BigNumber(0);
            }
            mReceivingEnergy = true;
            try {
                BigNumber accepted = mHandler.receive(maximum, mSide, simulate, getNetwork().getBufferLimiter());
                if (!simulate) {
                    if (!accepted.isEmpty()) {
                        getNetwork().getStatistics().recordExternalInput(accepted);
                        markEnergyChanged();
                    }
                }
                return accepted;
            } finally {
                mReceivingEnergy = false;
            }
        }

        @Override public BigNumber extractEnergy(BigNumber maximum, boolean simulate) { return new BigNumber(0); }
        @Override public BigNumber getEnergyStored() { return mHandler.getBufferContainer(); }
        @Override public boolean canExtract() { return false; }
        @Override public boolean canReceive() { return getNetwork().isValid(); }
    }
}
