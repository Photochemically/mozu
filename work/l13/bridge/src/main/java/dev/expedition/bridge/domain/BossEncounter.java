package dev.expedition.bridge.domain;

/** Stable per-instance budget draw id. Entity, portal, native pocket and root are bound in Forge data. */
public final class BossEncounter {
    public static final String CALLER="born_in_chaos_v1:supreme_bonescaller";
    public static final String STAGE_TWO="born_in_chaos_v1:supreme_bonescaller_stage_2";

    public static boolean terminal(String root,String current,boolean killed,boolean dead) {
        if(!killed || !dead || !EncounterPolicy.reviewedRole("boss",root))return false;
        return (CALLER.equals(root) ? STAGE_TWO : root).equals(current);
    }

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
        try {
            int index=Integer.parseInt(id.substring("budget_boss_".length()));
            if(index<0 || !id.equals(encounterId(index)))return null;
        } catch(NumberFormatException e) { return null; }
        return id;
    }
}
