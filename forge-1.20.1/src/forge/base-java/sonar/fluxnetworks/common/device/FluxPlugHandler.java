package sonar.fluxnetworks.common.device;

import net.minecraft.core.Direction;

import javax.annotation.Nonnull;

public class FluxPlugHandler extends FluxConnectorHandler {

    // external received energy happen outside the transfer cycle
    private long mReceived;

    // internal removed energy happen inside the transfer cycle
    private long mRemoved;

    public FluxPlugHandler() {
    }

    @Override
    public void onCycleStart() {
        // Do not clear mReceived here.  Forge capabilities may be called
        // immediately before the network starts its cycle; clearing it would
        // make that input disappear from the plug's flow display.
        for (SideTransfer transfer : mTransfers) {
            if (transfer != null) {
                transfer.onCycleStart();
            }
        }
        mRemoved = 0;
        mChange = 0;
        applyPendingExternalInput();
    }

    @Override
    public void onCycleEnd() {
        mChange = mReceived;
        mReceived = 0;
        mRemoved = 0;
    }

    @Override
    public long removeFromBuffer(long energy) {
        long limit = getDisableLimit() ? Long.MAX_VALUE : getLimit();
        long remaining = Math.max(0, limit - mRemoved);
        long op = Math.min(Math.max(0, energy), Math.min(Math.max(0, mBuffer), remaining));
        mBuffer -= op;
        mRemoved = saturatingAdd(mRemoved, op);
        return op;
    }

    public long receive(long maxReceive, @Nonnull Direction side, boolean simulate, long bufferLimiter) {
        long bufferValue = getBuffer();
        long availableBuffer = bufferLimiter - bufferValue;
        if (availableBuffer <= 0) {
            return 0;
        }
        long limit = getDisableLimit() ? Long.MAX_VALUE : getLimit();
        long op = Math.min(Math.max(0, maxReceive), Math.min(limit, availableBuffer));
        if (op > 0) {
            if (!simulate) {
                mBuffer = saturatingAdd(mBuffer, op);
                mReceived = saturatingAdd(mReceived, op);
                recordExternalInput(op);
                SideTransfer transfer = mTransfers[side.get3DDataValue()];
                if (transfer != null) {
                    transfer.receive(op);
                }
            }
            return op;
        }
        return 0;
    }

    private static long saturatingAdd(long current, long amount) {
        return current > Long.MAX_VALUE - amount ? Long.MAX_VALUE : current + amount;
    }
}
