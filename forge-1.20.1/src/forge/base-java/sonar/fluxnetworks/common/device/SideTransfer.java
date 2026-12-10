package sonar.fluxnetworks.common.device;

import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.CapabilityManager;
import sonar.fluxnetworks.api.FluxCapabilities;
import sonar.fluxnetworks.api.energy.IBigNumberEnergyStorage;
import sonar.fluxnetworks.api.energy.IBlockEnergyConnector;
import sonar.fluxnetworks.common.integration.energy.DraconicPylonConnector;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import sonar.fluxnetworks.api.energy.BigNumber;

public class SideTransfer {

    /*
     * NeoForge exposes all registered BlockCapability types. Forge 1.20.1 has
     * no public equivalent, so the independent port keeps the same behavior by
     * reading Forge's registered capability handles and inspecting only the
     * returned provider for the documented BigInteger receive signatures.
     * This remains optional: if Forge changes the internal registry, normal
     * long and BigNumber paths continue to work.
     */
    private static final Object BIG_INTEGER_DISCOVERY_LOCK = new Object();
    private static final long BIG_INTEGER_RESCAN_NANOS = 5_000_000_000L;
    private static final String[] BIG_INTEGER_RECEIVE_NAMES = {
            "receiveEnergyBI", "receiveEnergyBigInteger", "receiveEnergy"
    };
    private static final Field CAPABILITY_PROVIDERS = findCapabilityProvidersField();
    private static volatile List<Capability<?>> REGISTERED_CAPABILITIES = List.of();
    private static volatile long CAPABILITY_RESCAN_AT;

    private final Direction mSide;

    @Nullable
    private BlockEntity mTarget;
    @Nullable
    private IBlockEnergyConnector mAdapter;
    @Nullable
    private ItemStack mDisplayStack;
    private boolean mSending;
    @Nullable
    private IBigNumberEnergyStorage mCachedBigNumberStorage;
    @Nullable
    private BigIntegerBinding mCachedBigIntegerBinding;
    private boolean mBigNumberCapabilityResolved;
    private boolean mBigIntegerCapabilityResolved;
    private boolean mCanSendResolved;
    private boolean mCanSend;
    @Nullable
    private DraconicPylonConnector.BatchQuote mPylonBatchQuote;

    public long mChange;

