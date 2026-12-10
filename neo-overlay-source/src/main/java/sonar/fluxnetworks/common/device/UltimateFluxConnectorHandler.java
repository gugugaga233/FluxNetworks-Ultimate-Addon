package sonar.fluxnetworks.common.device;

import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.level.block.entity.BlockEntity;
import sonar.fluxnetworks.FluxConfig;
import sonar.fluxnetworks.api.FluxConstants;
import sonar.fluxnetworks.api.device.FluxDeviceType;
import sonar.fluxnetworks.api.energy.BigNumber;
import sonar.fluxnetworks.common.data.FluxDeviceConfigComponent;
import sonar.fluxnetworks.common.device.energy.container.ContainerState;
import sonar.fluxnetworks.common.integration.energy.DraconicPylonConnector;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

public class UltimateFluxConnectorHandler extends FluxConnectorHandler implements InternalBigNumberTransfer {

    private final UltimateFluxStorageHandler ultimateHandler = new UltimateFluxStorageHandler();
    private final int energyState;
    private FluxDeviceType deviceType;
    private long desired;
    /** Total input used by the current network cycle for per-cycle budgeting. */
    private long received;
    /** Input received from an adjacent external machine, used by the GUI only. */
    private long externalReceived;
    private long removed;
    /**
     * Exact per-cycle input/output counters.  The legacy long counters above
     * are only projections for the old GUI/statistics APIs; they must not be
     * used to budget a BigNumber transfer because they saturate at
     * Long.MAX_VALUE.
     */
    private BigNumber exactReceived = new BigNumber(0);
    private BigNumber exactRemoved = new BigNumber(0);
    private boolean demandSnapshotReady;
    private BigNumber externalOutputContainer = new BigNumber(0);
    @Nullable
    private String widePointOutput;
    @Nullable
    private UltimateTransferLimit exactLimit;

    public UltimateFluxConnectorHandler(int energyState) {
        this.energyState = energyState;
        ultimateHandler.getEnergyStorage().setStateLevel(energyState);
        setLimit(FluxConfig.defaultLimit);
    }

    public void setDeviceType(FluxDeviceType deviceType) { this.deviceType = deviceType; }
    @Nullable
    public String getWidePointOutput() { return widePointOutput; }

    public String getFiniteLimitText() {
        return exactLimit == null ? Long.toString(getRawLimit()) : exactLimit.text();
    }

    public Optional<String> getSavedLimitText() {
        return exactLimit == null ? Optional.empty() : Optional.of(exactLimit.text());
    }

    @Override
    public void setLimit(long limit) {
        super.setLimit(limit);
        exactLimit = null;
    }

    private void readExactLimit(String value) {
        UltimateTransferLimit parsed = UltimateTransferLimit.parse(value);
        if (parsed == null || parsed.amount() == null) return;
        storeExactLimit(parsed);
    }

    private void storeExactLimit(UltimateTransferLimit parsed) {
        super.setLimit(parsed.amount().getEnergyStoredLong());
        exactLimit = parsed;
    }

    @Override
    public boolean changeSettings(@Nonnull CompoundTag tag) {
        if (!tag.contains(UltimateTransferLimit.TAG)) return super.changeSettings(tag);
        UltimateTransferLimit parsed = UltimateTransferLimit.parse(tag.getString(UltimateTransferLimit.TAG));
        CompoundTag settings = tag.copy();
        settings.remove(FluxConstants.LIMIT);
        settings.remove(FluxConstants.DISABLE_LIMIT);
        boolean sort = super.changeSettings(settings);
        if (parsed != null) {
            if (parsed.amount() != null) storeExactLimit(parsed);
            // A copied finite limit can coexist with bypass mode.
            if (parsed.amount() == null) setDisableLimit(true);
            else if (tag.contains(FluxConstants.DISABLE_LIMIT)) {
                setDisableLimit(tag.getBoolean(FluxConstants.DISABLE_LIMIT));
            }
        }
        return sort;
    }

