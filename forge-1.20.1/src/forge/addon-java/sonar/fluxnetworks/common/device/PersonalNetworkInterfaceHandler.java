package sonar.fluxnetworks.common.device;

import sonar.fluxnetworks.common.connection.FluxNetworkData;
import sonar.fluxnetworks.common.connection.PersonalFluxNetwork;

import java.math.BigInteger;
import java.util.UUID;

public final class PersonalNetworkInterfaceHandler extends FluxConnectorHandler {

    private final int mEnergyState;
    private UUID mOwner;

    public PersonalNetworkInterfaceHandler(int energyState) {
        mEnergyState = energyState;
    }

    public void setOwner(UUID owner) { mOwner = owner; }
    public int getEnergyState() { return mEnergyState; }

    private PersonalFluxNetwork network() {
        return mOwner == null ? null : FluxNetworkData.getOrCreatePersonalNetwork(mOwner);
    }

    public long receive(long amount, boolean simulate) {
        PersonalFluxNetwork network = network();
        if (network == null || amount <= 0) return 0;
        long accepted = Math.min(amount, getLimit());
        if (!simulate) network.addEnergyInput(BigInteger.valueOf(accepted));
        return accepted;
    }

    public long extract(long amount, boolean simulate) {
        PersonalFluxNetwork network = network();
        if (network == null || amount <= 0) return 0;
        BigInteger requested = BigInteger.valueOf(Math.min(amount, getLimit()));
        BigInteger extracted = simulate ? network.getStoredEnergy().min(requested) : network.addEnergyOutput(requested);
        return extracted.min(BigInteger.valueOf(Long.MAX_VALUE)).longValue();
    }

    @Override protected void onCycleEnd() { }
    @Override public void addToBuffer(long energy) { receive(energy, false); }
    @Override public long removeFromBuffer(long energy) { return extract(energy, false); }
    @Override public long getBuffer() {
        PersonalFluxNetwork n = network();
        return n == null ? 0 : n.getStoredEnergy().min(BigInteger.valueOf(Long.MAX_VALUE)).longValue();
    }
}
