package sonar.fluxnetworks.common.crafting;

import sonar.fluxnetworks.api.energy.BigNumber;

final class StorageEnergyAggregation {

    private StorageEnergyAggregation() {
    }

    static BigNumber sum(Iterable<Long> values) {
        BigNumber total = new BigNumber(0);
        for (Long value : values) {
            if (value != null && value > 0) total.addEnergy(value);
        }
        return total;
    }
}
