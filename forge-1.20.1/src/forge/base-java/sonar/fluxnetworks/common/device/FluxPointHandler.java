package sonar.fluxnetworks.common.device;

public class FluxPointHandler extends FluxConnectorHandler {

    private long mDesired;

    public FluxPointHandler() {
    }

    @Override
    public void onCycleStart() {
        super.onCycleStart();
        mDesired = sendToConsumers(getDisableLimit() ? Long.MAX_VALUE : getLimit(), true);
    }

    @Override
    public void onCycleEnd() {
        long available = getBuffer();
        if (!getDisableLimit()) {
            available = Math.min(available, getLimit());
        }
        long sent = sendToConsumers(available, false);
        mBuffer -= sent;
        mChange = -sent;
        recordExternalOutput(sent);
    }

    @Override
    public void addToBuffer(long energy) {
        if (energy > 0L) {
            mBuffer = saturatingAdd(mBuffer, energy);
        }
    }

    @Override
    public long getRequest() {
        long bufferValue = getBuffer();
        long actualNeed = Math.max(mDesired - bufferValue, 0L);
        if (getDisableLimit()) {
            return actualNeed;
        }
        return Math.min(actualNeed, getLimit());
    }

    private long sendToConsumers(long energy, boolean simulate) {
        long leftover = energy;
        for (SideTransfer transfer : mTransfers) {
            if (transfer != null) {
                leftover -= transfer.send(leftover, simulate);
                if (leftover <= 0) {
                    return energy;
                }
            }
        }
        return energy - leftover;
    }

    private static long saturatingAdd(long current, long amount) {
        return amount > 0L && current > Long.MAX_VALUE - amount
                ? Long.MAX_VALUE : current + amount;
    }
}
