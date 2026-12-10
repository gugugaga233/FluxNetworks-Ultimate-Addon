package sonar.fluxnetworks.common.device;

import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.level.block.entity.BlockEntity;
import sonar.fluxnetworks.FluxConfig;
import sonar.fluxnetworks.api.FluxConstants;
import sonar.fluxnetworks.api.device.FluxDeviceType;
import sonar.fluxnetworks.api.energy.BigNumber;
import sonar.fluxnetworks.common.device.energy.container.ContainerState;
import sonar.fluxnetworks.common.integration.energy.DraconicPylonConnector;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Map;
import java.util.Optional;

/** Ultimate connector handler with bounded chunk-update NBT. */
public class UltimateFluxConnectorHandler extends FluxConnectorHandler implements InternalBigNumberTransfer {
    private static final String SUMMARY_MARKER = "ultimate_state_summary";

    private final UltimateFluxStorageHandler ultimateHandler = new UltimateFluxStorageHandler();
    private final int energyState;
    private FluxDeviceType deviceType;
    @Nullable
    private UltimateTransferLimit exactLimit;
    private long desired;
    private long received;
    private long externalReceived;
    private long removed;
    private BigNumber exactReceived = new BigNumber(0L);
    private BigNumber exactRemoved = new BigNumber(0L);
    private long highPrecisionDesired;
    private boolean demandSnapshotReady;
    private BigNumber externalOutputContainer = new BigNumber(0);
    private boolean fullGuiSnapshotPending = true;
    private int guiSyncsSinceFullSnapshot;
    private long lastFullGuiRevision = Long.MIN_VALUE;
    private boolean useClientDisplayBuffer;
    private long clientDisplayBuffer;

    public UltimateFluxConnectorHandler(int energyState) {
        this.energyState = energyState;
        ultimateHandler.setStateLevel(energyState);
        setLimit(FluxConfig.defaultLimit);
    }
    public void setDeviceType(FluxDeviceType deviceType) { this.deviceType = deviceType; }
    @Override protected boolean allowsPylonInput() { return deviceType == FluxDeviceType.POINT; }
    public String getFiniteLimitText() {
        return exactLimit == null ? Long.toString(getRawLimit()) : exactLimit.text();
    }

    public Optional<String> getSavedLimitText() {
        return exactLimit == null ? Optional.empty() : Optional.of(exactLimit.text());
    }

    @Override public void setLimit(long limit) {
        super.setLimit(limit);
        exactLimit = null;
    }

    private void storeExactLimit(UltimateTransferLimit limit) {
        super.setLimit(limit.amount().getEnergyStoredLong());
        exactLimit = limit;
    }

    @Override public boolean changeSettings(@Nonnull CompoundTag tag) {
        if (!tag.contains(UltimateTransferLimit.TAG)) return super.changeSettings(tag);
        UltimateTransferLimit parsed = UltimateTransferLimit.parse(tag.getString(UltimateTransferLimit.TAG));
        CompoundTag remaining = tag.copy();
        remaining.remove(FluxConstants.LIMIT);
        remaining.remove(FluxConstants.DISABLE_LIMIT);
        boolean sort = super.changeSettings(remaining);
        if (parsed != null) {
            if (parsed.amount() == null) {
                setDisableLimit(true);
            } else {
                storeExactLimit(parsed);
                // A copied finite limit can coexist with bypass mode.
                setDisableLimit(tag.contains(FluxConstants.DISABLE_LIMIT, Tag.TAG_BYTE)
                        && tag.getBoolean(FluxConstants.DISABLE_LIMIT));
            }
        }
        return sort;
    }

