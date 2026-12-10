package sonar.fluxnetworks.common.connection;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongList;
import net.minecraft.nbt.CompoundTag;
import sonar.fluxnetworks.api.energy.BigNumber;
import sonar.fluxnetworks.common.device.InternalBigNumberTransfer;
import sonar.fluxnetworks.common.device.TileFluxDevice;

import java.util.List;

/**
 * Network statistics keep exact BigNumber values on the server, but only send
 * bounded display summaries to clients. A complete Ultimate storage value can
 * be tens of MiB and must never be embedded in a normal network-statistics NBT.
 */
public class NetworkStatistics {

    public static final int CHANGE_COUNT = 6;
    private static final int MAX_DISPLAY_LENGTH = 4096;

    private final FluxNetwork network;
    private int timer;

    public int fluxPlugCount;
    public int fluxPointCount;
    public int fluxControllerCount;
    public int fluxStorageCount;

    public long energyInput;
    public long energyOutput;
    public BigNumber energyInputContainer = BigNumber.ZERO;
    public BigNumber energyOutputContainer = BigNumber.ZERO;
    public String energyInputDisplay = "0 FE";
    public String energyOutputDisplay = "0 FE";
    public int inputOutputComparison;
    public boolean inputFitsLong = true;
    public boolean outputFitsLong = true;

    public final LongList energyChange = new LongArrayList(CHANGE_COUNT);

    public long totalBuffer;
    public long totalEnergy;
    public BigNumber totalBufferContainer = BigNumber.ZERO;
    public BigNumber totalEnergyContainer = BigNumber.ZERO;
    public String totalBufferDisplay = "0 FE";
    public String totalEnergyDisplay = "0 FE";

    private long energyChange5;
    private BigNumber energyInputContainer20;
    private BigNumber energyOutputContainer20;
    private long energyInputLong20;
    private long energyOutputLong20;

    public int averageTickMicro;
    private long runningTotalNano;
    private long startNanoTime;

    public NetworkStatistics(FluxNetwork network) {
        this.network = network;
        energyChange.size(CHANGE_COUNT);
    }

    public void startProfiling() {
        startNanoTime = System.nanoTime();
    }

    public void stopProfiling() {
        if (timer == 0) weakestTick();
        if (timer % 5 == 0) weakTick();
        if (timer % 20 == 0) weakerTick();
        runningTotalNano += System.nanoTime() - startNanoTime;
        timer = ++timer % 100;
    }

    private void weakTick() {
        for (TileFluxDevice device : network.getLogicalDevices(FluxNetwork.ANY)) {
            TransferHandler handler = device.getTransferHandler();
            recordExternalInput(handler.getExternalInput());
            recordExternalOutput(handler.getExternalOutput());
            handler.resetExternalCounters();
        }
    }

    private void weakerTick() {
        BigNumber nextTotalBuffer = null;
        BigNumber nextTotalEnergy = null;
        List<TileFluxDevice> devices = network.getLogicalDevices(FluxNetwork.ANY);
        for (TileFluxDevice device : devices) {
            if (!device.getDeviceType().isStorage()) {
                nextTotalBuffer = accumulateBuffer(nextTotalBuffer, device.getTransferHandler());
            }
        }
        List<TileFluxDevice> storages = network.getLogicalDevices(FluxNetwork.STORAGE);
        for (TileFluxDevice storage : storages) {
            nextTotalEnergy = accumulateBuffer(nextTotalEnergy, storage.getTransferHandler());
        }

        totalBufferContainer = nextTotalBuffer == null ? BigNumber.ZERO : nextTotalBuffer;
        totalEnergyContainer = nextTotalEnergy == null ? BigNumber.ZERO : nextTotalEnergy;
        totalBuffer = totalBufferContainer.getEnergyStoredLong();
        totalEnergy = totalEnergyContainer.getEnergyStoredLong();

        fluxControllerCount = network.getLogicalDevices(FluxNetwork.CONTROLLER).size();
        fluxStorageCount = storages.size();
        fluxPlugCount = network.getLogicalDevices(FluxNetwork.PLUG).size() - fluxStorageCount;
        fluxPointCount = network.getLogicalDevices(FluxNetwork.POINT).size()
                - fluxStorageCount - fluxControllerCount;

        energyInputContainer = averagePerTick(energyInputContainer20, energyInputLong20);
        energyOutputContainer = averagePerTick(energyOutputContainer20, energyOutputLong20);
        energyInput = energyInputContainer.getEnergyStoredLong();
        energyOutput = energyOutputContainer.getEnergyStoredLong();
        energyInputContainer20 = null;
        energyOutputContainer20 = null;
        energyInputLong20 = 0;
        energyOutputLong20 = 0;
        energyChange5 = saturatingAdd(energyChange5, Math.max(energyInput, energyOutput));
        refreshDisplaySummaries();

        averageTickMicro = (int) Math.min(runningTotalNano / 20000, Integer.MAX_VALUE);
        runningTotalNano = 0;
    }

