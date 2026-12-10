package sonar.fluxnetworks.common.device;

import sonar.fluxnetworks.api.energy.BigNumber;

/** Internal transfer path for Ultimate devices. This is not a public capability API. */
public interface InternalBigNumberTransfer {

    BigNumber getBufferContainer();

    void addToBufferContainer(BigNumber energy);

    BigNumber removeFromBufferContainer(BigNumber maximum);

    /** Returns how much of the offered internal energy this device currently wants. */
    default BigNumber getBufferContainerRequest(BigNumber available) {
        return new BigNumber(0);
    }

    /** Saturating projection used only to keep ordinary plug input buffers active. */
    default long getBufferContainerRequestLong() {
        return 0;
    }

    /** Returns and clears exact external output accumulated during the current tick. */
    default BigNumber drainExternalOutputContainer() {
        return new BigNumber(0);
    }
}
