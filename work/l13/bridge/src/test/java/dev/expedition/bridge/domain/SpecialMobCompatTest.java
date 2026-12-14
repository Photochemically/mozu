package dev.expedition.bridge.domain;

import org.junit.jupiter.api.Test;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * P1 special-mob registry integrity (SPECIAL_MOB_COMPAT.md): the four reviewed mobs must be
 * budget-eligible under exactly their pinned roles, carry the reviewed native-ability counts
 * and resolve their family children through the pinned Born in Chaos 1.7.5 registries.
 */
class SpecialMobCompatTest {

    @Test void familyRootsAndChildrenArePinned() {
        assertEquals(List.of("born_in_chaos_v1:siamese_skeletonsright", "born_in_chaos_v1:siamese_skeletonsleft"),
                SpecialMobCompat.familyChildren(SpecialMobCompat.SIAMESE), "siamese split order");
        assertEquals(List.of("born_in_chaos_v1:phantom_creeper_copy", "born_in_chaos_v1:phantom_creeper_copy"),
                SpecialMobCompat.familyChildren(SpecialMobCompat.PHANTOM_CREEPER), "phantom copies spawn twice");
        assertTrue(SpecialMobCompat.isFamilyRoot(SpecialMobCompat.SIAMESE));
        assertTrue(SpecialMobCompat.isFamilyRoot(SpecialMobCompat.PHANTOM_CREEPER));
        assertFalse(SpecialMobCompat.isFamilyRoot(SpecialMobCompat.MUTANT_ZOMBIE), "mutant zombies raise summons, not split children");
        assertFalse(SpecialMobCompat.isFamilyRoot("minecraft:zombie"));
        assertTrue(SpecialMobCompat.isFamilyChild("born_in_chaos_v1:siamese_skeletonsleft"));
        assertTrue(SpecialMobCompat.isFamilyChild("born_in_chaos_v1:siamese_skeletonsright"));
        assertTrue(SpecialMobCompat.isFamilyChild("born_in_chaos_v1:phantom_creeper_copy"));
        assertFalse(SpecialMobCompat.isFamilyChild("born_in_chaos_v1:phantom_creeper"), "the parent is a root, not a child");
    }

    @Test void specialMobSetIsExactlyTheReviewedRoots() {
        assertTrue(SpecialMobCompat.isSpecialMob(SpecialMobCompat.SIAMESE));
        assertTrue(SpecialMobCompat.isSpecialMob(SpecialMobCompat.PHANTOM_CREEPER));
        assertTrue(SpecialMobCompat.isSpecialMob(SpecialMobCompat.MUTANT_ZOMBIE));
        assertTrue(SpecialMobCompat.isSpecialMob(SpecialMobCompat.MUTANT_SKELETON));
        assertTrue(SpecialMobCompat.isSpecialMob(SpecialMobCompat.NIGHTMARE_STALKER));
        assertTrue(SpecialMobCompat.isSpecialMob(SpecialMobCompat.RESTLESS_SPIRIT));
        assertTrue(SpecialMobCompat.isSpecialMob(SpecialMobCompat.MUTANT_ENDERMAN));
        assertTrue(SpecialMobCompat.isSpecialMob(SpecialMobCompat.SKELETON_DEMOMAN));
        assertTrue(SpecialMobCompat.isSpecialMob(SpecialMobCompat.FIRELIGHT));
        assertTrue(SpecialMobCompat.isSpecialMob(SpecialMobCompat.MUTANT_CREEPER));
        assertFalse(SpecialMobCompat.isSpecialMob("born_in_chaos_v1:siamese_skeletonsleft"), "children are not roots");
        assertFalse(SpecialMobCompat.isSpecialMob("mutantmonsters:endersoul_clone"), "clones are family summons");
        assertFalse(SpecialMobCompat.isSpecialMob("mutantmonsters:creeper_minion"), "minions are family summons");
        assertFalse(SpecialMobCompat.isSpecialMob("minecraft:zombie"));
    }

