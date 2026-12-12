package dev.expedition.bridge.domain;

/**
 * Boss encounter identity for budget squads (B3 ecosystem batch, 2026-12-12). Boss-role mobs
 * carry a persistent entity tag so the final-death listener can attribute the kill to the owning
 * instance; the same draw index always names the same encounter, so re-entry and reload cannot
 * re-roll the completion state. Completion is recorded once per encounter id in
 * {@link PortalRecord#recordBossDefeat}, which is already persisted; reward tables stay with B4.
 */
public final class BossEncounter {
    public static final String TAG_PREFIX = "expedition_bridge:boss_";

    private BossEncounter() {}

    /** Stable per-instance encounter id for the draw index (0-based). */
    public static String encounterId(int drawIndex) {
        if(drawIndex<0)throw new IllegalArgumentException("Negative boss draw index");
        return "budget_boss_" + drawIndex;
    }

    /** Persistent entity tag marking a budget boss spawn for final-death attribution. */
    public static String tagFor(int drawIndex) {
        return TAG_PREFIX + encounterId(drawIndex);
    }

    /** Recover the encounter id from an entity tag, or null when the tag is not a boss marker. */
    public static String encounterIdFromTag(String tag) {
        if(tag==null || !tag.startsWith(TAG_PREFIX))return null;
        var id=tag.substring(TAG_PREFIX.length());
        if(!id.startsWith("budget_boss_"))return null;
        try { Integer.parseInt(id.substring("budget_boss_".length())); } catch(NumberFormatException e) { return null; }
        return id;
    }
}
