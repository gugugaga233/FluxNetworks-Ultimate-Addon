package sonar.fluxnetworks.common.integration.energy;

import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.capabilities.BlockCapability;
import net.neoforged.neoforge.energy.IEnergyStorage;
import sonar.fluxnetworks.FluxConfig;
import sonar.fluxnetworks.FluxNetworks;
import sonar.fluxnetworks.api.energy.BigNumber;
import sonar.fluxnetworks.api.energy.IBlockEnergyConnector;
import sonar.fluxnetworks.common.data.DraconicPylonSettings;

import javax.annotation.Nullable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Locale;

/** Optional OP input for an adjacent Draconic Evolution Energy Pylon. */
public final class DraconicPylonConnector implements IBlockEnergyConnector {
    public static final DraconicPylonConnector INSTANCE = new DraconicPylonConnector();
    /** Fallback for versions with only the public long endpoint. */
    public static final int MAX_BATCH_CALLS = 64;
    private static final BigInteger LONG_MAX = BigInteger.valueOf(Long.MAX_VALUE);
    private static final BigNumber LONG_MAX_AMOUNT = BigNumber.valueOf(Long.MAX_VALUE);
    private static final BigNumber MAX_BATCH = BigNumber.valueOf(LONG_MAX.multiply(BigInteger.valueOf(MAX_BATCH_CALLS)));
    private static final BigNumber ROUNDED_RATE_MIN = BigNumber.valueOf(9_215_000_000_000_000_000L);
    private static final BigNumber ROUNDED_RATE_MAX =
            BigNumber.valueOf(new BigInteger("9225000000000000000"));
    private static final BigNumber TEN_EXA = BigNumber.scientific("1", 19);

    private static final ResourceLocation PYLON = ResourceLocation.fromNamespaceAndPath(
            "draconicevolution", "energy_pylon");
    private static final ResourceLocation OP = ResourceLocation.fromNamespaceAndPath("brandonscore", "op");
    private static final ForgeEnergyConnector FE = ForgeEnergyConnector.INSTANCE;

    private DraconicPylonConnector() {}

    @Nullable
    public static String getTenExaRateLabel(BigNumber amount) {
        if (amount.compareTo(TEN_EXA) == 0) return "-10 E";
        if (amount.compareTo(ROUNDED_RATE_MIN) >= 0 && amount.compareTo(ROUNDED_RATE_MAX) < 0) return "≈-10 E";
        return null;
    }

    public static boolean matches(@Nullable BlockEntity target) {
        return target != null && PYLON.equals(BuiltInRegistries.BLOCK.getKey(target.getBlockState().getBlock()));
    }

    @Override
    public boolean hasCapability(BlockEntity target, Direction side) {
        return FE.hasCapability(target, side);
    }

    @Override
    public boolean canSendTo(BlockEntity target, Direction side) {
        Object storage = getOpStorage(target, side);
        return storage instanceof IEnergyStorage op ? op.canReceive() : FE.canSendTo(target, side);
    }

    @Override
    public long sendTo(long amount, BlockEntity target, Direction side, boolean simulate) {
        Object storage = getOpStorage(target, side);
        if (storage == null) {
            return FE.sendTo(amount, target, side, simulate);
        }
        return receiveOp(storage, amount, simulate);
    }

    /**
     * Probe once. Repeating a simulated receive would count the same free space
     * again. A full long-sized response permits a direct or batched attempt.
     * Partial responses keep their original finite quote.
     */
    @Nullable
    public BatchQuote quoteBatch(BlockEntity target, Direction side) {
        if (!allowsBatching(target)) return null;
        Object storage = getOpStorage(target, side);
        if (!(storage instanceof IEnergyStorage op)) return null;
        long accepted = op.canReceive() ? receiveOp(storage, Long.MAX_VALUE, true) : 0;
        if (accepted != Long.MAX_VALUE) return new BatchQuote(BigNumber.valueOf(accepted));
        return new BatchQuote(getDirectCore(target, storage) != null ? null : MAX_BATCH);
    }

    public record BatchQuote(@Nullable BigNumber limit) {
        public BigNumber offer(BigNumber available) {
            BigNumber candidate = limit == null ? available : available.quote(limit);
            if (candidate.isEmpty()) return BigNumber.ZERO;
            BigDecimal exact = candidate.toExactTransferDecimal();
            if (exact == null) return BigNumber.ZERO;
            return exact.scale() > 0 ? BigNumber.valueOf(exact.toBigInteger()) : candidate;
        }

