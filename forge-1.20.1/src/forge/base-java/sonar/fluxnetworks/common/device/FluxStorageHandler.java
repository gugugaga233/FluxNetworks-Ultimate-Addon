package sonar.fluxnetworks.common.device;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import sonar.fluxnetworks.FluxConfig;
import sonar.fluxnetworks.api.FluxConstants;
import sonar.fluxnetworks.common.connection.TransferHandler;
import sonar.fluxnetworks.api.energy.BigNumber;
import sonar.fluxnetworks.common.device.energy.UltimateEnergyStorage;
import sonar.fluxnetworks.common.device.UltimateFluxStorageHandler;

import javax.annotation.Nonnull;
import java.math.BigInteger;

public abstract class FluxStorageHandler extends TransferHandler {

    private static final String SUMMARY_MARKER = "ultimate_state_summary";

    private long mAdded;
    private long mRemoved;

    protected FluxStorageHandler(long limit) {
        super(limit);
    }

    @Override
    public void onCycleStart() {
        mChange = 0;
        applyPendingExternalInput();
    }

    @Override
    public void onCycleEnd() {
        mChange = saturatingSubtract(mAdded, mRemoved);
        mAdded = 0;
        mRemoved = 0;
    }

    @Override
    public void addToBuffer(long energy) {
        if (energy <= 0) return;
        mBuffer = saturatingAdd(mBuffer, energy);
        mAdded = saturatingAdd(mAdded, energy);
    }

    @Override
    public long removeFromBuffer(long energy) {
        long op = Math.min(Math.max(0, energy), Math.min(Math.max(0, mBuffer),
                Math.max(0, saturatingSubtract(getLimit(), mRemoved))));
        assert op >= 0;
        mBuffer -= op;
        mRemoved = saturatingAdd(mRemoved, op);
        return op;
    }

    @Override
    public long getRequest() {
        return Math.max(0, Math.min(saturatingSubtract(getMaxEnergyStorage(), mBuffer),
                saturatingSubtract(getLimit(), mAdded)));
    }

    /**
     * Make this storage full of energy (debug or admin function).
     */
    void fillUp() {
        long energy = Math.max(0, Math.min(saturatingSubtract(getMaxEnergyStorage(), mBuffer),
                saturatingSubtract(Long.MAX_VALUE, mAdded)));
        if (energy > 0) {
            mBuffer = saturatingAdd(mBuffer, energy);
            mAdded = saturatingAdd(mAdded, energy);
        }
    }

    private static long saturatingAdd(long left, long right) {
        return right > 0 && left > Long.MAX_VALUE - right ? Long.MAX_VALUE : left + right;
    }

    // The Ultimate nested handler is relocated into the addon-owned package at
    // build time, so it is no longer a JVM nest member of this class. Keep this
    // helper protected so the relocated subclass can still call it legally.
    protected static long saturatingSubtract(long left, long right) {
        return right > 0 && left < Long.MIN_VALUE + right ? Long.MIN_VALUE : left - right;
    }

    public abstract long getMaxEnergyStorage();

    @Override
    public int getPriority() {
        return super.getPriority() - STORAGE_PRI_DIFF;
    }

    @Override
    public void setLimit(long limit) {
        super.setLimit(Math.min(limit, getMaxEnergyStorage()));
    }

    @Override
    public void writeCustomTag(@Nonnull CompoundTag tag, byte type) {
        super.writeCustomTag(tag, type);
        if (type == FluxConstants.NBT_PHANTOM_UPDATE) {
            tag.putLong(FluxConstants.BUFFER, mBuffer);
        } else {
            tag.putLong(FluxConstants.ENERGY, mBuffer);
        }
    }

    @Override
    public void writePacketBuffer(@Nonnull FriendlyByteBuf buffer, byte type) {
        if (type == FluxConstants.DEVICE_S2C_STORAGE_ENERGY) {
            buffer.writeLong(mBuffer);
        } else {
            super.writePacketBuffer(buffer, type);
        }
    }

    @Override
    public void readPacketBuffer(@Nonnull FriendlyByteBuf buffer, byte type) {
        if (type == FluxConstants.DEVICE_S2C_STORAGE_ENERGY) {
            mBuffer = buffer.readLong();
        } else {
            super.readPacketBuffer(buffer, type);
        }
    }

    public static class Basic extends FluxStorageHandler {

        public Basic() {
            super(FluxConfig.basicTransfer);
        }

        @Override
        public long getMaxEnergyStorage() {
            return FluxConfig.basicCapacity;
        }
    }

