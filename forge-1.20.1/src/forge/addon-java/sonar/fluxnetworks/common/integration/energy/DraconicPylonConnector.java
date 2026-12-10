package sonar.fluxnetworks.common.integration.energy;

import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.registries.ForgeRegistries;
import sonar.fluxnetworks.FluxConfig;
import sonar.fluxnetworks.FluxNetworks;
import sonar.fluxnetworks.api.energy.BigNumber;
import sonar.fluxnetworks.api.energy.IBlockEnergyConnector;
import sonar.fluxnetworks.common.data.DraconicPylonSettings;
import sonar.fluxnetworks.common.util.FluxUtils;

import javax.annotation.Nullable;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Locale;

/** Optional OP input for a Draconic Evolution Energy Pylon on Forge 1.20.1. */
public final class DraconicPylonConnector implements IBlockEnergyConnector {
    public static final DraconicPylonConnector INSTANCE = new DraconicPylonConnector();
    private static final int MAX_BATCH_CALLS = 64;
    private static final BigInteger LONG_MAX = BigInteger.valueOf(Long.MAX_VALUE);
    private static final BigNumber MAX_BATCH = BigNumber.valueOf(
            LONG_MAX.multiply(BigInteger.valueOf(MAX_BATCH_CALLS)));
    private static final ResourceLocation PYLON = new ResourceLocation(
            "draconicevolution", "energy_pylon");
    private static final ForgeEnergyConnector FE = ForgeEnergyConnector.INSTANCE;

    private DraconicPylonConnector() {
    }

    public static boolean matches(@Nullable BlockEntity target) {
        return target != null && PYLON.equals(
                ForgeRegistries.BLOCKS.getKey(target.getBlockState().getBlock()));
    }

    @Override
    public boolean hasCapability(BlockEntity target, Direction side) {
        return FE.hasCapability(target, side);
    }

    @Override
    public boolean canSendTo(BlockEntity target, Direction side) {
        Object storage = getOpStorage(target, side);
        if (storage instanceof IEnergyStorage energy) {
            return energy.canReceive();
        }
        return FE.canSendTo(target, side);
    }

    @Override
    public long sendTo(long amount, BlockEntity target, Direction side, boolean simulate) {
        Object storage = getOpStorage(target, side);
        if (storage == null) {
            return FE.sendTo(amount, target, side, simulate);
        }
        return receiveOp(storage, amount, simulate);
    }

    /** Probe the public long OP endpoint once for this network cycle. */
    @Nullable
    public BatchQuote quoteBatch(BlockEntity target, Direction side) {
        if (!allowsBatching(target)) return null;
        Object storage = getOpStorage(target, side);
        if (!(storage instanceof IEnergyStorage energy) || !energy.canReceive()) return null;

        long accepted = receiveOp(storage, Long.MAX_VALUE, true);
        if (accepted != Long.MAX_VALUE) {
            return new BatchQuote(BigNumber.valueOf(accepted));
        }
        return new BatchQuote(MAX_BATCH);
    }

    public record BatchQuote(@Nullable BigNumber limit) {
        public BigNumber offer(BigNumber available) {
            BigNumber candidate = limit == null ? available : available.quote(limit);
            if (candidate == null || candidate.isEmpty()) return BigNumber.ZERO;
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
        return FluxConfig.defaultTransferLimit >= Long.MAX_VALUE - 1;
    }

    /** Commit through repeated public OP calls. Forge 1.20.1 exposes only long OP. */
    public BigNumber sendBatch(BigNumber offered, BlockEntity target, Direction side) {
        Object storage = getOpStorage(target, side);
        if (!(storage instanceof IEnergyStorage energy) || !energy.canReceive()) {
            return BigNumber.ZERO;
        }

        BigDecimal exact = offered.quote(MAX_BATCH).toExactTransferDecimal();
        if (exact == null) return BigNumber.ZERO;
        BigInteger remaining = exact.toBigInteger();
        BigInteger accepted = BigInteger.ZERO;
        for (int i = 0; i < MAX_BATCH_CALLS && remaining.signum() > 0; i++) {
            long chunk = remaining.min(LONG_MAX).longValueExact();
            long sent = receiveOp(storage, chunk, false);
            if (sent <= 0) break;
            BigInteger committed = BigInteger.valueOf(sent);
            accepted = accepted.add(committed);
            remaining = remaining.subtract(committed);
            if (sent < chunk) break;
        }
        return BigNumber.valueOf(accepted);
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
        if (target == null || target.isRemoved() || !(target.getLevel() instanceof ServerLevel level)
                || !DraconicPylonSettings.get(level.getServer()).isEnabled()) {
            return null;
        }
        OpAccess access = OpApi.ACCESS;
        return access == null ? null : FluxUtils.get(target, access.capability(), side);
    }

    private static long receiveOp(Object storage, long amount, boolean simulate) {
        if (amount <= 0) return 0;
        try {
            long received = (long) OpApi.ACCESS.receive().invoke(storage, amount, simulate);
            return Math.max(0, Math.min(amount, received));
        } catch (ReflectiveOperationException | RuntimeException failure) {
            if (!OpApi.reportedFailure) {
                OpApi.reportedFailure = true;
                FluxNetworks.LOGGER.warn("Draconic Energy Pylon OP transfer failed", failure);
            }
            return 0;
        }
    }

    private record OpAccess(Capability<?> capability, Method receive) {}

    private static final class OpApi {
        private static final OpAccess ACCESS = discover();
        private static boolean reportedFailure;

        @Nullable
        private static OpAccess discover() {
            if (!ModList.get().isLoaded("brandonscore")) return null;
            try {
                Class<?> capability = Class.forName("com.brandon3055.brandonscore.capability.CapabilityOP");
                Class<?> storage = Class.forName("com.brandon3055.brandonscore.api.power.IOPStorage");
                Method receive = storage.getMethod("receiveOP", long.class, boolean.class);
                if (capability.getField("OP").get(null) instanceof Capability<?> op
                        && receive.getReturnType() == long.class) {
                    return new OpAccess(op, receive);
                }
            } catch (ReflectiveOperationException | LinkageError failure) {
                FluxNetworks.LOGGER.warn("Draconic Energy Pylon OP capability unavailable; using FE", failure);
            }
            return null;
        }
    }
}
