package sonar.fluxnetworks.common.device;

import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import sonar.fluxnetworks.FluxConfig;
import sonar.fluxnetworks.api.FluxConstants;
import sonar.fluxnetworks.api.FluxCapabilities;
import sonar.fluxnetworks.api.energy.IBigNumberEnergyStorage;
import sonar.fluxnetworks.api.energy.IBlockEnergyConnector;
import sonar.fluxnetworks.common.connection.TransferHandler;
import sonar.fluxnetworks.common.integration.energy.DraconicPylonConnector;
import sonar.fluxnetworks.common.integration.energy.ForgeEnergyConnector;
import sonar.fluxnetworks.common.util.EnergyUtils;
import sonar.fluxnetworks.common.util.FluxUtils;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

public abstract class FluxConnectorHandler extends TransferHandler {

    // lazy-loading elements
    protected final SideTransfer[] mTransfers = new SideTransfer[FluxUtils.DIRECTIONS.length];

    protected FluxConnectorHandler() {
        super(FluxConfig.defaultLimit);
    }

    protected boolean supportsBigNumberTransfers() {
        return false;
    }

    protected boolean allowsPylonInput() {
        return false;
    }

    @Override
    public void onCycleStart() {
        mChange = 0;
        for (var transfer : mTransfers) {
            if (transfer != null) {
                transfer.onCycleStart();
            }
        }
    }

    @Override
    public void writeCustomTag(@Nonnull CompoundTag tag, byte type) {
        super.writeCustomTag(tag, type);
        tag.putLong(FluxConstants.BUFFER, mBuffer);
    }

    // server only
    public int updateSideTransfer(@Nonnull Direction side, @Nullable BlockEntity target, boolean fullState) {

        int index = side.get3DDataValue();
        SideTransfer transfer = mTransfers[index];
        int connection;
        IBlockEnergyConnector connector = target == null
                ? null : EnergyUtils.getConnector(target, side.getOpposite());
        if (allowsPylonInput() && connector == ForgeEnergyConnector.INSTANCE
                && DraconicPylonConnector.matches(target)) {
            connector = DraconicPylonConnector.INSTANCE;
        }
        boolean arbitraryPrecisionConnection = target != null
                && supportsBigNumberTransfers()
                && (hasBigNumberCapability(target, side.getOpposite())
                || SideTransfer.hasBigIntegerCapability(target, side.getOpposite()));
        if (target == null || connector == null && !arbitraryPrecisionConnection) {
            if (transfer != null) {
                transfer.set(null, null);
            }
            connection = 0;
        } else {
            if (transfer == null) {
                transfer = new SideTransfer(side);
                mTransfers[index] = transfer;
            }
            transfer.set(target, connector);
            connection = 1 << index;
        }
        if (fullState) {
            for (int i = 0, e = mTransfers.length; i < e; i++) {
                if (i == index) {
                    continue;
                }
                transfer = mTransfers[i];
                if (transfer != null && transfer.getTarget() != null) {
                    connection |= 1 << i;
                }
            }
        }
        return connection;
    }

    private static boolean hasBigNumberCapability(@Nonnull BlockEntity target, @Nonnull Direction side) {
        if (target.isRemoved()) return false;
        try {
            return target.getCapability(FluxCapabilities.BIG_NUMBER_ENERGY, side).isPresent();
        } catch (RuntimeException ignored) {
            return false;
        }
    }
}