    public int getEnergyState() { return energyState; }
    public UltimateFluxStorageHandler getUltimateHandler() { return ultimateHandler; }
    public BigInteger getStoredEnergyBigInteger() { return ultimateHandler.getStoredEnergyBigInteger(); }
    public int getStateLevel() { return ultimateHandler.getStateLevel(); }
    public long getOverflowCount() { return ultimateHandler.getOverflowCount(); }
    public boolean isInfinite() { return ultimateHandler.isInfinite(); }
    public boolean isUncountable() { return ultimateHandler.isUncountable(); }
    public void requestFullGuiSnapshot() {
        fullGuiSnapshotPending = true;
        guiSyncsSinceFullSnapshot = 0;
    }
    @Override public long getBuffer() {
        return useClientDisplayBuffer
                ? clientDisplayBuffer
                : ultimateHandler.getContainer().getEnergyStoredLong();
    }
    @Override public long getRequest() {
        if (deviceType == FluxDeviceType.POINT) {
            if (exactLimit == null) return getDisableLimit() ? desired : Math.min(desired, getLimit());
            long outstanding = Math.max(0L, desired - getBuffer());
            return getDisableLimit() ? outstanding
                    : Math.min(outstanding, remainingExactCycleBudget(exactReceived).getEnergyStoredLong());
        }
        return getBuffer();
    }
    @Override public BigNumber getBufferContainer() { return ultimateHandler.getContainer().deepCopy(); }
    @Override public void addToBufferContainer(BigNumber energy) {
        if (energy == null || energy.isEmpty()) return;
        BigNumber accepted = energy.deepCopy();
        ultimateHandler.addEnergyContainer(accepted);
        recordReceived(accepted);
    }
    @Override public BigNumber removeFromBufferContainer(BigNumber maximum) {
        if (maximum == null || maximum.isEmpty()) return new BigNumber(0);
        BigNumber extracted = ultimateHandler.extractContainer(maximum.deepCopy());
        recordRemoved(extracted);
        return extracted;
    }
    @Override public BigNumber getBufferContainerRequest(BigNumber available) {
        if (deviceType != FluxDeviceType.POINT || available == null || available.signum() <= 0) return new BigNumber(0);
        BigNumber buffered = ultimateHandler.getContainer().deepCopy();
        BigNumber remaining = buffered.deepCopy();
        if (getDisableLimit()) {
            remaining.addEnergy(available);
        } else {
            BigNumber inputBudget = remainingExactCycleBudget(exactReceived);
            if (inputBudget.isEmpty()) return BigNumber.ZERO;
            remaining.addEnergy(available.quote(inputBudget));
            remaining = remaining.quote(remainingExactCycleBudget(exactRemoved));
        }
        BigNumber requested = new BigNumber(0);
        for (SideTransfer transfer : mTransfers) {
            if (transfer == null || remaining.isEmpty()) continue;
            BigNumber accepted;
            if (transfer.hasBigNumberReceiver()) {
                accepted = transfer.send(remaining, true);
            } else if (transfer.hasBigIntegerReceiver()) {
                accepted = transfer.sendBigIntegerAsBigNumber(remaining, true);
            } else {
                DraconicPylonConnector.BatchQuote quote = transfer.getPylonBatchQuote();
                if (quote == null) continue;
                accepted = quote.offer(remaining);
            }
            if (accepted.isEmpty()) continue;
            requested.addEnergy(accepted);
            remaining.subtract(accepted);
        }
        return requested.compareTo(buffered) > 0 ? requested.subtract(buffered) : BigNumber.ZERO;
    }
    @Override public long getBufferContainerRequestLong() {
        if (deviceType != FluxDeviceType.POINT) return 0;
        if (demandSnapshotReady) {
            long buffered = getBuffer();
            if (buffered >= highPrecisionDesired) return 0;
            long requested = highPrecisionDesired - buffered;
            if (!getDisableLimit()) {
                requested = Math.min(requested,
                        remainingExactCycleBudget(exactReceived).getEnergyStoredLong());
            }
            return Math.max(0L, requested);
        }
        BigNumber maximum = BigNumber.valueOf(getDisableLimit() ? Long.MAX_VALUE : getLimit());
        return getBufferContainerRequest(maximum).getEnergyStoredLong();
    }
    @Override public BigNumber drainExternalOutputContainer() {
        BigNumber output = externalOutputContainer;
        externalOutputContainer = new BigNumber(0);
        return output;
    }
    @Override protected boolean supportsBigNumberTransfers() { return true; }
    @Override public void onCycleStart() {
        mChange = 0;
        applyPendingExternalInput();
        removed = 0;
        exactRemoved = new BigNumber(0L);
        for (SideTransfer transfer : mTransfers) if (transfer != null) transfer.onCycleStart();
        if (deviceType == FluxDeviceType.POINT) {
            desired = 0;
            highPrecisionDesired = 0;
            demandSnapshotReady = false;
            for (SideTransfer transfer : mTransfers) {
                if (transfer == null) continue;
                long targetLimit = getTransferLimitForTarget(transfer.getTarget());
                if (transfer.hasBigNumberReceiver()) {
                    BigNumber canSend = transfer.send(BigNumber.valueOf(targetLimit), true);
                    desired = saturatingAdd(desired, canSend.getEnergyStoredLong());
                    highPrecisionDesired = saturatingAdd(highPrecisionDesired, canSend.getEnergyStoredLong());
                } else if (transfer.hasBigIntegerReceiver()) {
                    BigNumber canSend = transfer.sendBigIntegerAsBigNumber(BigNumber.valueOf(targetLimit), true);
                    desired = saturatingAdd(desired, canSend.getEnergyStoredLong());
                    highPrecisionDesired = saturatingAdd(highPrecisionDesired, canSend.getEnergyStoredLong());
                } else {
                    DraconicPylonConnector.BatchQuote pylonQuote = transfer.probePylonBatch();
                    long canSend = pylonQuote == null ? transfer.send(targetLimit, true) : pylonQuote.asLong();
                    desired = saturatingAdd(desired, canSend);
                    highPrecisionDesired = saturatingAdd(highPrecisionDesired, canSend);
                }
            }
            demandSnapshotReady = true;
        }
    }
    @Override public void onCycleEnd() {
        if (deviceType == FluxDeviceType.POINT) {
            sendToBigNumberConsumers();
            sendToBigIntegerConsumers();
            sendToLongConsumers();
        }
        mChange = getDisplayChange();
        received = 0;
        externalReceived = 0;
        removed = 0;
        exactReceived = new BigNumber(0L);
        exactRemoved = new BigNumber(0L);
    }