    private void weakestTick() {
        for (int i = 1; i < CHANGE_COUNT; i++) {
            energyChange.set(i - 1, energyChange.getLong(i));
        }
        energyChange.set(CHANGE_COUNT - 1, energyChange5 / 5);
        energyChange5 = 0;
    }

    public int getConnectionCount() {
        return fluxPlugCount + fluxPointCount + fluxStorageCount + fluxControllerCount;
    }

    public void recordExternalInput(BigNumber amount) {
        if (amount == null || amount.signum() <= 0) return;
        energyInputContainer20 = accumulate(energyInputContainer20, energyInputLong20, amount);
        energyInputLong20 = 0;
    }

    public void recordExternalOutput(BigNumber amount) {
        if (amount == null || amount.signum() <= 0) return;
        energyOutputContainer20 = accumulate(energyOutputContainer20, energyOutputLong20, amount);
        energyOutputLong20 = 0;
    }

    private void recordExternalInput(long amount) {
        if (amount <= 0) return;
        if (energyInputContainer20 != null) {
            energyInputContainer20.addEnergy(amount);
        } else if (energyInputLong20 <= Long.MAX_VALUE - amount) {
            energyInputLong20 += amount;
        } else {
            energyInputContainer20 = BigNumber.valueOf(energyInputLong20);
            energyInputContainer20.addEnergy(amount);
            energyInputLong20 = 0;
        }
    }

    private void recordExternalOutput(long amount) {
        if (amount <= 0) return;
        if (energyOutputContainer20 != null) {
            energyOutputContainer20.addEnergy(amount);
        } else if (energyOutputLong20 <= Long.MAX_VALUE - amount) {
            energyOutputLong20 += amount;
        } else {
            energyOutputContainer20 = BigNumber.valueOf(energyOutputLong20);
            energyOutputContainer20.addEnergy(amount);
            energyOutputLong20 = 0;
        }
    }

    private static BigNumber accumulate(BigNumber total, long primitiveTotal, BigNumber amount) {
        if (total == null) total = amount.deepCopy();
        else total.add(amount);
        if (primitiveTotal > 0) total.addEnergy(primitiveTotal);
        return total;
    }

    private static BigNumber averagePerTick(BigNumber total, long primitiveTotal) {
        if (total == null) {
            return primitiveTotal == 0
                    ? BigNumber.ZERO
                    : BigNumber.valueOf(primitiveTotal).divideSmallInteger(20);
        }
        if (primitiveTotal > 0) total.addEnergy(primitiveTotal);
        return total.divideSmallInteger(20);
    }

    private static BigNumber accumulateBuffer(BigNumber total, TransferHandler handler) {
        BigNumber amount = handler instanceof InternalBigNumberTransfer bigTransfer
                ? bigTransfer.getBufferContainer()
                : BigNumber.valueOf(handler.getBuffer());
        if (amount == null || amount.signum() <= 0) return total;
        if (total == null) return amount.deepCopy();
        total.add(amount);
        return total;
    }

    private void refreshDisplaySummaries() {
        energyInputDisplay = boundedDisplay(energyInputContainer);
        energyOutputDisplay = boundedDisplay(energyOutputContainer);
        totalBufferDisplay = boundedDisplay(totalBufferContainer);
        totalEnergyDisplay = boundedDisplay(totalEnergyContainer);
        inputOutputComparison = energyInputContainer.compareTo(energyOutputContainer);
        inputFitsLong = energyInputContainer.getExactEnergyLong().isPresent();
        outputFitsLong = energyOutputContainer.getExactEnergyLong().isPresent();
    }

    private static String boundedDisplay(BigNumber value) {
        String display = value == null || value.isEmpty() ? "0 FE" : value.toCalculationString();
        if (display.length() <= MAX_DISPLAY_LENGTH) return display;
        return display.substring(0, MAX_DISPLAY_LENGTH - 3) + "...";
    }

