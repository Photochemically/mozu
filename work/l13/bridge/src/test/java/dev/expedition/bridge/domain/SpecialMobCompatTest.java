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

    @Test void specialMobSetIsExactlyTheFourRoots() {
        assertTrue(SpecialMobCompat.isSpecialMob(SpecialMobCompat.SIAMESE));
        assertTrue(SpecialMobCompat.isSpecialMob(SpecialMobCompat.PHANTOM_CREEPER));
        assertTrue(SpecialMobCompat.isSpecialMob(SpecialMobCompat.MUTANT_ZOMBIE));
        assertTrue(SpecialMobCompat.isSpecialMob(SpecialMobCompat.MUTANT_SKELETON));
        assertFalse(SpecialMobCompat.isSpecialMob("born_in_chaos_v1:siamese_skeletonsleft"), "children are not roots");
        assertFalse(SpecialMobCompat.isSpecialMob("minecraft:zombie"));
        assertFalse(SpecialMobCompat.isSpecialMob("mutantmonsters:mutant_enderman"), "P2 stays out of the P1 set");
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
        for (var entry : SpecialMobCompat.NATIVE_ABILITIES.entrySet()) {
            int floor = MechanicRegistry.EMPTY.nativeCount(entry.getKey());
            assertTrue(floor >= entry.getValue(),
                    "mechanic registry floor must never undercut the reviewed native count: " + entry.getKey());
        }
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

    @Test void roleEligibilityIsPinnedForP1Mobs() {
        assertTrue(EncounterPolicy.reviewedRole("melee", SpecialMobCompat.SIAMESE));
        assertTrue(EncounterPolicy.reviewedRole("melee", SpecialMobCompat.PHANTOM_CREEPER));
        assertTrue(EncounterPolicy.reviewedRole("elite", SpecialMobCompat.MUTANT_ZOMBIE));
        assertTrue(EncounterPolicy.reviewedRole("elite", SpecialMobCompat.MUTANT_SKELETON));
        assertTrue(EncounterPolicy.reviewedRole("elite", SpecialMobCompat.SIAMESE), "IV premium family slot");
        assertFalse(EncounterPolicy.reviewedRole("boss", SpecialMobCompat.SIAMESE));
        assertFalse(EncounterPolicy.reviewedRole("boss", SpecialMobCompat.MUTANT_ZOMBIE), "mutants are not bosses");
        assertFalse(EncounterPolicy.reviewedRole("ranged", SpecialMobCompat.MUTANT_SKELETON), "volleys do not make a ranged post");
    }
}
