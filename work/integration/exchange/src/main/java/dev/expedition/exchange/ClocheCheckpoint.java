package dev.expedition.exchange;

/**
 * Last observed state of a running IE garden cloche. Compare before and after
 * the server tick, including exports while the crop is stalled. Keep values,
 * not mutable stack references. Nothing here is written to the world.
 */
public final class ClocheCheckpoint {
    private boolean known;
    private float growth;
    private int fuel, energy, water, a, b, c, d;

    public boolean changed(float progress, int fertilizerTicks, int stored, int fluid,
                           int first, int second, int third, int fourth) {
        boolean dirty = known && (growth != progress || fuel != fertilizerTicks
                || energy != stored || water != fluid
                || a != first || b != second || c != third || d != fourth);
        known = true;
        growth = progress;
        fuel = fertilizerTicks;
        energy = stored;
        water = fluid;
        a = first;
        b = second;
        c = third;
        d = fourth;
        return dirty;
    }
}
