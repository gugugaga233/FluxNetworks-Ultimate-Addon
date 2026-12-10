package sonar.fluxnetworks.common.device.energy;

public final class RemainderEnergyAdapter {

    private RemainderEnergyAdapter() {
    }

    /** Converts APIs that return an unaccepted remainder into an accepted amount. */
    public static long accepted(long requested, long remainder) {
        if (requested <= 0 || remainder >= requested) return 0;
        if (remainder <= 0) return requested;
        return requested - remainder;
    }
}
