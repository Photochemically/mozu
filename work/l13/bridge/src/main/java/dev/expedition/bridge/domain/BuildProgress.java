package dev.expedition.bridge.domain;

/** Milestones in permille of the build, not elapsed time. Only activation can publish 1000. */
public record BuildProgress(Stage stage, int permille) {
    public enum Stage {
        PREPARING, TERRAIN, WATER, STRUCTURE, ROUTES, INDEX, FLUID, NATIVE, FINALIZING, READY, FAILED;

        public boolean terminal() { return this == READY || this == FAILED; }
        public boolean measured() {
            return this == TERRAIN || this == WATER || this == STRUCTURE || this == INDEX || this == NATIVE;
        }
    }
    public static final BuildProgress START = new BuildProgress(Stage.PREPARING, 0);
    public static final BuildProgress ROUTES = new BuildProgress(Stage.ROUTES, 860);
    public static final BuildProgress FLUID = new BuildProgress(Stage.FLUID, 970);
    public static final BuildProgress SAVING = new BuildProgress(Stage.FINALIZING, 990);
    public static final BuildProgress READY = new BuildProgress(Stage.READY, 1000);
    public static final BuildProgress FAILED = new BuildProgress(Stage.FAILED, 0);

    public BuildProgress {
        if (stage == null || permille < 0 || permille > 1000 || (stage == Stage.READY) != (permille == 1000))
            throw new IllegalArgumentException("Invalid generation progress");
    }

    public static BuildProgress terrain(IslandCursor cursor, boolean basin, boolean waterPass) {
        return span(waterPass ? Stage.WATER : Stage.TERRAIN, waterPass ? 500 : 0,
                basin && !waterPass ? 500 : 650, cursor.completedColumns(), cursor.totalColumns());
    }
    public static BuildProgress structure(boolean terrain, long done, long total) {
        return span(Stage.STRUCTURE, terrain ? 650 : 0, 860, done, total);
    }
    public static BuildProgress index(long done, long total) { return span(Stage.INDEX, 900, 970, done, total); }
    public static BuildProgress inventory(long indexed,long chunks,int completed,int checks) {
        if(indexed<chunks)return span(Stage.INDEX,900,940,indexed,chunks);
        return checks==0?new BuildProgress(Stage.INDEX,970):span(Stage.INDEX,940,970,completed,checks);
    }
    public static BuildProgress room(long done, long total) { return span(Stage.NATIVE, 0, 900, done, total); }

    private static BuildProgress span(Stage stage, int from, int to, long done, long total) {
        double ratio = total <= 0 ? 0 : Math.max(0, Math.min(1, (double) done / total));
        return new BuildProgress(stage, from + (int) ((to - from) * ratio));
    }
}
