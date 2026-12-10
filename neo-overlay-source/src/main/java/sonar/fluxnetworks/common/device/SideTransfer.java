package sonar.fluxnetworks.common.device;

import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.capabilities.BlockCapability;
import sonar.fluxnetworks.api.FluxCapabilities;
import sonar.fluxnetworks.api.energy.BigNumber;
import sonar.fluxnetworks.api.energy.IBlockEnergyConnector;
import sonar.fluxnetworks.api.energy.IBigNumberEnergyStorage;
import sonar.fluxnetworks.common.integration.energy.DraconicPylonConnector;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.lang.reflect.Method;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class SideTransfer {

    /**
     * Legacy BigInteger capabilities are deliberately discovered instead of
     * being part of Flux's public API.  The current API is BigNumber-based;
     * this compatibility path lets an older Dyson/third-party capability sit
     * between BigNumber and the long/int adapters without adding a hard mod
     * dependency or resurrecting Flux's removed IBigInteger API.
     */
    private static final Object BIG_INTEGER_DISCOVERY_LOCK = new Object();
    private static final long BIG_INTEGER_RESCAN_NANOS = 5_000_000_000L;
    private static final String[] BIG_INTEGER_RECEIVE_NAMES = {
            "receiveEnergyBI", "receiveEnergyBigInteger", "receiveEnergy"
    };
    private static volatile List<BlockCapability<?, ?>> BIG_INTEGER_CAPABILITIES = List.of();
    private static volatile Map<BlockCapability<?, ?>, Method[]> BIG_INTEGER_METHODS = Map.of();
    private static volatile long BIG_INTEGER_RESCAN_AT;

    private final Direction mSide;

    @Nullable
    private BlockEntity mTarget;
    @Nullable
    private IBlockEnergyConnector mAdapter;
    @Nullable
    private ItemStack mDisplayStack;
    private boolean mSending;

    /**
     * Capability providers are queried from the server thread.  A network
     * cycle can ask the same side for its capability several times (demand
     * probe, high-precision routing, output and statistics).  NeoForge
     * capability objects are stable for the lifetime of the connected block
     * entity, so keep the classification result for this connection/cycle.
     * The cache is refreshed at the beginning of the next cycle and whenever
     * the connected target changes.  This avoids repeated provider lookups
     * without changing the BigNumber -> BigInteger -> long -> int priority.
     */
    @Nullable
    private IBigNumberEnergyStorage mCachedBigNumberStorage;
    @Nullable
    private Object mCachedBigIntegerStorage;
    @Nullable
    private Method[] mCachedBigIntegerMethods;
    private boolean mBigNumberCapabilityResolved;
    private boolean mBigIntegerCapabilityResolved;
    /** A positive send-direction check can be shared by simulation and commit in one cycle. */
    private boolean mCanSendResolved;
    private boolean mCanSend;
    @Nullable
    private DraconicPylonConnector.BatchQuote mPylonBatchQuote;

    public long mChange;

    public SideTransfer(@Nonnull Direction direction) {
        mSide = direction.getOpposite();
    }

    public void set(@Nullable BlockEntity target, @Nullable IBlockEnergyConnector adapter) {
        if (mTarget != target || mAdapter != adapter) {
            clearCapabilityCache();
        }
        mTarget = target;
        mAdapter = adapter;
        if (target != null) {
            mDisplayStack = new ItemStack(target.getBlockState().getBlock());
        } else {
            mDisplayStack = null;
        }
    }

    public long send(long amount, boolean simulate) {
        if (amount <= 0 || mSending || mTarget == null || mTarget.isRemoved() || mAdapter == null) {
            return 0;
        }
        mSending = true;
        try {
            // Most adapters perform another capability lookup in sendTo().
            // Reuse a positive canSendTo result for the matching commit in
            // this cycle.  A negative result is deliberately not cached so a
            // machine that becomes available again is retried immediately.
            if (!mCanSendResolved) {
                if (!mAdapter.canSendTo(mTarget, mSide)) return 0;
                mCanSend = true;
                mCanSendResolved = true;
            }
            if (!mCanSend) return 0;
            long op = clampTransferResult(mAdapter.sendTo(amount, mTarget, mSide, simulate), amount);
            if (!simulate) {
                mChange -= op;
            }
            return op;
        } finally {
            mSending = false;
        }
    }

    public boolean hasBigNumberReceiver() {
        // This is a capability classification, not a current-capacity check.
        // A full/disabled BigNumber target must not silently fall through to
        // its weaker long or int view in the same tick.
        return getBigNumberStorage() != null;
    }

    @Nullable
    DraconicPylonConnector.BatchQuote probePylonBatch() {
        if (mAdapter == DraconicPylonConnector.INSTANCE && hasUsableTarget()) {
            mPylonBatchQuote = DraconicPylonConnector.INSTANCE.quoteBatch(mTarget, mSide);
        }
        return mPylonBatchQuote;
    }

    @Nullable
    DraconicPylonConnector.BatchQuote getPylonBatchQuote() {
        return mPylonBatchQuote;
    }

    BigNumber sendPylonBatch(BigNumber amount) {
        if (mPylonBatchQuote == null || mSending || !hasUsableTarget()) return BigNumber.ZERO;
        mSending = true;
        try {
            BigNumber accepted = DraconicPylonConnector.INSTANCE.sendBatch(amount, mTarget, mSide);
            mChange = -accepted.getEnergyStoredLong();
            return accepted;
        } finally {
            mSending = false;
        }
    }

    public boolean hasBigNumberCapability() {
        return getBigNumberStorage() != null;
    }

    public BigNumber send(BigNumber amount, boolean simulate) {
        if (amount == null || amount.signum() <= 0 || mSending) return new BigNumber(0);
        IBigNumberEnergyStorage storage = getBigNumberStorage();
        if (storage == null) return new BigNumber(0);
        mSending = true;
        try {
            if (!storage.canReceive()) return new BigNumber(0);
            BigNumber accepted = storage.receiveEnergy(amount.deepCopy(), simulate);
            return clampTransferResult(accepted, amount);
        } catch (RuntimeException ignored) {
            // A broken third-party capability must not abort the network tick.
            return new BigNumber(0);
        } finally {
            mSending = false;
        }
    }

    /**
     * Sends through a legacy BigInteger capability.  This method is only
     * called by Ultimate connectors; ordinary Flux Points never enter this
     * path.  The offer is a BigInteger so it is not truncated to int.
     */
    public BigInteger send(BigInteger amount, boolean simulate) {
        if (amount == null || amount.signum() <= 0 || mSending) return BigInteger.ZERO;
        mSending = true;
        try {
            Object storage = getBigIntegerStorage();
            Method[] methods = mCachedBigIntegerMethods;
            if (storage == null || methods == null) return BigInteger.ZERO;
            if (!canReceiveBigInteger(storage, methods[1])) return BigInteger.ZERO;
            Object accepted = methods[0].invoke(storage, amount, simulate);
            return clampTransferResult(
                    accepted instanceof BigInteger value ? value : BigInteger.ZERO, amount);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // A broken optional capability must not abort the network tick.
            return BigInteger.ZERO;
        } finally {
            mSending = false;
        }
    }

    /**
     * Adapts a legacy BigInteger receiver while keeping the network side in
     * BigNumber form.  BigInteger exists only at this external capability
     * boundary; callers never have to put it into the internal network state.
     */
    public BigNumber sendBigIntegerAsBigNumber(BigNumber amount, boolean simulate) {
        if (amount == null || amount.signum() <= 0) return new BigNumber(0);
        BigInteger offer = toLegacyBigIntegerOffer(amount);
        if (offer.signum() <= 0) return new BigNumber(0);
        return BigNumber.valueOf(send(offer, simulate));
    }

    static BigInteger toLegacyBigIntegerOffer(BigNumber amount) {
        return amount.toBigIntegerTransferValue();
    }

    /**
     * Returns whether this target exposes a legacy BigInteger capability,
     * regardless of whether it is currently full.  Presence decides the
     * adapter tier; availability is checked by send(..., simulate).
     */
    public boolean hasBigIntegerReceiver() {
        return getBigIntegerStorage() != null;
    }

    @Nullable
    private IBigNumberEnergyStorage getBigNumberStorage() {
        if (!hasUsableTarget()) {
            clearCapabilityCache();
            return null;
        }
        if (mBigNumberCapabilityResolved) return mCachedBigNumberStorage;
        try {
            mCachedBigNumberStorage = FluxCapabilities.BIG_NUMBER_BLOCK.getCapability(
                    mTarget.getLevel(), mTarget.getBlockPos(), mTarget.getBlockState(), mTarget, mSide);
            mBigNumberCapabilityResolved = true;
            return mCachedBigNumberStorage;
        } catch (RuntimeException ignored) {
            mBigNumberCapabilityResolved = true;
            return null;
        }
    }

    @Nullable
    private Object getBigIntegerStorage() {
        if (!hasUsableTarget()) {
            clearCapabilityCache();
            return null;
        }
        if (mBigIntegerCapabilityResolved) return mCachedBigIntegerStorage;
        // The higher tier always wins.  Besides enforcing the adapter order,
        // this also avoids scanning every registered legacy capability for a
        // target that already exposes the BigNumber contract.
        if (getBigNumberStorage() != null) {
            mBigIntegerCapabilityResolved = true;
            return null;
        }
        for (BlockCapability<?, ?> capability : getBigIntegerCapabilities()) {
            if (BIG_INTEGER_METHODS.get(capability) == null) continue;
            Object storage = getBigIntegerStorage(capability);
            if (storage != null) {
                mCachedBigIntegerStorage = storage;
                mCachedBigIntegerMethods = BIG_INTEGER_METHODS.get(capability);
                mBigIntegerCapabilityResolved = true;
                return storage;
            }
        }
        mBigIntegerCapabilityResolved = true;
        return null;
    }

    private boolean hasUsableTarget() {
        return mTarget != null && !mTarget.isRemoved() && mTarget.getLevel() != null;
    }

    private void clearCapabilityCache() {
        mCachedBigNumberStorage = null;
        mCachedBigIntegerStorage = null;
        mCachedBigIntegerMethods = null;
        mBigNumberCapabilityResolved = false;
        mBigIntegerCapabilityResolved = false;
        mCanSendResolved = false;
        mCanSend = false;
        mPylonBatchQuote = null;
    }

    @Nullable
    private Object getBigIntegerStorage(BlockCapability<?, ?> capability) {
        if (mTarget == null || mTarget.isRemoved() || mTarget.getLevel() == null) return null;
        try {
            @SuppressWarnings("unchecked")
            BlockCapability<Object, Direction> typed =
                    (BlockCapability<Object, Direction>) (BlockCapability<?, ?>) capability;
            return typed.getCapability(
                    mTarget.getLevel(), mTarget.getBlockPos(), mTarget.getBlockState(), mTarget, mSide);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    /** Used by connector discovery before a SideTransfer instance exists. */
    public static boolean hasBigIntegerCapability(@Nullable BlockEntity target, @Nonnull Direction side) {
        if (target == null || target.isRemoved() || target.getLevel() == null) return false;
        for (BlockCapability<?, ?> capability : getBigIntegerCapabilities()) {
            if (BIG_INTEGER_METHODS.get(capability) == null) continue;
            try {
                @SuppressWarnings("unchecked")
                BlockCapability<Object, Direction> typed =
                        (BlockCapability<Object, Direction>) (BlockCapability<?, ?>) capability;
                if (typed.getCapability(
                        target.getLevel(), target.getBlockPos(), target.getBlockState(), target, side) != null) {
                    return true;
                }
            } catch (RuntimeException ignored) {
                // Try the next optional capability.
            }
        }
        return false;
    }

    private static boolean canReceiveBigInteger(Object storage, @Nullable Method canReceive)
            throws ReflectiveOperationException {
        if (canReceive == null) return true;
        Object value = canReceive.invoke(storage);
        return !(value instanceof Boolean bool) || bool;
    }

    private static List<BlockCapability<?, ?>> getBigIntegerCapabilities() {
        long now = System.nanoTime();
        List<BlockCapability<?, ?>> current = BIG_INTEGER_CAPABILITIES;
        if (current.isEmpty() && now >= BIG_INTEGER_RESCAN_AT) {
            discoverBigIntegerCapabilities(now);
            current = BIG_INTEGER_CAPABILITIES;
        }
        return current;
    }

    private static void discoverBigIntegerCapabilities(long now) {
        synchronized (BIG_INTEGER_DISCOVERY_LOCK) {
            if (!BIG_INTEGER_CAPABILITIES.isEmpty() && now < BIG_INTEGER_RESCAN_AT) return;
            if (BIG_INTEGER_CAPABILITIES.isEmpty() && now < BIG_INTEGER_RESCAN_AT) return;

            List<BlockCapability<?, ?>> capabilities = new ArrayList<>();
            Map<BlockCapability<?, ?>, Method[]> methods = new HashMap<>();
            try {
                for (BlockCapability<?, ?> capability : BlockCapability.getAll()) {
                    if (capability.contextClass() != Direction.class) continue;
                    Method receive = findBigIntegerReceiveMethod(capability.typeClass());
                    if (receive == null) continue;
                    Method canReceive = findCanReceiveMethod(capability.typeClass());
                    capabilities.add(capability);
                    methods.put(capability, new Method[]{receive, canReceive});
                }
            } catch (RuntimeException ignored) {
                // NeoForge may still be constructing the capability registry.
            }
            BIG_INTEGER_METHODS = methods.isEmpty()
                    ? Map.of() : Collections.unmodifiableMap(methods);
            BIG_INTEGER_CAPABILITIES = capabilities.isEmpty()
                    ? List.of() : List.copyOf(capabilities);
            BIG_INTEGER_RESCAN_AT = capabilities.isEmpty()
                    ? now + BIG_INTEGER_RESCAN_NANOS : Long.MAX_VALUE;
        }
    }

    @Nullable
    private static Method findBigIntegerReceiveMethod(Class<?> type) {
        for (Method method : type.getMethods()) {
            if (!isNamed(method.getName(), BIG_INTEGER_RECEIVE_NAMES)
                    || method.getParameterCount() != 2) continue;
            Class<?>[] parameters = method.getParameterTypes();
            if (parameters[0] != BigInteger.class
                    || parameters[1] != boolean.class
                    || method.getReturnType() != BigInteger.class) continue;
            return method;
        }
        return null;
    }

    @Nullable
    private static Method findCanReceiveMethod(Class<?> type) {
        for (Method method : type.getMethods()) {
            if (method.getName().equals("canReceive") && method.getParameterCount() == 0
                    && (method.getReturnType() == boolean.class || method.getReturnType() == Boolean.class)) {
                return method;
            }
        }
        return null;
    }

    private static boolean isNamed(String value, String[] names) {
        for (String name : names) {
            if (name.equals(value)) return true;
        }
        return false;
    }

    static long clampTransferResult(long result, long offered) {
        if (result <= 0 || offered <= 0) return 0;
        return Math.min(result, offered);
    }

    static BigNumber clampTransferResult(@Nullable BigNumber result, BigNumber offered) {
        if (result == null || result.signum() <= 0 || offered == null || offered.signum() <= 0) {
            return new BigNumber(0);
        }
        return result.compareTo(offered) > 0 ? offered.deepCopy() : result.deepCopy();
    }

    static BigInteger clampTransferResult(@Nullable BigInteger result, BigInteger offered) {
        if (result == null || result.signum() <= 0 || offered == null || offered.signum() <= 0) {
            return BigInteger.ZERO;
        }
        return result.compareTo(offered) > 0 ? offered : result;
    }

    public void receive(long amount) {
        mChange += amount;
    }

    public void onCycleStart() {
        mChange = 0;
        // Refresh once per network cycle so a capability that is replaced by
        // a block-state/machine update is observed on the next tick.  All
        // repeated probes in the current cycle reuse the resolved object.
        clearCapabilityCache();
    }

    @Nullable
    public BlockEntity getTarget() {
        return mTarget;
    }

    @Nonnull
    public ItemStack getDisplayStack() {
        return mDisplayStack == null ? ItemStack.EMPTY : mDisplayStack;
    }
}