    @Test void resurrectionAttributionAndCapArePinned() {
        assertTrue(SpecialMobCompat.isResurrectedZombie("minecraft:zombie"));
        assertTrue(SpecialMobCompat.isResurrectedZombie("minecraft:husk"));
        assertTrue(SpecialMobCompat.isResurrectedZombie("minecraft:drowned"));
        assertTrue(SpecialMobCompat.isResurrectedZombie("minecraft:zombie_villager"));
        assertFalse(SpecialMobCompat.isResurrectedZombie("minecraft:skeleton"));
        assertEquals(SpecialMobCompat.MUTANT_ZOMBIE_RESURRECTION_CAP,
                SpecialMobCompat.familySummonCap(SpecialMobCompat.MUTANT_ZOMBIE));
        assertEquals(0, SpecialMobCompat.familySummonCap(SpecialMobCompat.SIAMESE), "splits are capped by the child list");
    }

    @Test void nativeAbilitiesMatchTheMechanicFloor() {
        assertEquals(1, SpecialMobCompat.NATIVE_ABILITIES.get(SpecialMobCompat.SIAMESE));
        assertEquals(1, SpecialMobCompat.NATIVE_ABILITIES.get(SpecialMobCompat.PHANTOM_CREEPER));
        assertEquals(2, SpecialMobCompat.NATIVE_ABILITIES.get(SpecialMobCompat.MUTANT_ZOMBIE));
        assertEquals(2, SpecialMobCompat.NATIVE_ABILITIES.get(SpecialMobCompat.MUTANT_SKELETON));
        assertEquals(1, SpecialMobCompat.NATIVE_ABILITIES.get(SpecialMobCompat.NIGHTMARE_STALKER));
        assertEquals(1, SpecialMobCompat.NATIVE_ABILITIES.get(SpecialMobCompat.RESTLESS_SPIRIT));
        assertEquals(2, SpecialMobCompat.NATIVE_ABILITIES.get(SpecialMobCompat.MUTANT_ENDERMAN));
        for (var entry : SpecialMobCompat.NATIVE_ABILITIES.entrySet()) {
            int floor = MechanicRegistry.EMPTY.nativeCount(entry.getKey());
            assertTrue(floor >= entry.getValue(),
                    "mechanic registry floor must never undercut the reviewed native count: " + entry.getKey());
        }
    }

    @Test void endermanCloneCapAndMorphIdentityArePinned() {
        assertEquals(SpecialMobCompat.MUTANT_ENDERMAN_CLONE_CAP,
                SpecialMobCompat.familySummonCap(SpecialMobCompat.MUTANT_ENDERMAN));
        assertEquals(SpecialMobCompat.MUTANT_CREEPER_MINION_CAP,
                SpecialMobCompat.familySummonCap(SpecialMobCompat.MUTANT_CREEPER),
                "combat minions are capped family summons");
        assertEquals(0, SpecialMobCompat.familySummonCap(SpecialMobCompat.NIGHTMARE_STALKER),
                "spirits raise no family summons");
        assertFalse(SpecialMobCompat.isRootBody(SpecialMobCompat.MUTANT_ENDERMAN, SpecialMobCompat.ENDERSOUL_CLONE),
                "a real clone can never present as its parent");
        assertTrue(SpecialMobCompat.isRootBody(SpecialMobCompat.MUTANT_ENDERMAN, SpecialMobCompat.MUTANT_ENDERMAN));
        assertFalse(SpecialMobCompat.isRootBody(SpecialMobCompat.MUTANT_ZOMBIE, SpecialMobCompat.ENDERSOUL_CLONE));
        assertTrue(SpecialMobCompat.isDaylightVanishMob(SpecialMobCompat.NIGHTMARE_STALKER));
        assertTrue(SpecialMobCompat.isDaylightVanishMob(SpecialMobCompat.RESTLESS_SPIRIT));
        assertFalse(SpecialMobCompat.isDaylightVanishMob(SpecialMobCompat.SIAMESE));
    }

