package sonar.fluxnetworks.common.device.energy;

import sonar.fluxnetworks.api.energy.BigNumber;

public final class TestEngineOutputScheduler {

    private TestEngineOutputScheduler() {
    }

    @FunctionalInterface
    public interface Target {
        long receive(long amount, boolean simulate);
    }

    @FunctionalInterface
    public interface ContainerTarget {
        /** The target must not retain or mutate amount and returns a caller-owned snapshot. */
        BigNumber receive(BigNumber amount, boolean simulate);
    }

    public record Result(long transferred, int nextStartSide) {
    }

    public record ContainerResult(BigNumber transferred, int nextStartSide) {
    }

    /** Transfers stored energy and consumes only the amount actually committed. */
    public static Result transfer(BigNumber source, boolean authorized, boolean enabled, long limit,
                                  int startSide, Target[] targets) {
        long available = available(source, authorized, enabled, limit);
        Result result = dispatch(available, startSide, targets);
        if (result.transferred() > 0) source.extractChunk(result.transferred());
        return result;
    }

    /** Transfers one independent per-tick BigNumber budget without consuming source. */
    public static ContainerResult transferToContainer(BigNumber source, boolean authorized, boolean enabled,
                                                       int startSide, ContainerTarget[] targets) {
        if (!authorized || !enabled || source == null || source.isEmpty()) {
            return new ContainerResult(new BigNumber(0), startSide);
        }
        int normalizedStart = Math.floorMod(startSide, 6);
        int nextStart = (normalizedStart + 1) % 6;
        BigNumber remaining = source.deepCopy();
        BigNumber transferred = new BigNumber(0);

        for (int offset = 0; offset < 6 && !remaining.isEmpty(); offset++) {
            ContainerTarget target = targets[(normalizedStart + offset) % 6];
            if (target == null) continue;
            BigNumber simulated = clamp(target.receive(remaining, true), remaining);
            if (simulated.isEmpty()) continue;
            BigNumber committed = clamp(target.receive(simulated, false), simulated);
            if (committed.isEmpty()) continue;
            transferred.addEnergy(committed);
            remaining.subtract(committed);
        }
        return new ContainerResult(transferred, nextStart);
    }

    /** Simulates acceptance of one BigNumber tick budget without committing it. */
    public static BigNumber previewContainer(BigNumber source, boolean authorized, boolean enabled,
                                             int startSide, ContainerTarget[] targets) {
        if (!authorized || !enabled || source == null || source.isEmpty()) return new BigNumber(0);
        int normalizedStart = Math.floorMod(startSide, 6);
        BigNumber remaining = source.deepCopy();
        BigNumber receivable = new BigNumber(0);

        for (int offset = 0; offset < 6 && !remaining.isEmpty(); offset++) {
            ContainerTarget target = targets[(normalizedStart + offset) % 6];
            if (target == null) continue;
            BigNumber accepted = clamp(target.receive(remaining, true), remaining);
            if (accepted.isEmpty()) continue;
            receivable.addEnergy(accepted);
            remaining.subtract(accepted);
        }
        return receivable;
    }

    /** Preview how much bounded primitive energy would be accepted. */
    public static long preview(BigNumber source, boolean authorized, boolean enabled, long limit,
                               int startSide, Target[] targets) {
        long available = available(source, authorized, enabled, limit);
        return previewDispatch(available, startSide, targets);
    }

    private static long available(BigNumber source, boolean authorized, boolean enabled, long limit) {
        return authorized && enabled && limit > 0 ? source.quoteChunk(limit) : 0;
    }

    /** Dispatches an independent configured output to primitive energy targets. */
    public static Result transferGenerated(boolean authorized, boolean enabled, BigNumber limit,
                                           int startSide, Target[] targets) {
        long available = quoteAvailable(limit, authorized, enabled);
        return dispatch(available, startSide, targets);
    }

    public static long previewGenerated(boolean authorized, boolean enabled, BigNumber limit,
                                        int startSide, Target[] targets) {
        long available = quoteAvailable(limit, authorized, enabled);
        return previewDispatch(available, startSide, targets);
    }

    private static long quoteAvailable(BigNumber limit, boolean authorized, boolean enabled) {
        if (!authorized || !enabled || limit == null || limit.isEmpty()) return 0;
        return limit.quoteChunk(Long.MAX_VALUE);
    }

    private static Result dispatch(long available, int startSide, Target[] targets) {
        int normalizedStart = Math.floorMod(startSide, 6);
        int nextStart = (normalizedStart + 1) % 6;
        if (available <= 0) return new Result(0, nextStart);

        long transferred = 0;
        for (int offset = 0; offset < 6 && transferred < available; offset++) {
            Target target = targets[(normalizedStart + offset) % 6];
            if (target == null) continue;
            long offer = available - transferred;
            long simulated = clamp(target.receive(offer, true), offer);
            if (simulated <= 0) continue;
            long accepted = clamp(target.receive(simulated, false), simulated);
            transferred = saturatingAdd(transferred, accepted, available);
        }
        return new Result(transferred, nextStart);
    }

    private static long previewDispatch(long available, int startSide, Target[] targets) {
        if (available <= 0) return 0;
        int normalizedStart = Math.floorMod(startSide, 6);
        long receivable = 0;
        for (int offset = 0; offset < 6 && receivable < available; offset++) {
            Target target = targets[(normalizedStart + offset) % 6];
            if (target == null) continue;
            long offer = available - receivable;
            long accepted = clamp(target.receive(offer, true), offer);
            receivable = saturatingAdd(receivable, accepted, available);
        }
        return receivable;
    }

    private static BigNumber clamp(BigNumber value, BigNumber maximum) {
        if (value == null || value.signum() <= 0) return new BigNumber(0);
        return value.compareTo(maximum) > 0 ? maximum.deepCopy() : value;
    }

    private static long clamp(long value, long maximum) {
        if (value <= 0) return 0;
        return Math.min(value, maximum);
    }

    private static long saturatingAdd(long current, long value, long maximum) {
        if (value >= maximum - current) return maximum;
        return current + value;
    }
}
