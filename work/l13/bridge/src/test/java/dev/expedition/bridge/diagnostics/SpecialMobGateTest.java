package dev.expedition.bridge.diagnostics;

import dev.expedition.bridge.domain.EncounterBudget;
import dev.expedition.bridge.domain.MechanicRegistry;
import dev.expedition.bridge.domain.SpecialMobCompat;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import java.nio.file.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The four P1 special-mob acceptance gates (SPECIAL_MOB_COMPAT.md): frozen rosters, pinned
 * seeds, native-ability slots and the IV reinforcement reserve. These gates stay engineering
 * cases; the production catalogs keep their current rosters until runtime acceptance.
 */
class SpecialMobGateTest {
    private static AcceptanceFixtures.Fixture fixture(String id) {
        var gates = AcceptanceFixtures.all().stream().filter(f -> f.id().equals(id)).toList();
        assertEquals(1, gates.size(), id);
        return gates.get(0);
    }

    private static EncounterBudget.Config config(String id) {
        var choice = fixture(id).choice();
        return EncounterBudget.configFor(choice.content(), choice.tier());
    }

    private static MechanicRegistry productionRegistry() {
        try {
            return MechanicRegistry.read(JsonParser.parseString(Files.readString(
                    Path.of("src/main/resources/data/expedition_bridge/expedition_dungeons/mechanics.json"))).getAsJsonObject());
        } catch (java.io.IOException failure) {
            throw new IllegalStateException("Missing production mechanic registry", failure);
        }
    }

    @Test void fourP1GatesPinTheirBudgetsSeedsAndTiers() {
        assertEquals(Map.of("camp_siamese_iii", 3, "camp_phantom_iii", 3,
                "camp_mutant_zombie_iv", 4, "camp_mutant_skeleton_iv", 4),
                Map.of("camp_siamese_iii", fixture("camp_siamese_iii").choice().tier(),
                        "camp_phantom_iii", fixture("camp_phantom_iii").choice().tier(),
                        "camp_mutant_zombie_iv", fixture("camp_mutant_zombie_iv").choice().tier(),
                        "camp_mutant_skeleton_iv", fixture("camp_mutant_skeleton_iv").choice().tier()));
        assertEquals(20261001L, fixture("camp_siamese_iii").defaultSeed());
        assertEquals(20261002L, fixture("camp_phantom_iii").defaultSeed());
        assertEquals(20261003L, fixture("camp_mutant_zombie_iv").defaultSeed());
        assertEquals(20261004L, fixture("camp_mutant_skeleton_iv").defaultSeed());
        assertEquals(12, config("camp_siamese_iii").budget());
        assertEquals(12, config("camp_phantom_iii").budget());
        assertEquals(15, config("camp_mutant_zombie_iv").budget());
        assertEquals(15, config("camp_mutant_skeleton_iv").budget());
        assertEquals(0, config("camp_siamese_iii").reinforcementWaves(), "III has no reinforcements");
        assertEquals(1, config("camp_mutant_zombie_iv").reinforcementWaves(), "IV keeps one wave");
        assertEquals(1, config("camp_mutant_skeleton_iv").reinforcementWaves(), "IV keeps one wave");
    }

    @Test void siameseAndPhantomDrawAsFamilyMeleeWithinBudget() {
        var registry = productionRegistry();
        for (var id : List.of("camp_siamese_iii", "camp_phantom_iii")) {
            var cfg = config(id);
            var gate = fixture(id);
            for (int retained = 0; retained <= 4; retained++) {
                var plan = EncounterBudget.select(cfg, gate.defaultSeed(), retained, 10, "default", registry);
                assertTrue(plan.usedBudget() <= cfg.budget(), id + " exceeds budget");
                assertEquals(retained, plan.pointsDeducted());
                for (int i = 0; i < plan.squad().size(); i++) {
                    var entity = plan.squad().get(i);
                    if (SpecialMobCompat.SIAMESE.equals(entity) || SpecialMobCompat.PHANTOM_CREEPER.equals(entity)) {
                        assertEquals("melee", plan.squadRoles().get(i));
                        assertEquals(1, registry.nativeCount(entity), "split/copy is one counted native ability");
                        assertTrue(plan.squadMechanics().get(i).isEmpty(),
                                "native slot consumes the ordinary member's single mechanic slot");
                    }
                }
            }
        }
    }

    @Test void mutantElitesReserveBothSlotsAndNoMechanicCanStack() {
        var registry = productionRegistry();
        for (var id : List.of("camp_mutant_zombie_iv", "camp_mutant_skeleton_iv")) {
            var cfg = config(id);
            var gate = fixture(id);
            var plan = EncounterBudget.select(cfg, gate.defaultSeed(), 0, 10, "default", registry);
            assertTrue(plan.squad().contains(id.equals("camp_mutant_zombie_iv")
                    ? SpecialMobCompat.MUTANT_ZOMBIE : SpecialMobCompat.MUTANT_SKELETON),
                    id + " must include its mutant elite under the lead role");
            assertEquals("elite", plan.squadRoles().get(0), "the mutant leads the squad");
            for (int i = 0; i < plan.squad().size(); i++) {
                if (SpecialMobCompat.MUTANT_ZOMBIE.equals(plan.squad().get(i))
                        || SpecialMobCompat.MUTANT_SKELETON.equals(plan.squad().get(i))) {
                    assertEquals(2, registry.nativeCount(plan.squad().get(i)));
                    assertTrue(plan.squadMechanics().get(i).isEmpty(),
                            "two native abilities leave no paid mechanic slot");
                    assertFalse(plan.guards().contains(i), "a full-slot mutant can never be guarded");
                } else {
                    assertTrue(plan.guards().get(i) < 0, "plain members of this frozen gate carry no guard");
                }
            }
        }
    }

    @Test void mutantFamiliesRaiseCappedResurrectionsOnly() {
        assertEquals(SpecialMobCompat.MUTANT_ZOMBIE_RESURRECTION_CAP,
                SpecialMobCompat.familySummonCap(SpecialMobCompat.MUTANT_ZOMBIE));
        assertEquals(0, SpecialMobCompat.familySummonCap(SpecialMobCompat.MUTANT_SKELETON),
                "skeleton body parts are cosmetic entities, not capped summons");
    }
}
