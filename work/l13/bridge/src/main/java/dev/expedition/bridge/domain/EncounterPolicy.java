package dev.expedition.bridge.domain;

import java.util.*;
import java.util.function.Predicate;

/**
 * Encounter rules for the five-tier pool. The 2026-11-29 Codex baseline is adopted
 * (FORMAL_TIERS.md); the token set and the non-hostile roster below are the shipped
 * conservative roster. Unknown entity ids are KEPT: modded spawns are predominantly
 * hostile, and an outdated roster must never delete original content. Passage-critical
 * NPC exceptions are listed in FORMAL_TIERS.md; none are known for the current filtered
 * maps. Per-tier hostile compositions, elite probabilities and combat caps stay with the
 * B3 follow-up and B4 work — this interface filters first-generation NPCs and, where a
 * tier configures hostile_replace, replaces the dropped entities at their verified positions.
 *
 * Rules for first-generation template entities only. Spawners keep their original data,
 * later re-spawning stays with the L12/L13 partition rules, and no original template file
 * is modified: filtering happens in memory at placement time.
 */
public final class EncounterPolicy {
    /** Tier override roster: keep only hostile template entities, drop friendly/neutral/passive ones. */
    public static final String HOSTILE_ONLY = "hostile_only";
    /** Replace each dropped template entity with one hostile mob at the same verified position. */
    public static final String HOSTILE_REPLACE = "hostile_replace";
    private static final Set<String> KNOWN_TOKENS = Set.of(HOSTILE_ONLY,HOSTILE_REPLACE);
    /**
     * Reviewed replacement types. Catalog loading rejects anything else, so an unreviewed mob —
     * friendly or not — can never reach generation. Grow this set only after the corresponding
     * template-position audit (FORMAL_TIERS.md). Zombie is the audited melee baseline (camp II
     * runtime-verified 2026-12-04); skeleton is the audited ranged companion: identical footprint
     * at the audited NPC positions, no terrain griefing, pocket fabric keeps it out of daylight.
     */
    private static final Set<String> REVIEWED_REPLACEMENTS = Set.of("minecraft:zombie","minecraft:skeleton");
    // Decode all identities from the first ecosystem build, even those now quarantined.
    // New catalogs and the final placement boundary both apply the narrower policy below.
    private static final Set<String> SNAPSHOT_MOBS = Set.of(
            "minecraft:zombie","minecraft:skeleton","minecraft:spider","minecraft:cave_spider",
            "born_in_chaos_v1:zombie_bruiser","born_in_chaos_v1:decrepit_skeleton","born_in_chaos_v1:siamese_skeletons",
            "born_in_chaos_v1:skeleton_demoman","born_in_chaos_v1:phantom_creeper","born_in_chaos_v1:door_knight",
            "born_in_chaos_v1:fallen_chaos_knight","born_in_chaos_v1:supreme_bonescaller","born_in_chaos_v1:bone_imp",
            "born_in_chaos_v1:firelight","born_in_chaos_v1:nightmare_stalker","born_in_chaos_v1:skeleton_thrasher",
            "born_in_chaos_v1:restless_spirit",
            "mutantmonsters:mutant_zombie","mutantmonsters:mutant_skeleton",
            "mutantmonsters:mutant_enderman","mutantmonsters:mutant_creeper");
    /**
     * Shipped roster of non-hostile entity ids. Unknown ids are KEPT: modded spawns are
     * predominantly hostile, and an outdated roster must never delete original content.
     * Non-living entities (armor stands, frames, clouds) are outside the roster and kept.
     */
    private static final Set<String> NON_HOSTILE = Set.of(
            "minecraft:villager","minecraft:wandering_trader","minecraft:iron_golem","minecraft:snow_golem",
            "minecraft:turtle","minecraft:cat","minecraft:ocelot","minecraft:wolf","minecraft:parrot",
            "minecraft:fox","minecraft:panda","minecraft:rabbit","minecraft:horse","minecraft:donkey",
            "minecraft:mule","minecraft:llama","minecraft:trader_llama","minecraft:chicken","minecraft:cow",
            "minecraft:pig","minecraft:sheep","minecraft:goat","minecraft:bee","minecraft:bat",
            "minecraft:axolotl","minecraft:cod","minecraft:salmon","minecraft:pufferfish","minecraft:tropical_fish",
            "minecraft:squid","minecraft:glow_squid","minecraft:dolphin","minecraft:strider","minecraft:mooshroom",
            "minecraft:allay","minecraft:camel","minecraft:frog","minecraft:tadpole","minecraft:sniffer");

    private EncounterPolicy() {}

    public static boolean knownToken(String token) { return KNOWN_TOKENS.contains(token); }

    /** Whether this replacement type passed the position audit and may be configured at all. */
    public static boolean reviewedReplacement(String entityId) { return REVIEWED_REPLACEMENTS.contains(entityId); }

    /** Whether this mob passed the encounter-budget mechanism review and may enter a budget role pool. */
    public static boolean reviewedBudgetMob(String id) {
        return knownSnapshotMob(id) && !QUARANTINED.contains(id);
    }