    public static class Herculean extends FluxStorageHandler {

        public Herculean() {
            super(FluxConfig.herculeanTransfer);
        }

        @Override
        public long getMaxEnergyStorage() {
            return FluxConfig.herculeanCapacity;
        }
    }

    public static class Gargantuan extends FluxStorageHandler {

        public Gargantuan() {
            super(FluxConfig.gargantuanTransfer);
        }

        @Override
        public long getMaxEnergyStorage() {
            return FluxConfig.gargantuanCapacity;
        }
    }

    /** Storage handler for the addon tier; mBuffer is a long projection for legacy code. */
    public static class Ultimate extends FluxStorageHandler implements InternalBigNumberTransfer {

        private final UltimateFluxStorageHandler mUltimate = new UltimateFluxStorageHandler();
        private long mAdded;
        private long mRemoved;
        private boolean mFullGuiSnapshotPending = true;
        private int mGuiSyncsSinceFullSnapshot;
        private long mLastFullGuiRevision = Long.MIN_VALUE;
        private boolean mUseClientDisplayBuffer;
        private long mClientDisplayBuffer;
        private boolean mExternalizedPersistence;

        public Ultimate() {
            super(Long.MAX_VALUE);
        }

        public UltimateFluxStorageHandler getUltimateHandler() {
            return mUltimate;
        }

        @Override
        public long getLimit() {
            return Long.MAX_VALUE;
        }

        public void setExternalizedPersistence(boolean externalized) {
            mExternalizedPersistence = externalized;
        }

        @Override
        public long getBuffer() {
            return mUseClientDisplayBuffer
                    ? mClientDisplayBuffer
                    : mUltimate.getContainer().getEnergyStoredLong();
        }

        public BigInteger getStoredEnergyBigInteger() {
            return mUltimate.getStoredEnergyBigInteger();
        }

        public int getStateLevel() {
            return mUltimate.getStateLevel();
        }

        public long getOverflowCount() {
            return mUltimate.getOverflowCount();
        }

        public boolean isInfinite() {
            return mUltimate.isInfinite();
        }

        public boolean isUncountable() {
            return mUltimate.isUncountable();
        }

        public long getSwallowedCount() {
            return mUltimate.getEnergyStorage().getSwallowedCount();
        }

        @Override
        public void onCycleStart() {
            // mAdded is cleared at cycle end.  Leave a value received just
            // before cycle start in place so it is accounted for this cycle.
            mChange = 0;
            applyPendingExternalInput();
            mRemoved = 0;
        }

        @Override
        public void onCycleEnd() {
            mChange = saturatingSubtract(mAdded, mRemoved);
            mAdded = 0;
            mRemoved = 0;
            syncProjection();
        }

        public void requestFullGuiSnapshot() {
            mFullGuiSnapshotPending = true;
            mGuiSyncsSinceFullSnapshot = 0;
        }

        @Override
        public void addToBuffer(long energy) {
            if (energy <= 0) return;
            mUltimate.addEnergyLong(energy);
            mAdded = saturatingAdd(mAdded, energy);
            syncProjection();
        }

        @Override
        public long removeFromBuffer(long energy) {
            if (energy <= 0) return 0;
            long extracted = mUltimate.extractChunk(energy);
            mRemoved = saturatingAdd(mRemoved, extracted);
            syncProjection();
            return extracted;
        }

        @Override
        public long getRequest() {
            // The Ultimate container has no finite capacity. mBuffer is only a
            // saturated long projection and must not stop further input at MAX_VALUE.
            return Long.MAX_VALUE;
        }

        @Override
        public BigNumber getBufferContainer() {
            return mUltimate.getContainer().deepCopy();
        }

        @Override
        public void addToBufferContainer(BigNumber energy) {
            if (energy == null || energy.isEmpty()) return;
            mUltimate.addEnergyContainer(energy.deepCopy());
            mChange = Long.MAX_VALUE;
            syncProjection();
        }

        @Override
        public BigNumber removeFromBufferContainer(BigNumber maximum) {
            if (maximum == null || maximum.isEmpty()) return new BigNumber(0);
            BigNumber extracted = mUltimate.extractContainer(maximum.deepCopy());
            if (!extracted.isEmpty()) mChange = Long.MIN_VALUE;
            syncProjection();
            return extracted;
        }

        @Override
        public BigNumber getBufferContainerRequest(BigNumber available) {
            if (available == null || available.signum() <= 0) return new BigNumber(0);
            return available.deepCopy();
        }