    @Override
    public void applyConfiguration(FluxDeviceConfigComponent configuration, long energy) {
        super.applyConfiguration(configuration, energy);
        if (configuration.limit().isPresent()) exactLimit = null;
        configuration.ultimateLimit().ifPresent(this::readExactLimit);
    }
    public int getEnergyState() { return energyState; }
    public UltimateFluxStorageHandler getUltimateHandler() { return ultimateHandler; }
    public BigInteger getStoredEnergyBigInteger() { return ultimateHandler.getStoredEnergyBigInteger(); }
    public int getStateLevel() { return ultimateHandler.getStateLevel(); }
    public long getOverflowCount() { return ultimateHandler.getOverflowCount(); }
    public boolean isInfinite() { return ultimateHandler.isInfinite(); }
    public boolean isUncountable() { return ultimateHandler.isUncountable(); }

    @Override
    public long getBuffer() {
        return ultimateHandler.getContainer().getEnergyStoredLong();
    }

    @Override
    public long getRequest() {
        if (deviceType == FluxDeviceType.POINT) {
            // Each source sees only the part of this cycle's demand that
            // earlier sources and the existing point buffer haven't covered.
            return Math.max(0, Math.min(desired, getLimit()) - getBuffer());
        }
        return getBuffer();
    }

    @Override
    public BigNumber getBufferContainer() {
        return ultimateHandler.getContainer().deepCopy();
    }

    @Override
    public void addToBufferContainer(BigNumber energy) {
        if (energy == null || energy.isEmpty()) return;
        BigNumber accepted = energy.deepCopy();
        ultimateHandler.addEnergyContainer(accepted);
        recordReceived(accepted);
    }

    /**
     * Commits exact energy received from an adjacent external capability.
     * Internal network transfers must continue to use addToBufferContainer()
     * so they do not appear as external Plug GUI flow.
     */
    public void addExternalEnergyContainer(BigNumber energy) {
        if (energy == null || energy.isEmpty()) return;
        BigNumber accepted = energy.deepCopy();
        ultimateHandler.addEnergyContainer(accepted);
        recordReceived(accepted);
        externalReceived = saturatingAdd(externalReceived, accepted.getEnergyStoredLong());
    }

    @Override
    public BigNumber removeFromBufferContainer(BigNumber maximum) {
        if (maximum == null || maximum.isEmpty()) return new BigNumber(0);
        BigNumber extracted = ultimateHandler.extractContainer(maximum.deepCopy());
        recordRemoved(extracted);
        return extracted;
    }

    @Override
    public BigNumber getBufferContainerRequest(BigNumber available) {
        if (deviceType != FluxDeviceType.POINT || available == null || available.signum() <= 0) {
            return new BigNumber(0);
        }
        BigNumber buffered = ultimateHandler.getContainer().deepCopy();
        BigNumber remaining = buffered.deepCopy();
        remaining.addEnergy(available);
        // Exact receivers own this path, so the request stays in BigNumber precision.
        // A finite connector budget still applies here; only its saturated long projection
        // is bypassed.  Ordinary long/int targets are handled by sendToLongConsumers() below.
        BigNumber budget = remainingExactCycleBudget(exactReceived);
        if (budget != null) {
            if (budget.isEmpty()) return new BigNumber(0);
            remaining = remaining.quote(budget);
        }
        BigNumber requested = new BigNumber(0);
        for (SideTransfer transfer : mTransfers) {
            if (transfer == null || remaining.isEmpty()) continue;
            BigNumber accepted;
            if (transfer.hasBigNumberReceiver()) {
                // BigNumber is the strongest external contract.  Do not try
                // BigInteger/long/int again when this capability exists but
                // is currently full or disabled.
                accepted = transfer.send(limitExactTargetOffer(transfer, remaining), true);
            } else if (transfer.hasBigIntegerReceiver()) {
                // Legacy Dyson-style capabilities are the second tier.  Keep
                // the offer in BigInteger form and only project the accepted
                // result back into the internal BigNumber container.
                accepted = transfer.sendBigIntegerAsBigNumber(limitExactTargetOffer(transfer, remaining), true);
            } else {
                var pylonQuote = transfer.getPylonBatchQuote();
                if (pylonQuote == null) continue;
                accepted = pylonQuote.offer(remaining);
            }
            if (accepted.isEmpty()) continue;
            requested.addEnergy(accepted);
            remaining.subtract(accepted);
        }
        requested.subtract(buffered);
        return requested;
    }