    public void writeNBT(CompoundTag tag) {
        refreshDisplaySummaries();
        tag.putInt("1", fluxPlugCount);
        tag.putInt("2", fluxPointCount);
        tag.putInt("3", fluxControllerCount);
        tag.putInt("4", fluxStorageCount);
        tag.putLong("5", energyInput);
        tag.putLong("6", energyOutput);
        if (!energyInputContainer.isEmpty()) {
            tag.put("big_input", energyInputContainer.toTag());
        }
        if (!energyOutputContainer.isEmpty()) {
            tag.put("big_output", energyOutputContainer.toTag());
        }
        tag.putLong("7", totalBuffer);
        tag.putLong("8", totalEnergy);
        if (!totalBufferContainer.isEmpty()) {
            tag.put("big_total_buffer", totalBufferContainer.toTag());
        }
        if (!totalEnergyContainer.isEmpty()) {
            tag.put("big_total_energy", totalEnergyContainer.toTag());
        }
        tag.putInt("9", averageTickMicro);
        tag.putLongArray("a", energyChange);

        // These bounded summaries are retained for Forge clients that do not
        // know the newer BigNumber fields yet. The exact fields above are the
        // authoritative values and match the 1.21.1 save/network contract.
        tag.putString("input_display", energyInputDisplay);
        tag.putString("output_display", energyOutputDisplay);
        tag.putString("buffer_display", totalBufferDisplay);
        tag.putString("energy_display", totalEnergyDisplay);
        tag.putInt("io_compare", inputOutputComparison);
        tag.putBoolean("input_fits_long", inputFitsLong);
        tag.putBoolean("output_fits_long", outputFitsLong);
    }

    public void readNBT(CompoundTag tag) {
        fluxPlugCount = tag.getInt("1");
        fluxPointCount = tag.getInt("2");
        fluxControllerCount = tag.getInt("3");
        fluxStorageCount = tag.getInt("4");
        energyInput = tag.getLong("5");
        energyOutput = tag.getLong("6");
        energyInputContainer = tag.contains("big_input")
                ? BigNumber.fromTag(tag.getCompound("big_input"))
                : energyInput > 0 ? BigNumber.valueOf(energyInput) : BigNumber.ZERO;
        energyOutputContainer = tag.contains("big_output")
                ? BigNumber.fromTag(tag.getCompound("big_output"))
                : energyOutput > 0 ? BigNumber.valueOf(energyOutput) : BigNumber.ZERO;
        totalBuffer = tag.getLong("7");
        totalEnergy = tag.getLong("8");
        totalBufferContainer = tag.contains("big_total_buffer")
                ? BigNumber.fromTag(tag.getCompound("big_total_buffer"))
                : totalBuffer > 0 ? BigNumber.valueOf(totalBuffer) : BigNumber.ZERO;
        totalEnergyContainer = tag.contains("big_total_energy")
                ? BigNumber.fromTag(tag.getCompound("big_total_energy"))
                : totalEnergy > 0 ? BigNumber.valueOf(totalEnergy) : BigNumber.ZERO;
        energyInput = energyInputContainer.getEnergyStoredLong();
        energyOutput = energyOutputContainer.getEnergyStoredLong();
        totalBuffer = totalBufferContainer.getEnergyStoredLong();
        totalEnergy = totalEnergyContainer.getEnergyStoredLong();
        energyInputDisplay = readDisplay(tag, "input_display", energyInputContainer);
        energyOutputDisplay = readDisplay(tag, "output_display", energyOutputContainer);
        totalBufferDisplay = readDisplay(tag, "buffer_display", totalBufferContainer);
        totalEnergyDisplay = readDisplay(tag, "energy_display", totalEnergyContainer);
        inputOutputComparison = tag.contains("io_compare")
                ? Integer.signum(tag.getInt("io_compare"))
                : energyInputContainer.compareTo(energyOutputContainer);
        inputFitsLong = tag.contains("input_fits_long")
                ? tag.getBoolean("input_fits_long") : energyInputContainer.getExactEnergyLong().isPresent();
        outputFitsLong = tag.contains("output_fits_long")
                ? tag.getBoolean("output_fits_long") : energyOutputContainer.getExactEnergyLong().isPresent();

        averageTickMicro = tag.getInt("9");
        long[] changes = tag.getLongArray("a");
        for (int i = 0; i < Math.min(changes.length, CHANGE_COUNT); i++) {
            energyChange.set(i, changes[i]);
        }
    }

    private static String readDisplay(CompoundTag tag, String key, BigNumber fallback) {
        String value = tag.getString(key);
        return value.isBlank() ? boundedDisplay(fallback) : value;
    }

    private static long saturatingAdd(long current, long amount) {
        if (amount <= 0) return current;
        return current > Long.MAX_VALUE - amount ? Long.MAX_VALUE : current + amount;
    }

    static long outputContribution(long change) {
        return change == Long.MIN_VALUE ? Long.MAX_VALUE : -change;
    }

    static long sumNonNegative(java.util.List<Long> values) {
        long sum = 0;
        for (long value : values) {
            if (value > 0) {
                if (sum > Long.MAX_VALUE - value) return Long.MAX_VALUE;
                sum += value;
            }
        }
        return sum;
    }
}
