package sonar.fluxnetworks.common.device;

import java.math.BigInteger;
import java.util.Optional;
import javax.annotation.Nonnull;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import sonar.fluxnetworks.api.energy.BigNumber;
import sonar.fluxnetworks.common.device.energy.UltimateEnergyStorage;
import sonar.fluxnetworks.common.device.energy.container.BigNumberStateCodec;
import sonar.fluxnetworks.common.device.energy.container.ContainerState;

public class UltimateFluxStorageHandler {

    /** Compact, durable replacement for the legacy nested container_state compound. */
    public static final String PERSISTENT_STATE_KEY = "container_state_deflated";

    private final UltimateEnergyStorage mEnergyStorage;
    private long stateRevision;
    private long containerStateBuildCount;
    private long cachedPacketRevision = Long.MIN_VALUE;
    private byte[] cachedPacketState;
    private Runnable stateChangeListener;

    public UltimateFluxStorageHandler() {
        mEnergyStorage = new UltimateEnergyStorage();
    }

    public UltimateFluxStorageHandler(BigInteger initialEnergy) {
        mEnergyStorage = new UltimateEnergyStorage(initialEnergy);
        if (initialEnergy != null && initialEnergy.signum() > 0) markStateChanged();
    }

    public void addEnergyLong(long energy) {
        if (energy <= 0) return;
        mEnergyStorage.addEnergy(energy);
        markStateChanged();
    }

    public void addEnergyContainer(BigNumber energy) {
        if (energy == null || energy.signum() <= 0) return;
        mEnergyStorage.addEnergy(energy);
        markStateChanged();
    }

    public long quoteChunk(long max) {
        return mEnergyStorage.quoteChunk(max);
    }

    public BigNumber quoteContainer(BigNumber amount) {
        return mEnergyStorage.quoteContainer(amount);
    }

    public BigNumber extractContainer(BigNumber amount) {
        BigNumber extracted = mEnergyStorage.extractContainer(amount);
        if (extracted != null && !extracted.isEmpty()) markStateChanged();
        return extracted;
    }

    public BigInteger quoteBigInteger(BigInteger max) {
        return mEnergyStorage.quoteBigInteger(max);
    }

    public long extractChunk(long max) {
        long extracted = mEnergyStorage.extractChunk(max);
        if (extracted > 0) markStateChanged();
        return extracted;
    }

    public BigInteger extractBigInteger(BigInteger max) {
        BigInteger extracted = mEnergyStorage.extractBigInteger(max);
        if (extracted != null && extracted.signum() > 0) markStateChanged();
        return extracted;
    }

    public Optional<BigInteger> getExactStoredEnergy() {
        return mEnergyStorage.getExactEnergy();
    }

    public UltimateEnergyStorage getEnergyStorage() {
        return mEnergyStorage;
    }

    public BigInteger getStoredEnergyBigInteger() {
        return mEnergyStorage.getEnergy();
    }

    public BigInteger getMaxEnergyBigInteger() {
        return BigNumber.THRESHOLD_1E300_BI;
    }

    public BigInteger getDisplayEnergyBigInteger() {
        return mEnergyStorage.getDisplayEnergy();
    }

    public int getStateLevel() {
        return mEnergyStorage.getStateLevel();
    }

    public long getOverflowCount() {
        return mEnergyStorage.getOverflowCount();
    }

    public BigInteger getFinalOverflowCount() {
        return mEnergyStorage.getFinalOverflowCount();
    }

    public BigNumber getContainer() {
        return mEnergyStorage.getContainer();
    }

    public ContainerState getContainerState() {
        containerStateBuildCount++;
        return mEnergyStorage.getContainerState();
    }

    /** Writes an exact GUI snapshot without constructing the legacy NBT tree. */
    public void writePacketState(@Nonnull FriendlyByteBuf buffer) {
        if (cachedPacketState == null || cachedPacketRevision != stateRevision) {
            cachedPacketState = BigNumberStateCodec.encode(mEnergyStorage.getContainer());
            cachedPacketRevision = stateRevision;
            containerStateBuildCount++;
        }
        ContainerState.encodeEncodedBigNumber(buffer, cachedPacketState);
        buffer.writeLong(mEnergyStorage.getSwallowedCount());
    }