        public boolean canAddRawTick(long amount) {
            return amount > 0;
        }

        @Override
        void fillUp() {
            mUltimate.setEnergy(BigNumber.THRESHOLD_1E300_BI);
            syncProjection();
        }

        @Override
        public long getMaxEnergyStorage() {
            return Long.MAX_VALUE;
        }

        @Override
        public void writeCustomTag(@Nonnull CompoundTag tag, byte type) {
            super.writeCustomTag(tag, type);
            tag.putLong(FluxConstants.ENERGY, mBuffer);
            if (type == FluxConstants.NBT_TILE_DROP
                    || (type == FluxConstants.NBT_SAVE_ALL && !mExternalizedPersistence)) {
                mUltimate.writeCustomTag(tag);
            } else if (type == FluxConstants.NBT_SAVE_ALL) {
                removeLargeState(tag);
                writeSummary(tag, mUltimate);
            } else if (type == FluxConstants.NBT_TILE_UPDATE) {
                removeLargeState(tag);
                writeSummary(tag, mUltimate);
            }
        }

        @Override
        public void readCustomTag(@Nonnull CompoundTag tag, byte type) {
            super.readCustomTag(tag, type);
            if (type == FluxConstants.NBT_TILE_UPDATE && tag.getBoolean(SUMMARY_MARKER)) {
                mClientDisplayBuffer = Math.max(0, tag.getLong(FluxConstants.ENERGY));
                mUseClientDisplayBuffer = true;
                return;
            }
            if ((type == FluxConstants.NBT_SAVE_ALL || type == FluxConstants.NBT_TILE_DROP)
                    && UltimateFluxStorageHandler.hasPersistentState(tag)) {
                mUseClientDisplayBuffer = false;
                mUltimate.readCustomTag(tag);
                syncProjection();
            } else if (tag.contains(FluxConstants.ENERGY)
                    && (type == FluxConstants.NBT_SAVE_ALL || type == FluxConstants.NBT_TILE_DROP)) {
                mUltimate.setEnergy(java.math.BigInteger.valueOf(Math.max(0, tag.getLong(FluxConstants.ENERGY))));
                syncProjection();
            }
        }

        @Override
        public void writePacketBuffer(@Nonnull FriendlyByteBuf buffer, byte type) {
            super.writePacketBuffer(buffer, type);
            if (type == FluxConstants.DEVICE_S2C_GUI_SYNC) {
                long revision = mUltimate.getStateRevision();
                boolean fullSnapshot = mFullGuiSnapshotPending
                        || (mGuiSyncsSinceFullSnapshot >= 200 && revision != mLastFullGuiRevision);
                buffer.writeBoolean(fullSnapshot);
                if (fullSnapshot) {
                    mUltimate.writePacketState(buffer);
                    mFullGuiSnapshotPending = false;
                    mGuiSyncsSinceFullSnapshot = 0;
                    mLastFullGuiRevision = revision;
                } else {
                    mGuiSyncsSinceFullSnapshot++;
                }
            }
        }

        @Override
        public void readPacketBuffer(@Nonnull FriendlyByteBuf buffer, byte type) {
            super.readPacketBuffer(buffer, type);
            if (type == FluxConstants.DEVICE_S2C_GUI_SYNC && buffer.readBoolean()) {
                mUltimate.readPacketState(buffer);
            }
        }

        private void syncProjection() {
            mBuffer = mUltimate.getContainer().getEnergyStoredLong();
        }

        private static long saturatingAdd(long left, long right) {
            return right > 0 && left > Long.MAX_VALUE - right ? Long.MAX_VALUE : left + right;
        }

        private static void removeLargeState(CompoundTag tag) {
            tag.remove(UltimateFluxStorageHandler.PERSISTENT_STATE_KEY);
            tag.remove("container_state");
            tag.remove("energy_symbol");
            if (tag.contains("components")) {
                CompoundTag components = tag.getCompound("components");
                components.remove("symbol_energy");
                tag.put("components", components);
            }
        }

        private static void writeSummary(CompoundTag tag, UltimateFluxStorageHandler handler) {
            tag.putBoolean(SUMMARY_MARKER, true);
            tag.putLong(FluxConstants.ENERGY, handler.getEnergyStorage().getContainer().getEnergyStoredLong());
            tag.putInt("state_level", handler.getStateLevel());
            tag.putLong("overflow_count", handler.getOverflowCount());
            tag.putLong("state_fingerprint", handler.getStateRevision());
            tag.putBoolean("energy_infinite", handler.isInfinite());
        }
    }
}
