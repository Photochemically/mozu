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
     * player-attributed explosions (player entity or TNT primed by a player) may
     * break blocks; entity damage and knockback are never touched by this decision.
     */
    public static boolean explosionMayBreakBlocks(boolean insideExpeditionPocket, boolean playerAttributed) {
        return !insideExpeditionPocket || playerAttributed;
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

    /**
     * Whether a living entity may destroy a block (ender dragon/wither block breaking,
     * zombie door breaking, modded equivalents). Inside an expedition pocket only
     * players may.
     */
    public static boolean livingDestructionAllowed(boolean insideExpeditionPocket, boolean entityIsPlayer) {
        return !insideExpeditionPocket || entityIsPlayer;
    }
}
