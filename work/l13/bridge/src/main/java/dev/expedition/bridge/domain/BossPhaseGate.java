package dev.expedition.bridge.domain;

/**
 * Pure gates for the managed Supreme Bonescaller phase transition. {@code BossDefeatEvents}
 * delegates its early-exit decisions here so the first-phase lethal damage, the retry window
 * and the recovery schedule are unit-testable without a server. Values mirror the pinned
 * BiC 1.7.5 procedure ({@code BonescallerPhaseContractTest} re-checks the real bytecode).
 */
public final class BossPhaseGate {
    /** BiC 1.7.5 switches the stage at or below this health. */
    public static final float PHASE_HEALTH = 15f;
    /** Ticks to wait before re-attempting a stage-two admission that was refused. */
    public static final long RETRY_TICKS = 20L;

    private BossPhaseGate() {}

    /** First-stage caller tracked for phase handling: dungeon pocket, caller type and root identity all match. */
    public static boolean trackedCaller(boolean inDungeon,String type,String root) {
        return inDungeon && (BossEncounter.CALLER.equals(type) || BossEncounter.TOWER_CALLER.equals(type)) && type.equals(root);
    }

    /** The original procedure swaps entities once health drops to the phase threshold or below. */
    public static boolean transitionEligible(float health) {
        return health <= PHASE_HEALTH;
    }

    /** A refused stage-two admission keeps the original and retries after the cooldown. */
    public static boolean retryBlocked(long retryAfter,long now) {
        return retryAfter > now;
    }

    /** Next admissible retry tick after an attempt at {@code now}. */
    public static long nextRetry(long now) {
        return now + RETRY_TICKS;
    }

    /**
     * Final-death completion: only the last phase, actually killed and dead, resolves the
     * encounter. Stage one, cancelled deaths, unloads and non-boss identities never count.
     */
    public static boolean terminal(String root,String current,boolean killed,boolean dead) {
        return BossEncounter.terminal(root,current,killed,dead);
    }
}
