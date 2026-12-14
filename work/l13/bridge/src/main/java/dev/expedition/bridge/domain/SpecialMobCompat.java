package dev.expedition.bridge.domain;

import java.util.*;

/**
 * P1 special-mob compatibility registry (SPECIAL_MOB_COMPAT.md, 2026-12-14 batch).
 *
 * <p>Four pinned-jar monsters join the reviewed budget pool under a family model: their
 * native splits, copies, downed states and summons stay intact, but every extra body is
 * attributed to the opening member's family instead of the shared summon cap, and native
 * abilities count against the per-mob mechanic cap like every other reviewed mob.</p>
 *
 * <ul>
 *   <li>{@code siamese_skeletons} splits into {@code siamese_skeletonsleft/right} at <=10 HP;
 *       the two children spawn via {@code EntityType.spawn(..., MOB_SUMMONED)} and the parent
 *       discards itself. The family keeps the encounter slot: one designated heir carries the
 *       reinforcement receipt and the paid mechanics, the sibling is a plain family body.</li>
 *   <li>{@code phantom_creeper} replaces itself with two {@code phantom_creeper_copy} mobs on
 *       the first {@code hurt} call (before damage application) and discards the parent. The
 *       copies never copy again (pinned bytecode), but the family guard caps them anyway.</li>
 *   <li>{@code mutant_zombie} has three downed/revive cycles (health 0, 140-tick tickDeath
 *       window, revive at 25% max health), raises plain zombies through
 *       {@code ZombieResurrection} (MOB_SUMMONED) and rewrites terrain through
 *       {@code SeismicWave.affectBlocks} setBlock/destroyBlock/removeBlock calls. The family
 *       caps concurrent resurrected zombies; the seismic terrain writes are refused inside
 *       expedition pockets by {@code SeismicWaveGuardMixin}.</li>
 *   <li>{@code mutant_skeleton} fires multi-arrow volleys, attempts 18 non-Mob body parts
 *       on death and detonates a short-range armor-bypassing burst. Parts may inflict damage and yield loot.
 *       They cost no extra AI slots or wave credits, but the encounter price includes them.</li>
 * </ul>
 *
 * <p>All ids are pinned to Born in Chaos 1.7.5
 * ({@code 9f242f4f3330f3d0d985f5f3ce9a92fe09016ff9c6162252f201d17009b28d7d}) and Mutant Monsters
 * 8.0.8 ({@code 9a1835dd388a04c37acb1384e7c39650804103b3dd9d4b3910fd49022d18a4bf}); bytecode
 * evidence is kept in {@code work/l13/audit/special-mob-p1-*.txt} (local, reproducible with
 * javap). The same string-based lookups make the runtime independent of both mod jars.</p>
 *
 * <p>P3 (2026-12-14): {@code skeleton_demoman} primes through its DETONATION effect at <=15 HP and
 * detonates a 3.0 null-source explosion (terrain inside pockets already stripped by the detonate
 * guard); {@code firelight} dies into a direct FIRE block write that the death-fire guard suppresses
 * for pocket roots; {@code mutant_creeper} jump/detonation explosions route through
 * {@code MutatedExplosion} (mob-griefing gated, entity damage preserved by the detonate-handler
 * fix) and its {@code SpawnMinionsGoal} minions join the family ledger under a per-root cap.
 * Bytecode evidence: {@code work/l13/audit/special-mob-p3-*.txt} (local javap exports).</p>
 */
public final class SpecialMobCompat {
    private SpecialMobCompat() {}

