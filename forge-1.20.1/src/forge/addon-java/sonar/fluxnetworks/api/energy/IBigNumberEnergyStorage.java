package sonar.fluxnetworks.api.energy;

/**
 * Big-number energy contract for integrations that would otherwise be limited
 * by Forge int or Flux long energy APIs.
 *
 * <p>All returned values are mutable snapshots owned by the caller. Providers
 * must not retain or mutate an argument supplied by another mod.</p>
 */
public interface IBigNumberEnergyStorage {

    /** Returns the amount accepted, or that would be accepted when simulated. */
    BigNumber receiveEnergy(BigNumber maximum, boolean simulate);

    /** Returns the amount extracted, or that would be extracted when simulated. */
    BigNumber extractEnergy(BigNumber maximum, boolean simulate);

    /** Returns a snapshot of the currently stored energy. */
    BigNumber getEnergyStored();

    boolean canExtract();

    boolean canReceive();
}
