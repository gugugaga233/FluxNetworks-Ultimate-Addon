package sonar.fluxnetworks.common.integration.energy;

import mekanism.api.Action;
import mekanism.api.energy.IStrictEnergyHandler;
import mekanism.api.math.FloatingLong;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.CapabilityManager;
import net.minecraftforge.common.capabilities.CapabilityToken;
import sonar.fluxnetworks.api.energy.IBlockEnergyConnector;
import sonar.fluxnetworks.common.device.energy.RemainderEnergyAdapter;
import sonar.fluxnetworks.common.device.energy.TestEngineOutputScheduler;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Loaded only when a Mekanism block is being queried. */
public final class MekanismEnergyTarget implements IBlockEnergyConnector {

    /** Forge resolves the same capability token that Mekanism registers. */
    private static final Capability<IStrictEnergyHandler> STRICT_ENERGY =
            CapabilityManager.get(new CapabilityToken<>() {
            });

    /** Prefer Mekanism's long/strict API before Forge's int energy fallback. */
    public static final IBlockEnergyConnector CONNECTOR = new MekanismEnergyTarget();

    private MekanismEnergyTarget() {
    }

    @Nullable
    private static IStrictEnergyHandler getHandler(@Nonnull BlockEntity target, @Nonnull Direction side) {
        if (target.isRemoved()) return null;
        try {
            return target.getCapability(STRICT_ENERGY, side).orElse(null);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    @Override
    public boolean hasCapability(@Nonnull BlockEntity target, @Nonnull Direction side) {
        return getHandler(target, side) != null;
    }

    @Override
    public boolean canSendTo(@Nonnull BlockEntity target, @Nonnull Direction side) {
        return getHandler(target, side) != null;
    }

    @Override
    public boolean canReceiveFrom(@Nonnull BlockEntity target, @Nonnull Direction side) {
        return getHandler(target, side) != null;
    }

    @Override
    public long sendTo(long amount, @Nonnull BlockEntity target, @Nonnull Direction side, boolean simulate) {
        if (amount <= 0) return 0;
        IStrictEnergyHandler handler = getHandler(target, side);
        if (handler == null) return 0;
        try {
            FloatingLong remainder = handler.insertEnergy(FloatingLong.create(amount),
                    simulate ? Action.SIMULATE : Action.EXECUTE);
            return RemainderEnergyAdapter.accepted(amount, remainder.longValue());
        } catch (RuntimeException ignored) {
            return 0;
        }
    }

    @Override
    public long receiveFrom(long amount, @Nonnull BlockEntity target, @Nonnull Direction side, boolean simulate) {
        if (amount <= 0) return 0;
        IStrictEnergyHandler handler = getHandler(target, side);
        if (handler == null) return 0;
        try {
            FloatingLong extracted = handler.extractEnergy(FloatingLong.create(amount),
                    simulate ? Action.SIMULATE : Action.EXECUTE);
            return Math.max(0, Math.min(amount, extracted.longValue()));
        } catch (RuntimeException ignored) {
            return 0;
        }
    }

    @Nullable
    public static TestEngineOutputScheduler.Target find(Level level, BlockPos pos, Direction side) {
        if (level == null || level.getBlockEntity(pos) == null) return null;
        IStrictEnergyHandler handler = level.getBlockEntity(pos)
                .getCapability(STRICT_ENERGY, side).orElse(null);
        if (handler == null) return null;
        return (amount, simulate) -> {
            if (amount <= 0) return 0;
            FloatingLong remainder = handler.insertEnergy(FloatingLong.create(amount),
                    simulate ? Action.SIMULATE : Action.EXECUTE);
            return RemainderEnergyAdapter.accepted(amount, remainder.longValue());
        };
    }
}