    public static final String SIAMESE = "born_in_chaos_v1:siamese_skeletons";
    public static final String SIAMESE_LEFT = "born_in_chaos_v1:siamese_skeletonsleft";
    public static final String SIAMESE_RIGHT = "born_in_chaos_v1:siamese_skeletonsright";
    public static final String PHANTOM_CREEPER = "born_in_chaos_v1:phantom_creeper";
    public static final String PHANTOM_CREEPER_COPY = "born_in_chaos_v1:phantom_creeper_copy";
    public static final String MUTANT_ZOMBIE = "mutantmonsters:mutant_zombie";
    public static final String MUTANT_SKELETON = "mutantmonsters:mutant_skeleton";
    public static final String NIGHTMARE_STALKER = "born_in_chaos_v1:nightmare_stalker";
    public static final String RESTLESS_SPIRIT = "born_in_chaos_v1:restless_spirit";
    public static final String MUTANT_ENDERMAN = "mutantmonsters:mutant_enderman";
    public static final String ENDERSOUL_CLONE = "mutantmonsters:endersoul_clone";
    public static final String SKELETON_DEMOMAN = "born_in_chaos_v1:skeleton_demoman";
    public static final String FIRELIGHT = "born_in_chaos_v1:firelight";
    public static final String MUTANT_CREEPER = "mutantmonsters:mutant_creeper";
    public static final String CREEPER_MINION = "mutantmonsters:creeper_minion";

    /** Zombie variants {@code ZombieResurrection.getZombieByLocation} can raise by biome. */
    private static final Set<String> RESURRECTED_ZOMBIES = Set.of(
            "minecraft:zombie", "minecraft:husk", "minecraft:drowned", "minecraft:zombie_villager");

    /** Parent type -> family children in spawn order. The first confirmed child becomes the heir. */
    private static final Map<String, List<String>> FAMILY_CHILDREN = Map.of(
            SIAMESE, List.of(SIAMESE_RIGHT, SIAMESE_LEFT),
            PHANTOM_CREEPER, List.of(PHANTOM_CREEPER_COPY, PHANTOM_CREEPER_COPY));

    /**
     * Concurrent resurrected-zombie cap per mutant-zombie family. The native cycle raises one
     * zombie per resurrection spot; the cap keeps the un-ledgered summons bounded without
     * touching the shared bone-imp/maggot summon quota. Never raise above the pocket total cap.
     */
    public static final int MUTANT_ZOMBIE_RESURRECTION_CAP = 3;

    /** Seven offsets plus the previous position. Only four live, native transient clones per root. */
    public static final int MUTANT_ENDERMAN_CLONE_CAP = 4;

    /**
     * Concurrent combat-minion cap per mutant-creeper family (SPECIAL_MOB_COMPAT.md, P3).
     * The native {@code SpawnMinionsGoal} raises 1-4 untamed minions per activation with no
     * ledger; the family cap keeps the pocket population and the laptop-server load bounded.
     * Minion seats are durable: death or despawn releases them, chunk unload does not.
     */
    public static final int MUTANT_CREEPER_MINION_CAP = 4;

    private static final Set<String> PORTABLE=Set.of("armor","tough","tough_rare","strong");
    public static boolean transferable(String mechanic){return PORTABLE.contains(mechanic);}

    /** Minimum cost for a single opening slot, before any paid abilities. */
    public static int minimumCost(String role,String id) {
        if(isFamilyRoot(id))return "elite".equals(role)?5:3;
        if(MUTANT_ZOMBIE.equals(id))return 7;
        if(MUTANT_SKELETON.equals(id))return 8;
        if(MUTANT_ENDERMAN.equals(id))return 9;
        if(MUTANT_CREEPER.equals(id))return 9;
        if(NIGHTMARE_STALKER.equals(id) || RESTLESS_SPIRIT.equals(id))return 3;
        if(SKELETON_DEMOMAN.equals(id) || FIRELIGHT.equals(id))return "elite".equals(role)?5:3;
        return 1;
    }

    public static boolean in(EncounterBudget.Config config) {
        return config.roles().values().stream().flatMap(r->r.entities().stream()).anyMatch(SpecialMobCompat::isSpecialMob);
    }

    /** Whether this id is a family root whose split/copy children adopt at placement. */
    public static boolean isFamilyRoot(String entityId) {
        return FAMILY_CHILDREN.containsKey(entityId);
    }