    /**
     * P1 batch (2026-12-14): siamese_skeletons and phantom_creeper left quarantine under the
     * family model (SPECIAL_MOB_COMPAT.md). P2 batch: nightmare_stalker and restless_spirit
     * join as daylight-vanish melee members whose pocket roots keep their identity.
     * P3 batch: skeleton_demoman and firelight leave quarantine under the P3 guards; the
     * mutant creeper enters SNAPSHOT_MOBS with its minion family ledger. No id stays
     * quarantined: the remaining holds are unregistered rather than listed.
     */
    private static final Set<String> QUARANTINED=Set.of();
    static boolean knownSnapshotMob(String id) { return SNAPSHOT_MOBS.contains(id); }

    /**
     * Reviewed budget mobs per combat role (2026-12-13 production batch). Only reviewed mobs can
     * enter budget pools, and each mob is restricted to the roles its mechanisms support:
     * plain spiders climb instead of holding ranged posts, the scythe skeleton is not a
     * ranged-only pick, the bruiser/knight/thrasher are melee elites, the knight family may head
     * a boss role, and the staged Bonescaller is boss-only. Unknown or quarantined ids have no
     * entries and can never pass. Control roles stay empty until a reviewed control mob exists.
     */
    private static final Map<String,Set<String>> ROLE_ELIGIBILITY=Map.ofEntries(
            Map.entry("minecraft:zombie",Set.of("melee")),
            Map.entry("minecraft:skeleton",Set.of("ranged")),
            Map.entry("minecraft:spider",Set.of("mobile")),
            Map.entry("minecraft:cave_spider",Set.of("mobile")),
            Map.entry("born_in_chaos_v1:zombie_bruiser",Set.of("melee","elite")),
            Map.entry("born_in_chaos_v1:decrepit_skeleton",Set.of("melee")),
            Map.entry("born_in_chaos_v1:door_knight",Set.of("melee","elite")),
            Map.entry("born_in_chaos_v1:fallen_chaos_knight",Set.of("elite","boss")),
            Map.entry("born_in_chaos_v1:supreme_bonescaller",Set.of("boss")),
            Map.entry("born_in_chaos_v1:bone_imp",Set.of("mobile")),
            Map.entry("born_in_chaos_v1:skeleton_thrasher",Set.of("melee","elite")),
            Map.entry("born_in_chaos_v1:siamese_skeletons",Set.of("melee","elite")),
            Map.entry("born_in_chaos_v1:phantom_creeper",Set.of("melee","elite")),
            Map.entry("mutantmonsters:mutant_zombie",Set.of("elite")),
            Map.entry("mutantmonsters:mutant_skeleton",Set.of("elite")),
            Map.entry("born_in_chaos_v1:nightmare_stalker",Set.of("melee")),
            Map.entry("born_in_chaos_v1:restless_spirit",Set.of("melee")),
            Map.entry("mutantmonsters:mutant_enderman",Set.of("elite")),
            Map.entry("born_in_chaos_v1:skeleton_demoman",Set.of("melee","elite")),
            Map.entry("born_in_chaos_v1:firelight",Set.of("melee","elite")),
            Map.entry("mutantmonsters:mutant_creeper",Set.of("elite")));

    public static boolean reviewedRole(String role,String id) {
        if(role==null || id==null || !EncounterBudget.ROLES.contains(role))return false;
        var allowed=ROLE_ELIGIBILITY.get(id);
        return allowed!=null && allowed.contains(role) && reviewedBudgetMob(id);
    }

    public static void validateBudget(EncounterBudget.Config budget) {
        for(var role:budget.roles().values())for(String id:role.entities())
            if(!reviewedRole(role.name(),id) || role.cost()<SpecialMobCompat.minimumCost(role.name(),id))
                throw new IllegalArgumentException("Unsupported or underpriced encounter role "+role.name()+" for "+id);
    }

    /** Empty or absent roster keeps the original template encounter unchanged. */
    public static boolean keepsTemplateEntity(DungeonSpec spec, int tier, String entityTypeId) {
        var roster = spec.encounters().getOrDefault(tier, List.of());
        if (roster.isEmpty()) return true;
        if (roster.contains(HOSTILE_ONLY)) {
            if("minecraft:zombie_horse".equals(entityTypeId) && ExternalSiteBatch.candidate(spec)
                    && spec.provider()==DungeonSpec.Provider.BIC)return false;
            return !NON_HOSTILE.contains(entityTypeId);
        }
        return true; // Unknown tokens are rejected at configuration time; never delete on doubt.
    }

    public static Predicate<String> keepFor(DungeonSpec spec, int tier) {
        return id -> keepsTemplateEntity(spec, tier, id);
    }

    /** Whether this tier replaces dropped template entities with hostile mobs at their original positions. */
    public static boolean replacesDroppedEntities(DungeonSpec spec, int tier) {
        return spec.encounters().getOrDefault(tier, List.of()).contains(HOSTILE_REPLACE);
    }

    /** Hostile roster used for replacement at the given tier; empty when the tier does not replace. */
    public static List<String> replacementRoster(DungeonSpec spec, int tier) {
        return spec.encounterReplacements().getOrDefault(tier, List.of());
    }

    /**
     * Deterministic per-position roster pick: the same position and seed always choose the same
     * mob, so re-entry, reload and re-audit can never re-roll replacement content.
     */
    public static int replacementIndex(List<String> roster, long seed, int x, int y, int z) {
        if (roster == null || roster.isEmpty()) throw new IllegalArgumentException("Empty replacement roster");
        long h = seed ^ (x * 0x9E3779B97F4A7C15L) ^ (y * 0xC2B2AE3D27D4EB4FL) ^ (z * 0x165667B19E3779F9L);
        return Math.floorMod(h, roster.size());
    }
}
