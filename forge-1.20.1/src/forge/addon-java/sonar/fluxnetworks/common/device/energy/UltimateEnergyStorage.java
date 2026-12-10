package sonar.fluxnetworks.common.device.energy;

import net.minecraft.nbt.CompoundTag;
import sonar.fluxnetworks.api.energy.BigNumber;
import sonar.fluxnetworks.common.device.energy.container.ContainerState;

import java.math.BigInteger;
import java.util.Optional;

public class UltimateEnergyStorage {

    public static final int MAX_LEVEL = 9;

    private BigNumber mContainer = new BigNumber(0);
    private long mVersion = 0;
    private long mSwallowedCount = 0;

    public UltimateEnergyStorage() {
    }

    public UltimateEnergyStorage(BigInteger initialEnergy) {
        if (initialEnergy != null && initialEnergy.signum() > 0) {
            addEnergy(initialEnergy);
        }
    }

    public void addEnergy(BigInteger amount) {
        if (amount == null || amount.signum() <= 0) return;
        addEnergy(BigNumber.valueOf(amount));
    }

    public void addEnergy(long amount) {
        if (amount <= 0) return;
        addEnergy(BigNumber.valueOf(amount));
    }

    public void addEnergy(BigNumber amount) {
        if (amount == null || amount.signum() <= 0) return;
        if (isSwallowed(amount)) incrementSwallowedCount();
        mContainer.addEnergy(amount);
    }

    private boolean isSwallowed(BigNumber amount) {
        return !mContainer.isZero()
                && mContainer.compareTo(amount) > 0
                && !BigNumber.isWithinSwallowThreshold(mContainer, amount);
    }

    private void incrementSwallowedCount() {
        if (mSwallowedCount < Long.MAX_VALUE) mSwallowedCount++;
    }

    public boolean canAddEnergy(BigInteger amount) {
        if (amount == null || amount.signum() <= 0) return false;
        return true;
    }



    public BigInteger removeEnergy(BigInteger amount) {
        if (amount == null || amount.signum() <= 0) return BigInteger.ZERO;
        return mContainer.extractBigInteger(amount);
    }

    public void setEnergy(BigInteger energy) {
        mContainer = new BigNumber(0);
        if (energy != null && energy.signum() > 0) {
            mContainer.addEnergy(energy);
        }
    }

    public void replaceState(ContainerState state) {
        mContainer.fromContainerState(state);
    }

    public ContainerState getContainerState() {
        return mContainer.toContainerState();
    }

    public BigInteger getEnergy() {
        return mContainer.getEnergy();
    }

    public Optional<BigInteger> getExactEnergy() {
        return mContainer.getExactEnergy();
    }

    public boolean hasExactEnergy() {
        return getExactEnergy().isPresent();
    }

    public BigInteger getDisplayEnergy() {
        return mContainer.getDisplayEnergy();
    }

    public BigNumber getContainer() {
        return mContainer;
    }

    public int getStateLevel() { return mContainer.getStateLevel(); }

    public long getOverflowCount() {
        return mContainer.getOverflowCount();
    }

    public BigInteger getFinalOverflowCount() {
        return BigInteger.ZERO;
    }

    public boolean isInfinite() { return !mContainer.isExponentZero(); }

    public boolean isUncountable() { return isInfinite(); }

    public long getVersion() { return mVersion; }
    public long getSwallowedCount() { return mSwallowedCount; }

    public void setSwallowedCount(long count) {
        mSwallowedCount = Math.max(0, count);
    }

    public void setStateLevel(int level) {
        // Connector tiers describe the supported/display tier. Placing a connector
        // must not create one unit of that tier in an otherwise empty buffer.
        mContainer = new BigNumber(0);
    }

    // ==================== NBT ====================

    public void writeNBT(CompoundTag tag) {
        ContainerState state = mContainer.toContainerState();
        tag.put("container_state", state.toTag());
        tag.putLong("version", mVersion);
        tag.putLong("swallowedCount", mSwallowedCount);
    }

    public void readNBT(CompoundTag tag) {
        if (tag.contains("container_state")) {
            ContainerState state = ContainerState.fromTag(tag.getCompound("container_state"));
            mContainer.fromContainerState(state);
        } else if (tag.contains("energy_symbol")) {
            String val = tag.getString("energy_symbol");
            if (val != null && !val.isBlank()) {
                try { mContainer.addEnergy(new BigInteger(val)); } catch (Exception ignored) {}
            }
        }
        if (tag.contains("version")) mVersion = tag.getLong("version");
        if (tag.contains("swallowedCount")) mSwallowedCount = tag.getLong("swallowedCount");
    }

    // ==================== BigNumber 级操作 ====================

    public long quoteChunk(long max) {
        return mContainer.quoteChunk(max);
    }

    public BigNumber quoteContainer(BigNumber amount) {
        return mContainer.quoteContainer(amount);
    }

    public BigNumber extractContainer(BigNumber amount) {
        return mContainer.extractContainer(amount);
    }

    public long extractChunk(long max) {
        return mContainer.extractChunk(max);
    }

    public BigInteger extractBigInteger(BigInteger max) {
        return mContainer.extractBigInteger(max);
    }

    public BigInteger quoteBigInteger(BigInteger max) {
        return mContainer.quoteBigInteger(max);
    }
}