    /** Accepts both direct compact snapshots and legacy ContainerState packets. */
    public void readPacketState(@Nonnull FriendlyByteBuf buffer) {
        ContainerState.decodeBigNumber(buffer, mEnergyStorage.getContainer());
        mEnergyStorage.setSwallowedCount(buffer.readLong());
        markStateChanged();
    }

    public long getStateRevision() {
        return stateRevision;
    }

    /** Diagnostic counter used by the synchronization regression test. */
    public long getContainerStateBuildCount() {
        return containerStateBuildCount;
    }

    public void markStateChanged() {
        stateRevision++;
        cachedPacketRevision = Long.MIN_VALUE;
        cachedPacketState = null;
        if (stateChangeListener != null) stateChangeListener.run();
    }

    public void setStateChangeListener(Runnable listener) {
        stateChangeListener = listener;
    }

    public byte[] snapshotEncodedState() {
        return BigNumberStateCodec.encode(mEnergyStorage.getContainer());
    }

    public void restoreEncodedState(byte[] encoded) {
        BigNumberStateCodec.decodeInto(encoded, mEnergyStorage.getContainer());
        markStateChanged();
    }

    public void setContainerState(ContainerState state) {
        if (state == null) return;
        mEnergyStorage.replaceState(state);
        markStateChanged();
    }

    public void setEnergy(BigInteger energy) {
        mEnergyStorage.setEnergy(energy);
        markStateChanged();
    }

    public void setStateLevel(int level) {
        mEnergyStorage.setStateLevel(level);
        markStateChanged();
    }

    public void writeCustomTag(@Nonnull CompoundTag tag) {
        // Do not place the complete sparse BigNumber compound directly in chunk NBT.
        // Large states contain millions of NBT entries and can be several MiB even
        // after region compression. A single compressed byte array is exact, bounded,
        // and does not make the chunk loader account every internal entry.
        tag.remove("container_state");
        tag.putByteArray(PERSISTENT_STATE_KEY, BigNumberStateCodec.encode(mEnergyStorage.getContainer()));
        tag.putLong("version", mEnergyStorage.getVersion());
        tag.putLong("swallowedCount", mEnergyStorage.getSwallowedCount());
    }

    public void readCustomTag(@Nonnull CompoundTag tag) {
        if (tag.contains(PERSISTENT_STATE_KEY)) {
            byte[] persistentState = tag.getByteArray(PERSISTENT_STATE_KEY);
            if (BigNumberStateCodec.isEncoded(persistentState)) {
                BigNumberStateCodec.decodeInto(persistentState, mEnergyStorage.getContainer());
            } else {
                // Compatibility with early 1.0.6 development builds that stored Deflate-compressed NBT.
                mEnergyStorage.replaceState(ContainerState.fromPersistentBytes(persistentState));
            }
            // Preserve auxiliary fields through the existing backward-compatible reader.
            CompoundTag metadata = new CompoundTag();
            if (tag.contains("version")) metadata.putLong("version", tag.getLong("version"));
            if (tag.contains("swallowedCount")) metadata.putLong("swallowedCount", tag.getLong("swallowedCount"));
            mEnergyStorage.readNBT(metadata);
        } else {
            // 1.0.5 and older worlds/items used the full nested compound.
            mEnergyStorage.readNBT(tag);
        }
        markStateChanged();
    }

    public static boolean hasPersistentState(@Nonnull CompoundTag tag) {
        return tag.contains(PERSISTENT_STATE_KEY)
                || tag.contains("container_state")
                || tag.contains("energy_symbol");
    }

    public boolean isInfinite() {
        return mEnergyStorage.isInfinite();
    }

    public boolean isUncountable() {
        return mEnergyStorage.isUncountable();
    }
}