    private long getDisplayChange() {
        if (deviceType == FluxDeviceType.PLUG) return externalReceived;
        if (deviceType == FluxDeviceType.POINT) return removed <= 0 ? 0 : -removed;
        return saturatingDifference(received, removed);
    }
    private void sendToBigNumberConsumers() {
        for (SideTransfer transfer : mTransfers) {
            if (transfer == null || !transfer.hasBigNumberReceiver()) continue;
            BigNumber available = ultimateHandler.getContainer().deepCopy();
            if (available.isEmpty()) return;
            if (!getDisableLimit()) {
                BigNumber budget = remainingExactCycleBudget(exactRemoved);
                if (budget.isEmpty()) return;
                available = available.quote(budget);
            }
            BigNumber reserved = ultimateHandler.extractContainer(available);
            if (reserved.isEmpty()) continue;
            BigNumber sent = transfer.send(reserved, false);
            if (sent == null || sent.signum() <= 0) {
                ultimateHandler.addEnergyContainer(reserved);
                continue;
            }
            if (sent.compareTo(reserved) > 0) sent = reserved.deepCopy();
            if (sent.compareTo(reserved) < 0) {
                BigNumber refund = reserved.deepCopy();
                refund.subtract(sent);
                ultimateHandler.addEnergyContainer(refund);
            }
            if (sent.isEmpty()) continue;
            recordRemoved(sent);
            externalOutputContainer.addEnergy(sent);
        }
    }

    private void sendToBigIntegerConsumers() {
        for (SideTransfer transfer : mTransfers) {
            if (transfer == null || transfer.hasBigNumberReceiver()
                    || !transfer.hasBigIntegerReceiver()) continue;
            BigNumber available = ultimateHandler.getContainer().deepCopy();
            if (available.isEmpty()) return;
            if (!getDisableLimit()) {
                BigNumber budget = remainingExactCycleBudget(exactRemoved);
                if (budget.isEmpty()) return;
                available = available.quote(budget);
            }
            BigNumber reserved = ultimateHandler.extractContainer(available);
            if (reserved.isEmpty()) continue;
            BigNumber sent = transfer.sendBigIntegerAsBigNumber(reserved, false);
            if (sent == null || sent.signum() <= 0) {
                ultimateHandler.addEnergyContainer(reserved);
                continue;
            }
            if (sent.compareTo(reserved) > 0) sent = reserved.deepCopy();
            if (sent.compareTo(reserved) < 0) {
                BigNumber refund = reserved.deepCopy();
                refund.subtract(sent);
                ultimateHandler.addEnergyContainer(refund);
            }
            if (sent.isEmpty()) continue;
            recordRemoved(sent);
            externalOutputContainer.addEnergy(sent);
        }
    }

