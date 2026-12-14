package dev.expedition.bridge.client;

import dev.expedition.bridge.domain.BuildProgress;
import dev.expedition.bridge.domain.NaturalEntryPlan;

/** Interpolates only between two server observations. Shimmer never changes the fill. */
final class BuildCueTimeline {
    private BuildProgress progress;
    private long sampled, changed;
    private double from;

    BuildCueTimeline(BuildProgress initial,long tick) {
        progress=initial;
        sampled=changed=tick;
        from=initial.permille();
    }

    void accept(BuildProgress next,long tick) {
        sampled=tick;
        if(next.equals(progress))return;
        from=next.stage().terminal() || progress.stage().terminal() || next.permille()<progress.permille()
                ? next.permille() : value(tick);
        progress=next;
        changed=tick;
    }

    double value(double now) {
        double t=Math.min(1,Math.max(0,(now-changed)/4.0));
        return from+(progress.permille()-from)*t;
    }
    int percent(double now) { return (int)(value(now)/10); }
    boolean expired(long now) {
        if(now<sampled)return true;
        return progress.stage().terminal() ? now-changed>=40 : now-sampled>=120;
    }
    double elapsed(double now) { return Math.max(0,now-changed); }
    BuildProgress.Stage stage() { return progress.stage(); }

    static int color(NaturalEntryPlan.Type door) {
        return switch(door) {
            case CHERRY -> 0xffafcc;
            case OAK -> 0xffca73;
            case DARK_OAK -> 0xbacbff;
            case WARPED -> 0x53f2db;
            case CRIMSON -> 0xff516c;
            case GOLD -> 0xffea66;
            case UNSTABLE -> 0xc0ec71;
            case EMBER -> 0xff8645;
            case ECHO -> 0xd69aff;
        };
    }
}