    @Test void minimumCostsReflectTheP2CombatValue() {
        assertEquals(3, SpecialMobCompat.minimumCost("melee", SpecialMobCompat.NIGHTMARE_STALKER));
        assertEquals(3, SpecialMobCompat.minimumCost("melee", SpecialMobCompat.RESTLESS_SPIRIT));
        assertEquals(9, SpecialMobCompat.minimumCost("elite", SpecialMobCompat.MUTANT_ENDERMAN),
                "teleport mobility and clone summons keep the enderman above the mutants");
        assertTrue(SpecialMobCompat.minimumCost("elite", SpecialMobCompat.MUTANT_ENDERMAN)
                > SpecialMobCompat.minimumCost("elite", SpecialMobCompat.MUTANT_SKELETON));
        assertEquals(3, SpecialMobCompat.minimumCost("melee", SpecialMobCompat.SKELETON_DEMOMAN));
        assertEquals(5, SpecialMobCompat.minimumCost("elite", SpecialMobCompat.SKELETON_DEMOMAN));
        assertEquals(3, SpecialMobCompat.minimumCost("melee", SpecialMobCompat.FIRELIGHT));
        assertEquals(5, SpecialMobCompat.minimumCost("elite", SpecialMobCompat.FIRELIGHT));
        assertEquals(9, SpecialMobCompat.minimumCost("elite", SpecialMobCompat.MUTANT_CREEPER),
                "jump/death explosions and minions keep the creeper on the enderman tier");
    }

    @Test void budgetsNeverExceedTheTwoSlotCapForP1Mobs() {
        var registry = packagedRegistry();
        for (var entry : SpecialMobCompat.NATIVE_ABILITIES.entrySet()) {
            int slots = registry.nativeCount(entry.getKey());
            assertEquals(entry.getValue(), slots, "packaged mechanics.json must match the reviewed count");
            assertTrue(slots <= MechanicRegistry.MAX_ACTIVE);
        }
    }

    /** The shipped mechanics.json, mirroring the catalog loader path. */
    static MechanicRegistry packagedRegistry() {
        try (var in = SpecialMobCompatTest.class.getResourceAsStream(
                "/data/expedition_bridge/expedition_dungeons/mechanics.json")) {
            assertNotNull(in, "packaged mechanics.json");
            return MechanicRegistry.read(com.google.gson.JsonParser.parseReader(
                    new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject());
        } catch (java.io.IOException failure) {
            throw new IllegalStateException("Cannot read packaged mechanics.json", failure);
        }
    }

    @Test void roleEligibilityIsPinnedForReviewedMobs() {
        assertTrue(EncounterPolicy.reviewedRole("melee", SpecialMobCompat.SIAMESE));
        assertTrue(EncounterPolicy.reviewedRole("melee", SpecialMobCompat.PHANTOM_CREEPER));
        assertTrue(EncounterPolicy.reviewedRole("elite", SpecialMobCompat.MUTANT_ZOMBIE));
        assertTrue(EncounterPolicy.reviewedRole("elite", SpecialMobCompat.MUTANT_SKELETON));
        assertTrue(EncounterPolicy.reviewedRole("elite", SpecialMobCompat.SIAMESE), "IV premium family slot");
        assertTrue(EncounterPolicy.reviewedRole("melee", SpecialMobCompat.NIGHTMARE_STALKER));
        assertTrue(EncounterPolicy.reviewedRole("melee", SpecialMobCompat.RESTLESS_SPIRIT));
        assertTrue(EncounterPolicy.reviewedRole("elite", SpecialMobCompat.MUTANT_ENDERMAN));
        assertFalse(EncounterPolicy.reviewedRole("elite", SpecialMobCompat.NIGHTMARE_STALKER), "spirits stay melee");
        assertFalse(EncounterPolicy.reviewedRole("melee", SpecialMobCompat.MUTANT_ENDERMAN), "the enderman is elite-only");
        assertFalse(EncounterPolicy.reviewedRole("boss", SpecialMobCompat.SIAMESE));
        assertFalse(EncounterPolicy.reviewedRole("boss", SpecialMobCompat.MUTANT_ZOMBIE), "mutants are not bosses");
        assertFalse(EncounterPolicy.reviewedRole("boss", SpecialMobCompat.MUTANT_ENDERMAN));
        assertFalse(EncounterPolicy.reviewedRole("ranged", SpecialMobCompat.MUTANT_SKELETON), "volleys do not make a ranged post");
    }
}