    private void sendToLongConsumers() {
        for (SideTransfer transfer : mTransfers) {
            if (transfer == null || transfer.hasBigNumberReceiver() || transfer.hasBigIntegerReceiver()) continue;
            BigNumber available = ultimateHandler.getContainer().deepCopy();
            if (available.isEmpty()) return;
            if (!getDisableLimit()) {
                BigNumber budget = remainingExactCycleBudget(exactRemoved);
                if (budget.isEmpty()) return;
                available = available.quote(budget);
            }

            DraconicPylonConnector.BatchQuote pylonQuote = transfer.getPylonBatchQuote();
            if (pylonQuote != null) {
                sendToPylon(transfer, pylonQuote.offer(available));
                continue;
            }

            long targetLimit = getTransferLimitForTarget(transfer.getTarget());
            if (targetLimit <= 0) continue;
            long offered = available.quote(BigNumber.valueOf(targetLimit)).getEnergyStoredLong();
            if (offered <= 0) continue;
            long reserved = ultimateHandler.extractChunk(offered);
            if (reserved <= 0) continue;
            long sent = transfer.send(reserved, false);
            if (sent < reserved) {
                ultimateHandler.addEnergyLong(reserved - sent);
            }
            recordRemoved(sent);
            recordExternalOutput(sent);
        }
    }

    private void sendToPylon(SideTransfer transfer, BigNumber available) {
        if (available == null || available.isEmpty()) return;
        BigNumber buffer = ultimateHandler.getContainer().deepCopy();
        BigDecimal finiteBalance = buffer.toExactTransferDecimal();
        BigDecimal exactOffer = available.toExactTransferDecimal();
        if (exactOffer == null) return;
        if (finiteBalance != null && finiteBalance.compareTo(exactOffer) < 0) return;

        ultimateHandler.extractContainer(buffer.deepCopy());
        ultimateHandler.addEnergyContainer(pylonBalanceAfter(buffer, available,
                finiteBalance, exactOffer));
        BigNumber sent = transfer.sendPylonBatch(available);
        if (sent.compareTo(available) < 0) {
            ultimateHandler.extractContainer(ultimateHandler.getContainer().deepCopy());
            ultimateHandler.addEnergyContainer(pylonBalanceAfter(buffer, sent,
                    finiteBalance, sent.toExactTransferDecimal()));
        }
        if (!sent.isEmpty()) {
            recordRemoved(sent);
            externalOutputContainer.addEnergy(sent);
        }
    }

    private static BigNumber pylonBalanceAfter(BigNumber balance, BigNumber debit,
                                               @Nullable BigDecimal concreteBalance,
                                               @Nullable BigDecimal concreteDebit) {
        if (debit == null || debit.isEmpty()) return balance;
        if (balance.compareTo(debit) == 0) return BigNumber.ZERO;
        if (concreteBalance != null && concreteDebit != null) {
            long largest = Math.max((long) concreteBalance.precision() - concreteBalance.scale(),
                    (long) concreteDebit.precision() - concreteDebit.scale());
            long span = largest + Math.max(concreteBalance.scale(), concreteDebit.scale());
            if (span <= 65_000) {
                return BigNumber.fromBigDecimal(concreteBalance.subtract(concreteDebit));
            }
        }
        BigNumber remainder = balance.deepCopy();
        return remainder.subtract(debit);
    }
    /** Caps the capability path as well as active transfer, without changing legacy defaults. */
    public BigNumber quoteExternalInput(BigNumber maximum) {
        return quoteConfiguredLimit(maximum, exactReceived);
    }

    public BigNumber quoteExternalOutput(BigNumber maximum) {
        return quoteConfiguredLimit(maximum, exactRemoved);
    }

    private BigNumber quoteConfiguredLimit(BigNumber maximum, BigNumber transferred) {
        return exactLimit == null || getDisableLimit() ? maximum.deepCopy()
                : maximum.quote(remainingExactCycleBudget(transferred));
    }