    public SideTransfer(@Nonnull Direction direction) {
        mSide = direction.getOpposite(); // the tile is on our north side, we charge it from its south side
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
            if (!mCanSendResolved) {
                mCanSend = mAdapter.canSendTo(mTarget, mSide);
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
        return getBigNumberStorage() != null;
    }

    @Nullable
    public DraconicPylonConnector.BatchQuote probePylonBatch() {
        if (mAdapter == DraconicPylonConnector.INSTANCE && hasUsableTarget()) {
            mPylonBatchQuote = DraconicPylonConnector.INSTANCE.quoteBatch(mTarget, mSide);
        }
        return mPylonBatchQuote;
    }

    @Nullable
    public DraconicPylonConnector.BatchQuote getPylonBatchQuote() {
        return mPylonBatchQuote;
    }

    public BigNumber sendPylonBatch(BigNumber amount) {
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
        if (amount == null || amount.signum() <= 0 || mSending) {
            return new BigNumber(0);
        }
        IBigNumberEnergyStorage storage = getBigNumberStorage();
        if (storage == null) return new BigNumber(0);
        mSending = true;
        try {
            if (!storage.canReceive()) return new BigNumber(0);
            return clampTransferResult(storage.receiveEnergy(amount.deepCopy(), simulate), amount);
        } catch (RuntimeException ignored) {
            return new BigNumber(0);
        } finally {
            mSending = false;
        }
    }

    /** Send to a legacy Forge capability whose provider exposes BigInteger IO. */
    public BigInteger send(BigInteger amount, boolean simulate) {
        if (amount == null || amount.signum() <= 0 || mSending) return BigInteger.ZERO;
        BigIntegerBinding binding = getBigIntegerBinding();
        if (binding == null) return BigInteger.ZERO;

        mSending = true;
        try {
            if (binding.canReceive != null
                    && binding.canReceive.invoke(binding.storage) instanceof Boolean value
                    && !value) {
                return BigInteger.ZERO;
            }
            Object result = binding.receive.invoke(binding.storage, amount, simulate);
            return clampTransferResult(result instanceof BigInteger value ? value : BigInteger.ZERO, amount);
        } catch (RuntimeException | ReflectiveOperationException ignored) {
            return BigInteger.ZERO;
        } finally {
            mSending = false;
        }
    }

    /** Bridges the external BigInteger boundary back to the internal BigNumber type. */
    public BigNumber sendBigIntegerAsBigNumber(BigNumber amount, boolean simulate) {
        if (amount == null || amount.signum() <= 0) return new BigNumber(0);
        BigDecimal exact = amount.toExactTransferDecimal();
        BigInteger offer = exact == null ? amount.getEnergy() : exact.toBigInteger();
        return offer.signum() <= 0 ? new BigNumber(0) : BigNumber.valueOf(send(offer, simulate));
    }

    public boolean hasBigIntegerReceiver() {
        return getBigIntegerBinding() != null;
    }

    @Nullable
    private IBigNumberEnergyStorage getBigNumberStorage() {
        if (!hasUsableTarget()) {
            clearCapabilityCache();
            return null;
        }
        if (mBigNumberCapabilityResolved) return mCachedBigNumberStorage;
        try {
            mCachedBigNumberStorage = mTarget.getCapability(FluxCapabilities.BIG_NUMBER_ENERGY, mSide).orElse(null);
        } catch (RuntimeException ignored) {
            mCachedBigNumberStorage = null;
        }
        mBigNumberCapabilityResolved = true;
        return mCachedBigNumberStorage;
    }

    @Nullable
    private BigIntegerBinding getBigIntegerBinding() {
        if (!hasUsableTarget()) {
            clearCapabilityCache();
            return null;
        }
        if (mBigIntegerCapabilityResolved) return mCachedBigIntegerBinding;
        if (getBigNumberStorage() != null) {
            mBigIntegerCapabilityResolved = true;
            mCachedBigIntegerBinding = null;
            return null;
        }
        for (Capability<?> capability : getRegisteredCapabilities()) {
            Object storage = getCapability(mTarget, capability, mSide);
            if (storage == null) continue;
            Method receive = findBigIntegerReceiveMethod(storage.getClass());
            if (receive == null) continue;
            Method canReceive = findCanReceiveMethod(storage.getClass());
            mCachedBigIntegerBinding = new BigIntegerBinding(storage, receive, canReceive);
            mBigIntegerCapabilityResolved = true;
            return mCachedBigIntegerBinding;
        }
        mBigIntegerCapabilityResolved = true;
        mCachedBigIntegerBinding = null;
        return null;
    }

    private boolean hasUsableTarget() {
        return mTarget != null && !mTarget.isRemoved() && mTarget.getLevel() != null;
    }

    private void clearCapabilityCache() {
        mCachedBigNumberStorage = null;
        mCachedBigIntegerBinding = null;
        mBigNumberCapabilityResolved = false;
        mBigIntegerCapabilityResolved = false;
        mCanSendResolved = false;
        mCanSend = false;
        mPylonBatchQuote = null;
    }

    /** Used by FluxConnectorHandler when a precision-only target has no long connector. */
    public static boolean hasBigIntegerCapability(@Nullable BlockEntity target, @Nonnull Direction side) {
        if (target == null || target.isRemoved()) return false;
        for (Capability<?> capability : getRegisteredCapabilities()) {
            Object storage = getCapability(target, capability, side);
            if (storage != null && findBigIntegerReceiveMethod(storage.getClass()) != null) return true;
        }
        return false;
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    @Nullable
    private static Object getCapability(BlockEntity target, Capability<?> capability, Direction side) {
        try {
            return target.getCapability((Capability) capability, side).orElse(null);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static List<Capability<?>> getRegisteredCapabilities() {
        long now = System.nanoTime();
        List<Capability<?>> current = REGISTERED_CAPABILITIES;
        if (now >= CAPABILITY_RESCAN_AT) {
            discoverCapabilities(now);
            current = REGISTERED_CAPABILITIES;
        }
        return current;
    }

    private static void discoverCapabilities(long now) {
        synchronized (BIG_INTEGER_DISCOVERY_LOCK) {
            if (now < CAPABILITY_RESCAN_AT) return;
            List<Capability<?>> capabilities = new ArrayList<>();
            if (CAPABILITY_PROVIDERS != null) {
                try {
                    Object value = CAPABILITY_PROVIDERS.get(CapabilityManager.INSTANCE);
                    if (value instanceof Map<?, ?> providers) {
                        for (Object provider : providers.values()) {
                            if (provider instanceof Capability<?> capability) capabilities.add(capability);
                        }
                    }
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                    // Optional compatibility path; the regular connectors remain usable.
                }
            }
            REGISTERED_CAPABILITIES = capabilities.isEmpty()
                    ? List.of() : Collections.unmodifiableList(capabilities);
            CAPABILITY_RESCAN_AT = now + BIG_INTEGER_RESCAN_NANOS;
        }
    }

    @Nullable
    private static Field findCapabilityProvidersField() {
        try {
            for (Field field : CapabilityManager.class.getDeclaredFields()) {
                if (Map.class.isAssignableFrom(field.getType())) {
                    field.setAccessible(true);
                    return field;
                }
            }
        } catch (RuntimeException | LinkageError ignored) {
            // Forge internals are optional for this compatibility feature.
        }
        return null;
    }

    @Nullable
    private static Method findBigIntegerReceiveMethod(Class<?> type) {
        for (Method method : type.getMethods()) {
            if (!isNamed(method.getName(), BIG_INTEGER_RECEIVE_NAMES)
                    || method.getParameterCount() != 2) continue;
            Class<?>[] parameters = method.getParameterTypes();
            if (parameters[0] == BigInteger.class && parameters[1] == boolean.class
                    && method.getReturnType() == BigInteger.class) {
                return method;
            }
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
        for (String name : names) if (name.equals(value)) return true;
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

    private static final class BigIntegerBinding {
        private final Object storage;
        private final Method receive;
        @Nullable
        private final Method canReceive;

        private BigIntegerBinding(Object storage, Method receive, @Nullable Method canReceive) {
            this.storage = storage;
            this.receive = receive;
            this.canReceive = canReceive;
        }
    }
}
