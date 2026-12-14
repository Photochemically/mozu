package dev.expedition.bridge.domain;

/**
 * Fixed gameplay boundary (approved in the project baseline): monsters must not destroy
 * terrain inside expedition pockets, while players keep their normal build/destroy freedom.
 *
 * <p>Exact device protection (doors, supports, machine components) stays in
 * {@code ManagedDoorProtection}; this policy only answers the instance-wide
 * "who may break what" questions. All functions are pure so they can be verified
 * with decision-table tests without bootstrapping a Minecraft world.</p>
 */
public final class EnvironmentDestructionPolicy {
    private EnvironmentDestructionPolicy() {}

    /**
     * Whether an explosion may damage terrain. Inside an expedition pocket only
     * player-attributed explosions and ordinary ownerless TNT may
     * break blocks; entity damage and knockback are never touched by this decision.
     */
    public static boolean explosionMayBreakBlocks(boolean insideExpeditionPocket, boolean permittedSource) {
        return !insideExpeditionPocket || permittedSource;
    }

    /** The detonation event's entity list is independent of its terrain list. */
    public static <T> void protectExplosion(java.util.List<T> blocks, boolean centerInside,
                                            boolean permitted, java.util.function.Predicate<T> inside) {
        if (permitted || blocks.isEmpty()) return;
        if (!explosionMayBreakBlocks(centerInside, false)) blocks.clear();
        else blocks.removeIf(pos -> !explosionBlockAllowed(false, inside.test(pos), false));
    }

    /**
     * Per-block decision for monster explosions. A monster detonating at an island edge or under a
     * platform has its center outside the pocket while some affected blocks fall inside it; the
     * center-only rule would let those blocks be destroyed. Only blocks that are both outside the
     * pocket and part of a center-outside explosion survive the strip.
     */
    public static boolean explosionBlockAllowed(boolean centerInPocket, boolean blockInPocket, boolean permittedSource) {
        if (permittedSource) return true;
        return !centerInPocket && !blockInPocket;
    }

    /**
     * Whether this mob-griefing action (enderman pickup, creeper damage, wither
     * block breaking and other {@code getMobGriefingEvent} consumers) is allowed.
     * Players are never griefers through this event, but the flag is kept explicit
     * so a hypothetical player-passing caller is left untouched.
     */
    public static boolean mobGriefingAllowed(boolean insideExpeditionPocket, boolean grieferIsPlayer) {
        return !insideExpeditionPocket || grieferIsPlayer;
    }

    public static boolean blockMonsterWave(boolean mob,boolean groundInside,boolean aboveInside) {
        return mob && (groundInside || aboveInside);
    }

    /**
     * Whether a living entity may destroy a block (ender dragon/wither block breaking,
     * zombie door breaking, modded equivalents). Inside an expedition pocket only
     * players may.
     */
    public static boolean livingDestructionAllowed(boolean insideExpeditionPocket, boolean entityIsPlayer) {
        return !insideExpeditionPocket || entityIsPlayer;
    }
}
