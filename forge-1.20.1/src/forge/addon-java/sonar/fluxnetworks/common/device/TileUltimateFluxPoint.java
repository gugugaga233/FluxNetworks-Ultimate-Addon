package sonar.fluxnetworks.common.device;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.energy.IEnergyStorage;
import sonar.fluxnetworks.api.FluxCapabilities;
import sonar.fluxnetworks.api.device.FluxDeviceType;
import sonar.fluxnetworks.api.device.IFluxPoint;
import sonar.fluxnetworks.api.energy.IFNEnergyStorage;
import sonar.fluxnetworks.api.energy.BigNumber;
import sonar.fluxnetworks.api.energy.IBigNumberEnergyStorage;
import sonar.fluxnetworks.common.util.FluxGuiStack;
import sonar.fluxnetworks.register.RegistryBlockEntityTypes;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.math.BigInteger;
import java.util.HashMap;
import java.util.Map;

public class TileUltimateFluxPoint extends TileFluxConnector implements IFluxPoint {

    private final UltimateFluxConnectorHandler mHandler;
    private final int mEnergyState;
    private final Map<Direction, LazyOptional<EnergyStorage>> mEnergyStorage = new HashMap<>();
    private final Map<Direction, LazyOptional<BigNumberEnergyStorage>> mBigNumberEnergyStorage = new HashMap<>();
    private boolean mExtractingEnergy;

    public TileUltimateFluxPoint(int energyState, @Nonnull BlockPos pos, @Nonnull BlockState state) {
        super(RegistryBlockEntityTypes.ULTIMATE_FLUX_POINTS[energyState].get(), pos, state);
        mEnergyState = energyState;
        mHandler = new UltimateFluxConnectorHandler(energyState);
        mHandler.setDeviceType(FluxDeviceType.POINT);
    }

    @Nonnull
    @Override
    public FluxDeviceType getDeviceType() {
        return FluxDeviceType.POINT;
    }

    @Nonnull
    @Override
    public UltimateFluxConnectorHandler getTransferHandler() {
        return mHandler;
    }

    @Nonnull
    @Override
    public ItemStack getDisplayStack() {
        return FluxGuiStack.FLUX_POINT.copy();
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
    public boolean isUltimateConnector() {
        return true;
    }

    @Override
    public String getLimitDisplayText() {
        return "你一辈子也无法理解这个数字有多大";
    }

    @Override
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
            return 0;
        }

        @Override
        public int extractEnergy(int maxExtract, boolean simulate) {
            return (int) Math.min(extractEnergyL(maxExtract, simulate), Integer.MAX_VALUE);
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
            return getNetwork().isValid();
        }

        @Override
        public boolean canReceive() {
            return false;
        }

        @Override
        public long receiveEnergyL(long maxReceive, boolean simulate) {
            return 0;
        }

        @Override
        public long extractEnergyL(long maxExtract, boolean simulate) {
            if (!getNetwork().isValid() || maxExtract <= 0 || mExtractingEnergy) return 0;
            mExtractingEnergy = true;
            try {
                long extracted = mHandler.extract(maxExtract, mSide, simulate,
                        getNetwork().getBufferLimiter());
                if (!simulate && extracted > 0) markEnergyChanged();
                return extracted;
            } finally {
                mExtractingEnergy = false;
            }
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

        @Override public BigNumber receiveEnergy(BigNumber maximum, boolean simulate) { return new BigNumber(0); }

        @Override
        public BigNumber extractEnergy(BigNumber maximum, boolean simulate) {
            if (!getNetwork().isValid() || maximum == null || maximum.signum() <= 0 || mExtractingEnergy) {
                return new BigNumber(0);
            }
            mExtractingEnergy = true;
            try {
                BigNumber allowed = mHandler.quoteExternalOutput(maximum);
                if (simulate) return mHandler.getUltimateHandler().quoteContainer(allowed);
                BigNumber extracted = mHandler.removeFromBufferContainer(allowed);
                if (!extracted.isEmpty()) {
                    getNetwork().getStatistics().recordExternalOutput(extracted);
                    markEnergyChanged();
                }
                return extracted;
            } finally {
                mExtractingEnergy = false;
            }
        }

        @Override public BigNumber getEnergyStored() { return mHandler.getBufferContainer(); }
        @Override public boolean canExtract() { return getNetwork().isValid(); }
        @Override public boolean canReceive() { return false; }
    }
}