    private static BigNumber limitExactTargetOffer(SideTransfer transfer, BigNumber available) {
        long limit = getExactTargetLimit(transfer.getTarget());
        return limit == Long.MAX_VALUE ? available : available.quote(BigNumber.valueOf(limit));
    }

    @Override
    public long getBufferContainerRequestLong() {
        if (deviceType != FluxDeviceType.POINT) return 0;
        long request = demandSnapshotReady ? getRequest() : 0;
        if (demandSnapshotReady && !getDisableLimit()) {
            request = Math.min(request, remainingCycleBudget(exactReceived, received, Long.MAX_VALUE));
        }
        for (SideTransfer transfer : mTransfers) {
            if (transfer != null && (transfer.hasBigNumberReceiver() || transfer.hasBigIntegerReceiver())) {
                // Preserve the exact receivers' compatibility projection even
                // if the existing buffer has already saturated the long view.
                long exactRequest = getBufferContainerRequest(BigNumber.valueOf(Long.MAX_VALUE))
                        .getEnergyStoredLong();
                return Math.max(request, exactRequest);
            }
        }
        return request;
    }

    @Override
    public BigNumber drainExternalOutputContainer() {
        BigNumber output = externalOutputContainer;
        externalOutputContainer = new BigNumber(0);
        return output;
    }

    @Override
    protected boolean supportsBigNumberTransfers() {
        return true;
    }

    @Override
    public void onCycleStart() {
        mChange = 0;
        applyPendingExternalInput();
        received = 0;
        exactReceived = new BigNumber(0);
        removed = 0;
        exactRemoved = new BigNumber(0);
        for (SideTransfer transfer : mTransfers) {
            if (transfer != null) transfer.onCycleStart();
        }
        if (deviceType == FluxDeviceType.POINT) {
            desired = 0;
            demandSnapshotReady = false;
            for (SideTransfer transfer : mTransfers) {
                if (transfer == null) continue;
                long targetLimit = getTransferLimitForTarget(transfer.getTarget());
                if (transfer.hasBigNumberReceiver()) {
                    // A BigNumber receiver must be probed through the exact
                    // endpoint.  A target's long/int compatibility limit is
                    // not a valid demand ceiling for this path.
                    BigNumber canSend = transfer.send(BigNumber.valueOf(Long.MAX_VALUE), true);
                    desired = saturatingAdd(desired, canSend.getEnergyStoredLong());
                } else if (transfer.hasBigIntegerReceiver()) {
                    BigNumber canSend = transfer.sendBigIntegerAsBigNumber(
                            BigNumber.valueOf(Long.MAX_VALUE), true);
                    desired = saturatingAdd(desired, canSend.getEnergyStoredLong());
                } else {
                    var pylonQuote = transfer.probePylonBatch();
                    long canSend = pylonQuote != null ? pylonQuote.asLong()
                            : transfer.send(targetLimit, true);
                    desired = saturatingAdd(desired, canSend);
                }
            }
            demandSnapshotReady = true;
        }
    }

    @Override
    public void onCycleEnd() {
        widePointOutput = null;
        if (deviceType == FluxDeviceType.POINT) {
            sendToBigNumberConsumers();
            sendToBigIntegerConsumers();
            sendToLongConsumers();
        }
        // A connector's GUI reports external flow, not the net change of its
        // internal buffer.  A point can receive from the network and deliver
        // the same amount to its target in one cycle; subtracting the two
        // counters made that normal case appear as "0 FE/t".  Keep the same
        // semantics as the regular Flux handlers: plugs show input and points
        // show output.
        mChange = getDisplayChange();
        if (widePointOutput != null) widePointOutput = DraconicPylonConnector.getTenExaRateLabel(exactRemoved);
        if (widePointOutput == null && deviceType == FluxDeviceType.POINT && removed == Long.MAX_VALUE
                && exactRemoved.compareTo(BigNumber.valueOf(Long.MAX_VALUE)) > 0) {
            BigDecimal exact = exactRemoved.toExactTransferDecimal();
            if (exact != null) {
                widePointOutput = exact.compareTo(BigDecimal.valueOf(1, -21)) < 0
                        ? "-" + exact.toBigInteger()
                        : "-" + exact.round(MathContext.DECIMAL32).stripTrailingZeros();
            } else {
                widePointOutput = formatSymbolicOutput(exactRemoved);
            }
        }
        received = 0;
        externalReceived = 0;
        removed = 0;
        exactReceived = new BigNumber(0);
        exactRemoved = new BigNumber(0);
    }