    public long receive(long maxReceive, @Nonnull Direction side, boolean simulate, long bufferLimiter) {
        if (deviceType == FluxDeviceType.POINT || maxReceive <= 0) return 0;
        long bufferValue = getBuffer();
        if (bufferLimiter <= bufferValue) return 0;
        long availableBuffer = bufferLimiter - bufferValue;
        SideTransfer transfer = mTransfers[side.get3DDataValue()];
        long targetLimit = getTransferLimitForTarget(transfer == null ? null : transfer.getTarget());
        long amount = Math.min(maxReceive, Math.min(availableBuffer,
                remainingCycleBudget(received, exactReceived, targetLimit)));
        if (amount <= 0) return 0;
        if (!simulate) {
            ultimateHandler.addEnergyLong(amount);
            recordReceived(amount);
            externalReceived = saturatingAdd(externalReceived, amount);
            recordExternalInput(amount);
            if (transfer != null) transfer.receive(amount);
        }
        return amount;
    }
    public long extract(long maxExtract, @Nonnull Direction side, boolean simulate, long bufferLimiter) {
        if (deviceType == FluxDeviceType.PLUG || maxExtract <= 0) return 0;
        SideTransfer transfer = mTransfers[side.get3DDataValue()];
        long amount = Math.min(maxExtract, remainingCycleBudget(removed, exactRemoved,
                getTransferLimitForTarget(transfer == null ? null : transfer.getTarget())));
        long result = simulate ? ultimateHandler.quoteChunk(amount) : ultimateHandler.extractChunk(amount);
        if (!simulate && result > 0) {
            recordRemoved(result);
            recordExternalOutput(result);
        }
        return result;
    }
    @Override public void addToBuffer(long energy) {
        if (energy <= 0) return;
        ultimateHandler.addEnergyLong(energy);
        recordReceived(energy);
    }
    @Override public long removeFromBuffer(long energy) {
        if (energy <= 0) return 0;
        long result = ultimateHandler.extractChunk(energy);
        recordRemoved(result);
        return result;
    }