    /**
     * The two P2 spirits discard and/or burn themselves away at day through per-tick
     * procedures; pocket roots keep their identity via the vanish guards. Outside pockets
     * the native daylight behavior stays untouched.
     */
    public static boolean isDaylightVanishMob(String entityId) {
        return NIGHTMARE_STALKER.equals(entityId) || RESTLESS_SPIRIT.equals(entityId);
    }

    /** Whether this id is a split/copy child that must be adopted by a family root. */
    public static boolean isFamilyChild(String entityId) {
        return FAMILY_CHILDREN.values().stream().anyMatch(children -> children.contains(entityId));
    }

    /** Child types of a family root, in spawn order; empty when the id is not a root. */
    public static List<String> familyChildren(String rootId) {
        return FAMILY_CHILDREN.getOrDefault(rootId, List.of());
    }

    /** Whether this id is a zombie variant a mutant zombie resurrection may raise. */
    public static boolean isResurrectedZombie(String entityId) {
        return RESURRECTED_ZOMBIES.contains(entityId);
    }

    /** Whether this id is one of the reviewed special mobs (root only). */
    public static boolean isSpecialMob(String entityId) {
        return isFamilyRoot(entityId) || MUTANT_ZOMBIE.equals(entityId) || MUTANT_SKELETON.equals(entityId)
                || NIGHTMARE_STALKER.equals(entityId) || RESTLESS_SPIRIT.equals(entityId)
                || MUTANT_ENDERMAN.equals(entityId)
                || SKELETON_DEMOMAN.equals(entityId) || FIRELIGHT.equals(entityId)
                || MUTANT_CREEPER.equals(entityId);
    }

    /**
     * Whether this reviewed mob may appear in a III-tier roster. Split roots and daylight
     * vanish spirits keep their P1/P2 admission; the demoman and the firelight join them as
     * plain three-point melee members with one counted native ability each.
     */
    public static boolean isReviewedTierThree(String entityId) {
        return isFamilyRoot(entityId) || isDaylightVanishMob(entityId)
                || SKELETON_DEMOMAN.equals(entityId) || FIRELIGHT.equals(entityId);
    }

    /**
     * Concurrent summon cap for a family root; 0 means the family raises no capped summons.
     * Mutant zombies raise resurrected zombies; the two BiC families only ever produce their
     * own two children, which the adoption guard caps by the child list itself. Mutant
     * creepers raise combat minions through the same family ledger.
     */
    public static int familySummonCap(String rootId) {
        if (MUTANT_ZOMBIE.equals(rootId)) return MUTANT_ZOMBIE_RESURRECTION_CAP;
        if (MUTANT_ENDERMAN.equals(rootId)) return MUTANT_ENDERMAN_CLONE_CAP;
        if (MUTANT_CREEPER.equals(rootId)) return MUTANT_CREEPER_MINION_CAP;
        return 0;
    }

    /**
     * Native-ability slot counts for the four P1 mobs. Values must stay consistent with
     * {@link MechanicRegistry#NATIVE_FLOOR} and the packaged mechanics.json:
     * the siamese split and the phantom creeper replacement are one counted ability each,
     * the mutant zombie downed/revive cycle plus shockwave/resurrections and the mutant
     * skeleton volley plus death burst occupy both slots, so neither elite can stack paid
     * mechanics on top.
     */
    public static final Map<String, Integer> NATIVE_ABILITIES = Map.of(
            SIAMESE, 1,
            PHANTOM_CREEPER, 1,
            MUTANT_ZOMBIE, 2,
            MUTANT_SKELETON, 2,
            NIGHTMARE_STALKER, 1,
            RESTLESS_SPIRIT, 1,
            MUTANT_ENDERMAN, 2,
            SKELETON_DEMOMAN, 1,
            FIRELIGHT, 1,
            MUTANT_CREEPER, 2);

    /** setClone changes a synced flag, never the registered entity type or family role. */
    public static boolean isRootBody(String rootId, String currentId) {
        return rootId.equals(currentId);
    }
}