        public long asLong() {
            return limit == null ? Long.MAX_VALUE : limit.getEnergyStoredLong();
        }
    }

    private static boolean allowsBatching(BlockEntity target) {
        if (!FluxConfig.modTransferLimits.isEmpty()) {
            String name = target.getClass().getName().toLowerCase(Locale.ROOT);
            for (var entry : FluxConfig.modTransferLimits.entrySet()) {
                if (name.contains(entry.getKey().toLowerCase(Locale.ROOT))) {
                    return entry.getValue() == FluxConfig.BIGINT_TRANSFER_LIMIT;
                }
            }
        }
        // The shipped default is the legacy transport ceiling, not a custom throttle.
        return FluxConfig.defaultTransferLimit >= Long.MAX_VALUE - 1;
    }

    /** Commit through the direct bridge when available, otherwise use the bounded OP fallback. */
    public BigNumber sendBatch(BigNumber offered, BlockEntity target, Direction side) {
        Object storage = getOpStorage(target, side);
        if (!(storage instanceof IEnergyStorage op) || !op.canReceive()) return BigNumber.ZERO;
        if (offered.compareTo(LONG_MAX_AMOUNT) > 0) {
            Object coreStorage = getDirectCore(target, storage);
            if (coreStorage != null) {
                BigDecimal exact = offered.toExactTransferDecimal();
                if (exact == null) return BigNumber.ZERO;
                BigInteger amount = exact.toBigInteger();
                return sendDirect(storage, coreStorage, target.getLevel().registryAccess(), amount, offered);
            }
        }
        BigInteger remaining = offered.quote(MAX_BATCH).toBigIntegerTransferValue();
        BigInteger accepted = BigInteger.ZERO;
        for (int i = 0; i < MAX_BATCH_CALLS && remaining.signum() > 0; i++) {
            long chunk = remaining.min(LONG_MAX).longValueExact();
            long sent = receiveOp(storage, chunk, false);
            if (sent <= 0) break;
            BigInteger committed = BigInteger.valueOf(sent);
            accepted = accepted.add(committed);
            if (sent < chunk) break;
            remaining = remaining.subtract(committed);
        }
        return BigNumber.valueOf(accepted);
    }

    @Nullable
    private static Object getDirectCore(BlockEntity target, Object pylonStorage) {
        CoreAccess access = DirectApi.ACCESS;
        if (access == null || target.getClass() != access.pylonAdapter().getDeclaringClass()) return null;
        try {
            if (access.pylonAdapter().get(target) != pylonStorage) return null;
            if (!(access.getCore().invoke(target) instanceof BlockEntity core)
                    || core.isRemoved() || core.getLevel() != target.getLevel()) return null;
            Object storage = access.energy().get(core);
            return storage != null && storage.getClass() == access.energy().getType()
                    && (boolean) access.isUnlimited().invoke(storage) ? storage : null;
        } catch (ReflectiveOperationException failure) {
            DirectApi.reportFailure(failure);
            return null;
        }
    }

    private static BigNumber sendDirect(Object pylonStorage, Object coreStorage,
                                        HolderLookup.Provider registries, BigInteger amount, BigNumber offered) {
        if (amount.compareTo(LONG_MAX) <= 0) {
            return BigNumber.valueOf(receiveOp(pylonStorage, amount.longValueExact(), false));
        }
        // The native call rechecks the pylon link, input mode and active core,
        // updates its particles and long I/O counter, and marks the core dirty.
        long committed = receiveOp(pylonStorage, Long.MAX_VALUE, false);
        if (committed != Long.MAX_VALUE) return BigNumber.valueOf(committed);
        try {
            CoreAccess access = DirectApi.ACCESS;
            BigInteger stored = (BigInteger) access.getStoredBig().invoke(coreStorage);
            if (stored.compareTo(LONG_MAX) < 0) return LONG_MAX_AMOUNT.deepCopy();

            // Keep the native positive low word in [1, Long.MAX_VALUE], including
            // when the total is an exact multiple of the Draconic storage radix.
            BigInteger[] carry = stored.add(amount.subtract(LONG_MAX)).subtract(BigInteger.ONE)
                    .divideAndRemainder(LONG_MAX);
            CompoundTag state = new CompoundTag();
            state.putLong("storage", carry[1].longValueExact() + 1);
            state.putByteArray("overflow", carry[0].toByteArray());
            access.loadStorage().invoke(coreStorage, registries, state);
        } catch (ReflectiveOperationException failure) {
            DirectApi.reportFailure(failure);
            return LONG_MAX_AMOUNT.deepCopy();
        }
        return offered.deepCopy();
    }

