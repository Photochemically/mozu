package dev.expedition.exchange;

/** Discrete costs. A run is one recipe, an active tick is shared by the whole arc furnace. */
final class LineCost {
    static final int TANK = 12_000;
    static final int SLOTS = 12;
    static final int ELECTRODES = 3;

    private LineCost() {}

    static long ceil(long amount, int unit) {
        if (amount < 0 || unit <= 0) throw new IllegalArgumentException("Invalid amount or unit");
        return amount == 0 ? 0 : 1 + (amount - 1) / unit;
    }

    // The saw outputs the part before damaging its blade. The last cut counts even at 1 durability.
    static long cuts(int remaining, int wear) {
        return ceil(remaining, wear);
    }

    static long replacements(int jobs, int remaining, int full, int wear) {
        if (jobs < 0 || remaining > full || full <= 0) throw new IllegalArgumentException("Invalid tool");
        long left = Math.max(0, jobs - cuts(remaining, wear));
        return ceil(left, Math.toIntExact(cuts(full, wear)));
    }

    record Oven(long oil, int beforeDrain, long minimumDrain) {}
    static Oven oven(int free, int blocks, int perBlock, int singles, int perSingle) {
        if (free < 0 || free > TANK || blocks < 0 || singles < 0 || perBlock < 0 || perSingle < 0 ||
                perBlock > TANK || perSingle > TANK) throw new IllegalArgumentException("Invalid oven batch");
        long total = (long)blocks * perBlock + (long)singles * perSingle;
        int n = perBlock == 0 ? blocks : Math.min(blocks, free / perBlock);
        if (n == blocks) {
            int space = free - blocks * perBlock;
            n = Math.addExact(n, perSingle == 0 ? singles : Math.min(singles, space / perSingle));
        }
        return new Oven(total, n, Math.max(0, total - free));
    }

    static long draw(int runs, int energy, int ticks) {
        if (runs < 0 || energy < 0 || ticks <= 0) throw new IllegalArgumentException("Invalid process");
        return Math.multiplyExact((long)runs * ticks, energy / ticks);
    }

    record Arc(int runs, int spare, long power, int perTick, long serial, long parallel) {
        long sets(long ticks, int life) {
            return ceil(ticks, life);
        }
    }

    // The energy buffer, output clearance and simultaneous feeds can only reduce ideal concurrency.
    static Arc arc(int count, int required, int energy, int ticks, int... additiveRuns) {
        if (count <= 0 || required <= 0 || ticks <= 0 || energy < 0 || additiveRuns.length > 4)
            throw new IllegalArgumentException("Invalid arc recipe");
        int runs = count / required;
        for (int possible : additiveRuns) {
            if (possible < 0) throw new IllegalArgumentException("Invalid additive");
            runs = Math.min(runs, possible);
        }
        int perTick = energy / ticks;
        long serial = (long)runs * ticks;
        return new Arc(runs, count - required * runs, draw(runs, energy, ticks),
                perTick, serial, ceil(runs, SLOTS) * ticks);
    }

    static boolean missedWear(boolean processed, int remainingEnergy) {
        return processed && remainingEnergy == 0;
    }
}