    private static String formatSymbolicOutput(BigNumber amount) {
        try {
            String exponent = amount.toBigIntegerExponent().toString();
            String prefix = "-" + amount.getCoefficient().round(MathContext.DECIMAL32).stripTrailingZeros() + "e";
            return prefix + (exponent.length() <= 64 ? exponent : exponent.substring(0, 60) + "…");
        } catch (ArithmeticException ignored) {
            return "≤-1e(2^4096)";
        }
    }

    private long getDisplayChange() {
        if (deviceType == FluxDeviceType.PLUG) {
            return externalReceived;
        }
        if (deviceType == FluxDeviceType.POINT) {
            return removed <= 0 ? 0 : -removed;
        }
        return saturatingDifference(received, removed);
    }

    private void sendToBigNumberConsumers() {
        for (SideTransfer transfer : mTransfers) {
            if (transfer == null || !transfer.hasBigNumberReceiver()) continue;
            BigNumber available = ultimateHandler.getContainer().deepCopy();
            if (available.isEmpty()) return;
            long targetLimit = getExactTargetLimit(transfer.getTarget());
            BigNumber budget = remainingExactCycleBudget(exactRemoved, targetLimit);
            if (budget != null) {
                if (budget.isEmpty()) return;
                available = available.quote(budget);
            }
            // The exact capability remains the authoritative transfer contract,
            // but configured connector and target limits still bound this cycle.
            // Do not preflight the receiver and then call it again with the
            // same payload.  Extract, commit once, and refund whatever the
            // receiver could not accept.  This preserves exact accounting and
            // removes one capability call (and one expensive simulation) per
            // high-precision target per cycle.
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
            long targetLimit = getExactTargetLimit(transfer.getTarget());
            BigNumber budget = remainingExactCycleBudget(exactRemoved, targetLimit);
            if (budget != null) {
                if (budget.isEmpty()) return;
                available = available.quote(budget);
            }
            // BigInteger remains an exact capability tier: do not narrow the
            // payload to primitive long before the exact boundary is reached.

            // The legacy public transfer budget is long-sized.  A BigInteger
            // receiver still avoids the int cap, while very large internal
            // values are emitted in Long.MAX_VALUE-sized exact chunks.
            // As with BigNumber receivers, commit once and refund shortfall
            // instead of simulating the same external call twice.
            BigNumber reserved = ultimateHandler.extractContainer(available);
            if (reserved.isEmpty()) continue;
            BigNumber sent = transfer.sendBigIntegerAsBigNumber(reserved, false);
            if (sent == null || sent.signum() <= 0) {
                ultimateHandler.addEnergyContainer(reserved);
                continue;
            }
            if (sent.compareTo(reserved) > 0) sent = reserved;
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

    /**
     * Sends to legacy long/int targets after the exact-capability passes.
     * The old implementation kept one primitive {@code remaining} value for
     * the whole loop.  In bypass mode a single Long.MAX_VALUE-sized send made
     * that value zero and prevented all following targets from receiving,
     * even when the BigNumber cache still contained energy.  The exact cache
     * is now the source of truth; each legacy target is limited only at its
     * own long boundary, while a configured connector limit is shared exactly.
     */
    private void sendToLongConsumers() {
        for (SideTransfer transfer : mTransfers) {
            if (transfer == null || transfer.hasBigNumberReceiver()
                    || transfer.hasBigIntegerReceiver()) continue;

            BigNumber available = ultimateHandler.getContainer().deepCopy();
            if (available.isEmpty()) return;

            if (!getDisableLimit()) {
                BigNumber budget = remainingExactCycleBudget(exactRemoved);
                if (budget.isEmpty()) return;
                available = available.quote(budget);
            }

            var pylonQuote = transfer.getPylonBatchQuote();
            if (pylonQuote != null) {
                sendToPylon(transfer, pylonQuote.offer(available));
                continue;
            }

            long targetLimit = getTransferLimitForTarget(transfer.getTarget());
            if (targetLimit <= 0) continue;
            available = available.quote(BigNumber.valueOf(targetLimit));
            long offered = available.getEnergyStoredLong();
            if (offered <= 0) continue;

            // Reserve first and commit once.  A real send returns the actual
            // accepted amount; any shortfall is refunded below.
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
        if (available.isEmpty()) return;
        BigNumber buffer = ultimateHandler.getContainer().deepCopy();
        BigDecimal finiteBalance = buffer.toExactTransferDecimal();
        BigDecimal exactOffer = available.toExactTransferDecimal();
        if (exactOffer == null) return;
        if (finiteBalance != null && finiteBalance.compareTo(exactOffer) < 0) return;
        ultimateHandler.extractContainer(buffer.deepCopy());
        ultimateHandler.addEnergyContainer(pylonBalanceAfter(buffer, available, finiteBalance, exactOffer));
        BigNumber sent = transfer.sendPylonBatch(available);
        if (sent.compareTo(available) < 0) {
            ultimateHandler.extractContainer(ultimateHandler.getContainer().deepCopy());
            ultimateHandler.addEnergyContainer(pylonBalanceAfter(buffer, sent, finiteBalance,
                    sent.toExactTransferDecimal()));
        }
        if (!sent.isEmpty()) {
            recordRemoved(sent);
            externalOutputContainer.addEnergy(sent);
            String rateLabel = DraconicPylonConnector.getTenExaRateLabel(sent);
            if (rateLabel != null) widePointOutput = rateLabel;
        }
    }

    private static BigNumber pylonBalanceAfter(BigNumber balance, BigNumber debit,
                                              @Nullable BigDecimal concreteBalance, @Nullable BigDecimal concreteDebit) {
        if (debit.isEmpty()) return balance;
        if (balance.compareTo(debit) == 0) return BigNumber.ZERO;
        if (concreteBalance != null && concreteDebit != null) {
            long largest = Math.max((long) concreteBalance.precision() - concreteBalance.scale(),
                    (long) concreteDebit.precision() - concreteDebit.scale());
            long span = largest + Math.max(concreteBalance.scale(), concreteDebit.scale());
            // Keep an exact remainder when it fits the existing NBT coefficient string.
            if (span <= 65_000) return BigNumber.fromBigDecimal(concreteBalance.subtract(concreteDebit));
        }
        BigNumber remainder = balance.deepCopy();
        return remainder.subtract(debit);
    }

    public long receive(long maxReceive, @Nonnull Direction side, boolean simulate, long bufferLimiter) {
        if (deviceType == FluxDeviceType.POINT || maxReceive <= 0) return 0;
        long bufferValue = getBuffer();
        if (bufferLimiter <= bufferValue) return 0;
        long availableBuffer = bufferLimiter - bufferValue;
        SideTransfer transfer = mTransfers[side.get3DDataValue()];
        long targetLimit = getTransferLimitForTarget(transfer == null ? null : transfer.getTarget());
        long amount = Math.min(maxReceive, Math.min(availableBuffer,
                remainingCycleBudget(exactReceived, received, targetLimit)));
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

    /**
     * Exact external input with the network-level buffer demand boundary.
     * {@code Long.MAX_VALUE} is the saturated legacy projection and therefore
     * means that no finite network buffer cap is available for this call.
     */
    public BigNumber receive(BigNumber maximum, @Nonnull Direction side, boolean simulate,
                             long bufferLimiter) {
        if (deviceType == FluxDeviceType.POINT || maximum == null || maximum.signum() <= 0) {
            return new BigNumber(0);
        }
        SideTransfer transfer = mTransfers[side.get3DDataValue()];
        long targetLimit = getExactTargetLimit(transfer == null ? null : transfer.getTarget());
        BigNumber amount = maximum.deepCopy();
        BigNumber budget = remainingExactCycleBudget(exactReceived, targetLimit);
        if (budget != null) {
            if (budget.isEmpty()) return new BigNumber(0);
            amount = amount.quote(budget);
        }
        if (bufferLimiter < Long.MAX_VALUE) {
            BigNumber buffered = getBufferContainer();
            BigNumber networkBudget = BigNumber.valueOf(bufferLimiter);
            if (buffered.compareTo(networkBudget) >= 0) return new BigNumber(0);
            networkBudget.subtract(buffered);
            amount = amount.quote(networkBudget);
        }
        if (amount.isEmpty()) return new BigNumber(0);
        if (!simulate) {
            addExternalEnergyContainer(amount);
            if (transfer != null) transfer.receive(amount.getEnergyStoredLong());
        }
        return amount;
    }

    /**
     * Extracts BigNumber energy for an adjacent Ultimate Point capability.
     * The capability must share the same target and exact per-cycle limits as
     * the long path; only the requested amount and the storage operation stay
     * in the BigNumber domain.
     */
    public BigNumber extract(BigNumber maximum, @Nonnull Direction side, boolean simulate) {
        if (deviceType == FluxDeviceType.PLUG || maximum == null || maximum.signum() <= 0) {
            return new BigNumber(0);
        }
        SideTransfer transfer = mTransfers[side.get3DDataValue()];
        long targetLimit = getExactTargetLimit(transfer == null ? null : transfer.getTarget());
        BigNumber amount = maximum.deepCopy();
        BigNumber budget = remainingExactCycleBudget(exactRemoved, targetLimit);
        if (budget != null) {
            if (budget.isEmpty()) return new BigNumber(0);
            amount = amount.quote(budget);
        }
        BigNumber result = simulate ? ultimateHandler.quoteContainer(amount)
                : ultimateHandler.extractContainer(amount);
        if (!simulate && !result.isEmpty()) {
            recordRemoved(result);
            externalOutputContainer.addEnergy(result);
        }
        return result;
    }

    public long extract(long maxExtract, @Nonnull Direction side, boolean simulate, long bufferLimiter) {
        if (deviceType == FluxDeviceType.PLUG || maxExtract <= 0) return 0;
        SideTransfer transfer = mTransfers[side.get3DDataValue()];
        long targetLimit = getTransferLimitForTarget(transfer == null ? null : transfer.getTarget());
        long amount = Math.min(maxExtract, remainingCycleBudget(exactRemoved, removed, targetLimit));
        long result = simulate ? ultimateHandler.quoteChunk(amount) : ultimateHandler.extractChunk(amount);
        if (!simulate && result > 0) {
            recordRemoved(result);
            recordExternalOutput(result);
        }
        return result;
    }

    @Override
    public void addToBuffer(long energy) {
        if (energy <= 0) return;
        ultimateHandler.addEnergyLong(energy);
        recordReceived(energy);
    }

    @Override
    public long removeFromBuffer(long energy) {
        if (energy <= 0) return 0;
        long result = ultimateHandler.extractChunk(energy);
        recordRemoved(result);
        return result;
    }

    @Override
    public void writeCustomTag(@Nonnull CompoundTag tag, byte type) {
        super.writeCustomTag(tag, type);
        // Keep the legacy long projection for old clients and old integrations.
        tag.putLong(FluxConstants.ENERGY, getBuffer());
        if (hasPersistentContainer(type)) {
            if (exactLimit != null) tag.putString(UltimateTransferLimit.TAG, exactLimit.text());
            ultimateHandler.writeCustomTag(tag);
        }
    }

    @Override
    public void readCustomTag(@Nonnull CompoundTag tag, byte type) {
        super.readCustomTag(tag, type);
        if (!hasPersistentContainer(type)) return;
        exactLimit = null;
        readExactLimit(tag.getString(UltimateTransferLimit.TAG));
        if (tag.contains("container_state") || tag.contains("energy_symbol")) {
            ultimateHandler.readCustomTag(tag);
        } else if (tag.contains(FluxConstants.ENERGY)) {
            // Migrate connector saves written before the BigNumber container was persisted.
            ultimateHandler.setEnergy(BigInteger.valueOf(Math.max(0, tag.getLong(FluxConstants.ENERGY))));
        }
    }

    @Override
    public void writePacketBuffer(@Nonnull FriendlyByteBuf buf, byte type) {
        super.writePacketBuffer(buf, type);
        if (type == FluxConstants.DEVICE_S2C_GUI_SYNC) {
            ContainerState.STREAM_CODEC.encode(buf, ultimateHandler.getContainerState());
            buf.writeUtf(widePointOutput == null ? "" : widePointOutput, 96);
        }
    }

    @Override
    public void readPacketBuffer(@Nonnull FriendlyByteBuf buf, byte type) {
        super.readPacketBuffer(buf, type);
        if (type == FluxConstants.DEVICE_S2C_GUI_SYNC) {
            ultimateHandler.setContainerState(ContainerState.STREAM_CODEC.decode(buf));
            String output = buf.readUtf(96);
            widePointOutput = output.isEmpty() ? null : output;
        }
    }

    private static boolean hasPersistentContainer(byte type) {
        return type == FluxConstants.NBT_SAVE_ALL || type == FluxConstants.NBT_TILE_UPDATE
                || type == FluxConstants.NBT_TILE_DROP;
    }

    private static long getTransferLimitForTarget(@Nullable BlockEntity target) {
        return getTargetLimit(target, FluxConfig.defaultTransferLimit);
    }

    private static long getExactTargetLimit(@Nullable BlockEntity target) {
        long defaultLimit = FluxConfig.defaultTransferLimit;
        // The shipped long transport ceiling is a default for primitive endpoints.
        return getTargetLimit(target, defaultLimit == Long.MAX_VALUE - 1 ? Long.MAX_VALUE : defaultLimit);
    }

    private static long getTargetLimit(@Nullable BlockEntity target, long defaultLimit) {
        if (target == null) return defaultLimit;
        String className = target.getClass().getName().toLowerCase(Locale.ROOT);
        for (Map.Entry<String, Long> entry : FluxConfig.modTransferLimits.entrySet()) {
            if (className.contains(entry.getKey().toLowerCase(Locale.ROOT))) {
                return entry.getValue() == FluxConfig.BIGINT_TRANSFER_LIMIT ? Long.MAX_VALUE : entry.getValue();
            }
        }
        return defaultLimit;
    }

    private long remainingCycleBudget(BigNumber exactTransferred, long transferred, long targetLimit) {
        if (getDisableLimit() || exactLimit == null) {
            long cycleLimit = getDisableLimit() ? targetLimit : Math.min(getLimit(), targetLimit);
            return transferred >= cycleLimit ? 0 : cycleLimit - transferred;
        }
        BigNumber remaining = remainingExactCycleBudget(exactTransferred);
        return Math.min(remaining.getEnergyStoredLong(), Math.max(0, targetLimit - Math.min(transferred, targetLimit)));
    }

    /**
     * Returns the exact remaining connector budget.  A null result means the
     * connector is in bypass mode and therefore has no primitive-sized
     * cycle cap.  Keeping this separate from the legacy budget
     * prevents a saturated long projection from blocking BigNumber traffic.
     */
    private BigNumber remainingExactCycleBudget(BigNumber transferred) {
        return remainingExactCycleBudget(transferred, Long.MAX_VALUE);
    }

    private BigNumber remainingExactCycleBudget(BigNumber transferred, long targetLimit) {
        if (targetLimit <= 0) return new BigNumber(0);
        BigNumber limit = getDisableLimit() ? null :
                (exactLimit == null ? BigNumber.valueOf(getLimit()) : exactLimit.amount().deepCopy());
        if (targetLimit < Long.MAX_VALUE) {
            BigNumber target = BigNumber.valueOf(targetLimit);
            limit = limit == null || target.compareTo(limit) < 0 ? target : limit;
        }
        if (limit == null) return null;
        if (transferred != null && transferred.compareTo(limit) >= 0) {
            return new BigNumber(0);
        }
        if (transferred == null || transferred.isEmpty()) {
            return limit;
        }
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
