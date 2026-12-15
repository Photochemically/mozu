package dev.expedition.bridge.domain;

/** Stable per-instance budget draw id. Entity, portal, native pocket and root are bound in Forge data. */
public final class BossEncounter {
    public static final String CALLER="born_in_chaos_v1:supreme_bonescaller";
    public static final String TOWER_CALLER="born_in_chaos_v1:supreme_bonescaller_not_despawn";
    public static final String TOWER_ID="bic_dark_tower_supreme";
    public static final String STAGE_TWO="born_in_chaos_v1:supreme_bonescaller_stage_2";

    // A template resident is not a roll in the encounter budget. No role whitelist expansion.
    public static boolean tower(PortalRecord portal) {
        return portal!=null && portal.selection()!=null && portal.effectiveTier()==BicPilot.DARK_TOWER.tier
                && portal.selection().content().provider()==DungeonSpec.Provider.BIC
                && BicPilot.DARK_TOWER.id.equals(portal.selection().content().id())
                && BicPilot.DARK_TOWER.target.equals(portal.selection().content().target());
    }

    public static boolean towerMember(PortalRecord portal,int index,String type) {
        return index==0 && tower(portal) && (TOWER_CALLER.equals(type) || STAGE_TWO.equals(type));
    }

    public static boolean towerTerminal(String root,String current,boolean killed,boolean dead) {
        return TOWER_CALLER.equals(root) && STAGE_TWO.equals(current) && killed && dead;
    }

    public static String idFor(String root,int index) {
        return TOWER_CALLER.equals(root) && index==0 ? TOWER_ID : encounterId(index);
    }

    public static boolean terminal(String root,String current,boolean killed,boolean dead) {
        return EncounterPolicy.reviewedRole("boss",root) && finalDeath(root,current,killed,dead);
    }

    // Already-built encounters retain exactly the former boss identities. This exception
    // must NEVER grant permission to select or spawn a new boss from a stale snapshot.
    private static final java.util.Set<String> LEGACY_BOSSES=java.util.Set.of(
            "minecraft:zombie","minecraft:skeleton","minecraft:spider","minecraft:cave_spider",
            "born_in_chaos_v1:skeleton_thrasher");

    public static boolean pinnedTerminal(EncounterBudget.Config cfg,String root,String current,boolean killed,boolean dead) {
        if(root==null || cfg==null || cfg.role("boss")==null || !cfg.role("boss").entities().contains(root))return false;
        return terminal(root,current,killed,dead)
                || (LEGACY_BOSSES.contains(root) && finalDeath(root,current,killed,dead));
    }

    private static boolean finalDeath(String root,String current,boolean killed,boolean dead) {
        return killed && dead && (CALLER.equals(root) ? STAGE_TWO : root).equals(current);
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
        if(TOWER_ID.equals(id))return id;
        if(!id.startsWith("budget_boss_"))return null;
        try {
            int index=Integer.parseInt(id.substring("budget_boss_".length()));
            if(index<0 || !id.equals(encounterId(index)))return null;
        } catch(NumberFormatException e) { return null; }
        return id;
    }
}