    private static long receiveOp(Object storage, long amount, boolean simulate) {
        try {
            return Math.clamp((long) OpApi.ACCESS.receive().invoke(storage, amount, simulate), 0L, amount);
        } catch (ReflectiveOperationException e) {
            // An invocation may already have mutated the core. Never retry through FE.
            if (!OpApi.reportedFailure) {
                OpApi.reportedFailure = true;
                FluxNetworks.LOGGER.warn("Draconic Energy Pylon OP transfer failed", e);
            }
            return 0;
        }
    }

    @Override
    public boolean canReceiveFrom(BlockEntity target, Direction side) {
        return FE.canReceiveFrom(target, side);
    }

    @Override
    public long receiveFrom(long amount, BlockEntity target, Direction side, boolean simulate) {
        return FE.receiveFrom(amount, target, side, simulate);
    }

    @Nullable
    private static Object getOpStorage(BlockEntity target, Direction side) {
        if (target.isRemoved() || !(target.getLevel() instanceof ServerLevel level)
                || !DraconicPylonSettings.get(level.getServer()).isEnabled()) {
            return null;
        }
        OpAccess access = OpApi.ACCESS;
        return access == null ? null : level.getCapability(access.capability(), target.getBlockPos(),
                target.getBlockState(), target, side);
    }

    private record OpAccess(BlockCapability<?, Direction> capability, Method receive) {}

    private record CoreAccess(Method getCore, Field pylonAdapter, Field energy,
                              Method isUnlimited, Method getStoredBig, Method loadStorage) {}

    private static final class DirectApi {
        private static final CoreAccess ACCESS = discover();
        private static boolean reportedFailure;

        @Nullable
        private static CoreAccess discover() {
            // Enable the internal bridge only on releases with verified storage and I/O semantics.
            String version = ModList.get().getModContainerById("draconicevolution")
                    .map(mod -> mod.getModInfo().getVersion().toString()).orElse("");
            if (!version.equals("3.1.4.632") && !version.equals("3.1.4.633")) return null;
            try {
                String root = "com.brandon3055.draconicevolution.";
                ClassLoader loader = DraconicPylonConnector.class.getClassLoader();
                Class<?> pylon = Class.forName(root + "blocks.tileentity.TileEnergyPylon", false, loader);
                Method getCore = pylon.getMethod("getCore");
                Field energy = getCore.getReturnType().getField("energy");
                Class<?> storage = energy.getType();
                return new CoreAccess(getCore, pylon.getField("opAdapter"), energy, storage.getMethod("isUnlimited"),
                        storage.getMethod("getStoredBig"),
                        storage.getMethod("deserializeNBT", HolderLookup.Provider.class, CompoundTag.class));
            } catch (ReflectiveOperationException | LinkageError failure) {
                FluxNetworks.LOGGER.warn("Draconic Energy Core direct input unavailable. Using batched OP input.", failure);
                return null;
            }
        }

        private static void reportFailure(ReflectiveOperationException failure) {
            if (!reportedFailure) {
                reportedFailure = true;
                FluxNetworks.LOGGER.warn("Draconic Energy Core direct input failed", failure);
            }
        }
    }

    private static final class OpApi {
        // Initialized on the first enabled, server-side lookup, after capability registration.
        private static final OpAccess ACCESS = discover();
        private static boolean reportedFailure;

        @Nullable
        @SuppressWarnings("unchecked")
        private static OpAccess discover() {
            for (BlockCapability<?, ?> capability : BlockCapability.getAll()) {
                if (OP.equals(capability.name()) && capability.contextClass() == Direction.class
                        && IEnergyStorage.class.isAssignableFrom(capability.typeClass())) {
                    try {
                        Method receive = capability.typeClass().getMethod("receiveOP", long.class, boolean.class);
                        if (receive.getReturnType() == long.class) {
                            return new OpAccess((BlockCapability<?, Direction>) capability, receive);
                        }
                    } catch (NoSuchMethodException ignored) {
                        // Keep the existing FE route on versions without the public OP method.
                    }
                }
            }
            return null;
        }
    }
}