    @Override public void writeCustomTag(@Nonnull CompoundTag tag, byte type) {
        super.writeCustomTag(tag, type);
        if (hasPersistentContainer(type) && exactLimit != null) {
            tag.putString(UltimateTransferLimit.TAG, exactLimit.text());
        }
        tag.putLong(FluxConstants.ENERGY, getBuffer());
        if (type == FluxConstants.NBT_SAVE_ALL || type == FluxConstants.NBT_TILE_DROP) {
            ultimateHandler.writeCustomTag(tag);
        }
        if (type == FluxConstants.NBT_TILE_UPDATE) {
            removeLargeState(tag);
            writeSummary(tag);
        }
    }
    @Override public void readCustomTag(@Nonnull CompoundTag tag, byte type) {
        super.readCustomTag(tag, type);
        if (hasPersistentContainer(type)) {
            exactLimit = null;
            if (tag.contains(UltimateTransferLimit.TAG, Tag.TAG_STRING)) {
                UltimateTransferLimit parsed = UltimateTransferLimit.parse(tag.getString(UltimateTransferLimit.TAG));
                if (parsed != null && parsed.amount() != null) storeExactLimit(parsed);
            }
        }
        if (type == FluxConstants.NBT_TILE_UPDATE && tag.getBoolean(SUMMARY_MARKER)) {
            clientDisplayBuffer = Math.max(0, tag.getLong(FluxConstants.ENERGY));
            useClientDisplayBuffer = true;
            return;
        }
        if (!hasPersistentContainer(type)) return;
        if (UltimateFluxStorageHandler.hasPersistentState(tag)) {
            useClientDisplayBuffer = false;
            ultimateHandler.readCustomTag(tag);
        } else if (tag.contains(FluxConstants.ENERGY)) {
            ultimateHandler.setEnergy(BigInteger.valueOf(Math.max(0, tag.getLong(FluxConstants.ENERGY))));
        }
    }
    @Override public void writePacketBuffer(@Nonnull FriendlyByteBuf buf, byte type) {
        super.writePacketBuffer(buf, type);
        if (type == FluxConstants.DEVICE_S2C_GUI_SYNC) {
            long revision = ultimateHandler.getStateRevision();
            boolean fullSnapshot = fullGuiSnapshotPending
                    || (guiSyncsSinceFullSnapshot >= 200 && revision != lastFullGuiRevision);
            buf.writeBoolean(fullSnapshot);
            if (fullSnapshot) {
                ultimateHandler.writePacketState(buf);
                fullGuiSnapshotPending = false;
                guiSyncsSinceFullSnapshot = 0;
                lastFullGuiRevision = revision;
            } else {
                guiSyncsSinceFullSnapshot++;
            }
        }
    }
    @Override public void readPacketBuffer(@Nonnull FriendlyByteBuf buf, byte type) {
        super.readPacketBuffer(buf, type);
        if (type == FluxConstants.DEVICE_S2C_GUI_SYNC && buf.readBoolean()) {
            ultimateHandler.readPacketState(buf);
        }
    }
    private static boolean hasPersistentContainer(byte type) {
        return type == FluxConstants.NBT_SAVE_ALL || type == FluxConstants.NBT_TILE_UPDATE
                || type == FluxConstants.NBT_TILE_DROP;
    }
    private static void removeLargeState(CompoundTag tag) {
        tag.remove(UltimateFluxStorageHandler.PERSISTENT_STATE_KEY);
        tag.remove("container_state");
        tag.remove("energy_symbol");
        if (!tag.contains("components")) return;
        CompoundTag components = tag.getCompound("components");
        components.remove("symbol_energy");
        tag.put("components", components);
    }
    private void writeSummary(CompoundTag tag) {
        tag.putBoolean(SUMMARY_MARKER, true);
        tag.putInt("state_level", getStateLevel());
        tag.putLong("overflow_count", getOverflowCount());
        tag.putLong("state_fingerprint", ultimateHandler.getStateRevision());
        tag.putBoolean("energy_infinite", isInfinite());
    }
    private static long getTransferLimitForTarget(@Nullable BlockEntity target) {
        if (target == null) return FluxConfig.defaultTransferLimit;
        String className = target.getClass().getName().toLowerCase();
        for (Map.Entry<String, Long> entry : FluxConfig.modTransferLimits.entrySet()) {
            if (className.contains(entry.getKey().toLowerCase())) {
                return entry.getValue() == FluxConfig.BIGINT_TRANSFER_LIMIT ? Long.MAX_VALUE : entry.getValue();
            }
        }
        return FluxConfig.defaultTransferLimit;
    }
    private long remainingCycleBudget(long transferred, BigNumber exactTransferred, long targetLimit) {
        if (!getDisableLimit() && exactLimit != null) {
            return Math.min(remainingExactCycleBudget(exactTransferred).getEnergyStoredLong(),
                    Math.max(0L, targetLimit - Math.min(transferred, targetLimit)));
        }
        long cycleLimit = getDisableLimit() ? targetLimit : Math.min(getLimit(), targetLimit);
        return transferred >= cycleLimit ? 0 : cycleLimit - transferred;
    }

    private BigNumber remainingExactCycleBudget(BigNumber transferred) {
        if (getDisableLimit()) return null;
        BigNumber limit = exactLimit == null ? BigNumber.valueOf(getLimit()) : exactLimit.amount().deepCopy();
        if (transferred != null && transferred.compareTo(limit) >= 0) {
            return new BigNumber(0L);
        }
        if (transferred == null || transferred.isEmpty()) return limit;
        limit.subtract(transferred);
        return limit;
    }

    private void recordReceived(long amount) {
        if (amount <= 0) return;
        received = saturatingAdd(received, amount);
        exactReceived.addEnergy(amount);
    }

    private void recordReceived(BigNumber amount) {
        if (amount == null || amount.isEmpty()) return;
        received = saturatingAdd(received, amount.getEnergyStoredLong());
        exactReceived.addEnergy(amount);
    }

    private void recordRemoved(long amount) {
        if (amount <= 0) return;
        removed = saturatingAdd(removed, amount);
        exactRemoved.addEnergy(amount);
    }

    private void recordRemoved(BigNumber amount) {
        if (amount == null || amount.isEmpty()) return;
        removed = saturatingAdd(removed, amount.getEnergyStoredLong());
        exactRemoved.addEnergy(amount);
    }
    private static long saturatingAdd(long current, long amount) {
        return amount > 0 && current > Long.MAX_VALUE - amount ? Long.MAX_VALUE : current + amount;
    }
    private static long saturatingDifference(long positive, long negative) {
        if (negative > 0 && positive < Long.MIN_VALUE + negative) return Long.MIN_VALUE;
        return positive - negative;
    }
}
