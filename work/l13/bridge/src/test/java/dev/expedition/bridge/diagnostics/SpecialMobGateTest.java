package dev.expedition.bridge.diagnostics;

import dev.expedition.bridge.domain.EncounterBudget;
import dev.expedition.bridge.domain.EncounterScale;
import dev.expedition.bridge.content.DungeonSpecJson;
import dev.expedition.bridge.domain.MechanicRegistry;
import dev.expedition.bridge.domain.SpecialMobCompat;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import java.nio.file.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The six P1 special-mob acceptance gates (SPECIAL_MOB_COMPAT.md): frozen rosters, pinned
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

    @Test void originalGatesPinTheirBudgetsSeedsAndTiers() {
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
        assertEquals(17, config("camp_mutant_zombie_iv").budget());
        assertEquals(18, config("camp_mutant_skeleton_iv").budget());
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
                    assertEquals(-1,plan.guards().get(i), "a full-slot mutant can never be guarded");
                } else {
                    assertTrue(plan.guards().get(i) < 0, "plain members of this frozen gate carry no guard");
                }
            }
        }
    }

    @Test void eliteSplitControlsPayArmorAndCarryAWave() {
        for(String id:List.of("camp_siamese_iv","camp_phantom_iv")) {
            var f=fixture(id);
            var cfg=config(id);
            assertEquals(1,cfg.reinforcementWaves());
            assertEquals(4,f.choice().tier());
            assertNotNull(f.choice().snapshot());
            var plan=EncounterBudget.select(cfg,f.defaultSeed(),0,10,"default",f.choice().snapshot());
            assertTrue(SpecialMobCompat.isFamilyRoot(plan.squad().get(0)));
            assertEquals(List.of("armor"),plan.squadMechanics().get(0),id);
            assertEquals(2,plan.memberFees().get(0));
            assertEquals(1,plan.registry().nativeCount(plan.squad().get(0)));
            assertEquals(-1,plan.guards().get(0));
            assertTrue(plan.usedBudget()+3<=cfg.battlePoints());
        }
    }

    @Test void p2GatesPinTheirBudgetsSeedsAndTiers() {
        assertEquals(Map.of("camp_nightmare_iii",3,"camp_spirit_iii",3,"camp_mutant_enderman_iv",4),
                Map.of("camp_nightmare_iii",fixture("camp_nightmare_iii").choice().tier(),
                        "camp_spirit_iii",fixture("camp_spirit_iii").choice().tier(),
                        "camp_mutant_enderman_iv",fixture("camp_mutant_enderman_iv").choice().tier()));
        assertEquals(20261011L,fixture("camp_nightmare_iii").defaultSeed());
        assertEquals(20261012L,fixture("camp_spirit_iii").defaultSeed());
        assertEquals(20261013L,fixture("camp_mutant_enderman_iv").defaultSeed());
        assertEquals(12,config("camp_nightmare_iii").budget());
        assertEquals(12,config("camp_spirit_iii").budget());
        assertEquals(17,config("camp_mutant_enderman_iv").budget());
        assertEquals(0,config("camp_nightmare_iii").reinforcementWaves(),"III has no reinforcements");
        assertEquals(1,config("camp_mutant_enderman_iv").reinforcementWaves(),"IV keeps one wave");
    }

    @Test void p2SpiritsDrawAsDaylightVanishMeleeWithinBudget() {
        var registry=productionRegistry();
        for(var id:List.of("camp_nightmare_iii","camp_spirit_iii")) {
            var cfg=config(id);
            var gate=fixture(id);
            for(int retained=0;retained<=4;retained++) {
                var plan=EncounterBudget.select(cfg,gate.defaultSeed(),retained,10,"default",registry);
                assertTrue(plan.usedBudget()<=cfg.budget(),id+" exceeds budget");
                assertEquals(retained,plan.pointsDeducted());
                for(int i=0;i<plan.squad().size();i++) {
                    var entity=plan.squad().get(i);
                    if(SpecialMobCompat.NIGHTMARE_STALKER.equals(entity)||SpecialMobCompat.RESTLESS_SPIRIT.equals(entity)) {
                        assertEquals("melee",plan.squadRoles().get(i));
                        assertEquals(1,registry.nativeCount(entity),"daylight vanish is one counted native ability");
                        assertTrue(plan.squadMechanics().get(i).isEmpty(),
                                "the native slot consumes the ordinary member's single mechanic slot");
                    }
                }
            }
        }
    }

    @Test void mutantEndermanLeadsWithBothSlotsReservedAndNoPaidMechanics() {
        var registry=productionRegistry();
        var cfg=config("camp_mutant_enderman_iv");
        var gate=fixture("camp_mutant_enderman_iv");
        var plan=EncounterBudget.select(cfg,gate.defaultSeed(),0,10,"default",registry);
        assertTrue(plan.squad().contains(SpecialMobCompat.MUTANT_ENDERMAN),"the enderman must lead");
        assertEquals("elite",plan.squadRoles().get(0),"the enderman leads the squad");
        for(int i=0;i<plan.squad().size();i++) {
            if(SpecialMobCompat.MUTANT_ENDERMAN.equals(plan.squad().get(i))) {
                assertEquals(2,registry.nativeCount(plan.squad().get(i)),"teleport mobility and clones fill both slots");
                assertTrue(plan.squadMechanics().get(i).isEmpty(),"no paid mechanic can stack");
                assertEquals(-1,plan.guards().get(i),"a full-slot enderman can never be guarded");
            }
        }
        assertTrue(plan.usedBudget()<=cfg.budget());
        assertEquals(SpecialMobCompat.MUTANT_ENDERMAN_CLONE_CAP,
                SpecialMobCompat.familySummonCap(SpecialMobCompat.MUTANT_ENDERMAN));
    }

    @Test void twoEndermenInAPaidPoolStayIndependentAndSaturated() {
        var gate=fixture("camp_mutant_pair_iv");
        var cfg=config(gate.id());
        assertEquals(20261014L,gate.defaultSeed());
        assertEquals(0,cfg.reservePoints());
        assertEquals(List.of("armor","guard"),cfg.mechanics());
        var plan=EncounterBudget.select(cfg,gate.defaultSeed(),0,10,"default",gate.choice().snapshot());
        assertEquals(2,Collections.frequency(plan.squad(),SpecialMobCompat.MUTANT_ENDERMAN));
        assertEquals(2,Collections.frequency(plan.squad(),"minecraft:zombie"));
        int paid=0;
        for(int i=0;i<plan.squad().size();i++) {
            if(SpecialMobCompat.MUTANT_ENDERMAN.equals(plan.squad().get(i))) {
                assertTrue(plan.squadMechanics().get(i).isEmpty());
                assertEquals(0,plan.memberFees().get(i));
                assertEquals(-1,plan.guards().get(i));
            } else if(plan.squadMechanics().get(i).contains("armor")) {
                assertEquals(2,plan.memberFees().get(i));
                paid++;
            }
        }
        assertTrue(paid>0,"positive control for paid mechanics");
        assertEquals(20+2*paid,plan.usedBudget());
        assertTrue(plan.usedBudget()<=24);
    }

    @Test void gatesPassTheSameTierAndCatalogChecksAsFreshContent() {
        int checked=0;
        for(var f:AcceptanceFixtures.all()) {
            var c=f.choice();
            if(c==null)continue;
            var cfg=config(f.id());
            if(cfg==null || !SpecialMobCompat.in(cfg))continue;
            EncounterScale.validatePool(c.tier(),cfg);
            var json=DungeonSpecJson.write(c.content());
            DungeonSpecJson.read(c.content().id(),json);
            if(c.tier()==3) {
                var tiers=json.getAsJsonObject("encounter_budget");
                tiers.add("2",tiers.remove("3"));
                assertThrows(IllegalArgumentException.class,()->DungeonSpecJson.read(c.content().id(),json));
            }
            checked++;
        }
        assertEquals(16,checked);
    }

    @Test void rejectDiscountsBeforeBothSelectionAndTierValidation() {
        for(String id:SpecialMobCompat.NATIVE_ABILITIES.keySet()) {
            for(String role:SpecialMobCompat.isFamilyRoot(id)?List.of("elite","melee"):List.of("elite")) {
                int floor=SpecialMobCompat.minimumCost(role,id);
                for(int price:List.of(1,floor-1)) {
                    var cfg=new EncounterBudget.Config(price,Map.of(role,
                            new EncounterBudget.Role(role,price,1,1,List.of(id))));
                    assertThrows(IllegalArgumentException.class,()->EncounterScale.validatePool(4,cfg));
                    assertThrows(IllegalArgumentException.class,()->EncounterBudget.select(cfg,1,0,1));
                }
            }
        }
    }

    @Test void crossCheckPaidRolesAndSupportLinksOverManySeeds() {
        var registry=productionRegistry();
        for(String id:List.of("camp_siamese_iv","camp_phantom_iv","camp_mutant_skeleton_iv","camp_mutant_zombie_iv","camp_mutant_enderman_iv")) {
            var original=config(id);
            var roles=new HashMap<>(original.roles());
            var elite=roles.get("elite");
            roles.put("elite",new EncounterBudget.Role("elite",elite.cost(),5,2,List.of(
                    elite.entities().get(0),"born_in_chaos_v1:zombie_bruiser")));
            var cfg=new EncounterBudget.Config(32,roles,1,"elite",List.of(
                    "guard","symbiosis","adaptation","armor","tough","frenzy","strong"),1,0,1);
            boolean sawSpecial=false, sawGuard=false;
            for(long seed=0;seed<128;seed++) {
                var plan=EncounterBudget.select(cfg,seed,0,10,"default",registry);
                assertTrue(plan.usedBudget()<=32);
                for(int i=0;i<plan.squad().size();i++) {
                    var mob=plan.squad().get(i);
                    var assigned=plan.squadMechanics().get(i);
                    if(assigned.contains("guard"))sawGuard=true;
                    if(!SpecialMobCompat.isSpecialMob(mob))continue;
                    sawSpecial=true;
                    assertTrue(assigned.stream().allMatch(SpecialMobCompat::transferable));
                    assertTrue(registry.nativeCount(mob)+assigned.size()+(plan.guards().get(i)>=0?1:0)<=2);
                }
            }
            assertTrue(sawSpecial && sawGuard,id);
        }
    }

    @Test void mutantFamiliesRaiseCappedResurrectionsOnly() {
        assertEquals(SpecialMobCompat.MUTANT_ZOMBIE_RESURRECTION_CAP,
                SpecialMobCompat.familySummonCap(SpecialMobCompat.MUTANT_ZOMBIE));
        assertEquals(0, SpecialMobCompat.familySummonCap(SpecialMobCompat.MUTANT_SKELETON),
                "skeleton body parts are hazards, not capped summons");
        assertEquals(SpecialMobCompat.MUTANT_CREEPER_MINION_CAP,
                SpecialMobCompat.familySummonCap(SpecialMobCompat.MUTANT_CREEPER),
                "combat minions join the family ledger under the per-root cap");
    }

    @Test void p3GatesPinTheirBudgetsSeedsAndTiers() {
        assertEquals(Map.of("camp_demoman_iii",3,"camp_firelight_iii",3,
                        "camp_demoman_iv",4,"camp_firelight_iv",4,
                        "camp_mutant_creeper_iv",4,"camp_mutant_creeper_pair_iv",4),
                Map.of("camp_demoman_iii",fixture("camp_demoman_iii").choice().tier(),
                        "camp_firelight_iii",fixture("camp_firelight_iii").choice().tier(),
                        "camp_demoman_iv",fixture("camp_demoman_iv").choice().tier(),
                        "camp_firelight_iv",fixture("camp_firelight_iv").choice().tier(),
                        "camp_mutant_creeper_iv",fixture("camp_mutant_creeper_iv").choice().tier(),
                        "camp_mutant_creeper_pair_iv",fixture("camp_mutant_creeper_pair_iv").choice().tier()));
        assertEquals(20261021L,fixture("camp_demoman_iii").defaultSeed());
        assertEquals(20261022L,fixture("camp_demoman_iv").defaultSeed());
        assertEquals(20261023L,fixture("camp_firelight_iii").defaultSeed());
        assertTrue(fixture("camp_firelight_iii").purpose().contains("点燃未格挡的受击者"));
        assertEquals(20261024L,fixture("camp_firelight_iv").defaultSeed());
        assertEquals(20261025L,fixture("camp_mutant_creeper_iv").defaultSeed());
        assertEquals(20261026L,fixture("camp_mutant_creeper_pair_iv").defaultSeed());
        assertEquals(12,config("camp_demoman_iii").budget());
        assertEquals(12,config("camp_firelight_iii").budget());
        assertEquals(17,config("camp_mutant_creeper_iv").budget());
        assertEquals(24,config("camp_mutant_creeper_pair_iv").budget());
        assertEquals(0,config("camp_demoman_iii").reinforcementWaves(),"III has no reinforcements");
        assertEquals(1,config("camp_mutant_creeper_iv").reinforcementWaves(),"IV keeps one wave");
    }

    @Test void demomanAndFirelightDrawAsThreePointMeleeWithinBudget() {
        var registry=productionRegistry();
        for(var id:List.of("camp_demoman_iii","camp_firelight_iii")) {
            var cfg=config(id);
            var gate=fixture(id);
            for(int retained=0;retained<=4;retained++) {
                var plan=EncounterBudget.select(cfg,gate.defaultSeed(),retained,10,"default",registry);
                assertTrue(plan.usedBudget()<=cfg.budget(),id+" exceeds budget");
                assertEquals(retained,plan.pointsDeducted());
                for(int i=0;i<plan.squad().size();i++) {
                    var entity=plan.squad().get(i);
                    if(SpecialMobCompat.SKELETON_DEMOMAN.equals(entity)||SpecialMobCompat.FIRELIGHT.equals(entity)) {
                        assertEquals("melee",plan.squadRoles().get(i));
                        assertEquals(1,registry.nativeCount(entity),"detonation/death fire is one counted native ability");
                        assertTrue(plan.squadMechanics().get(i).isEmpty(),
                                "the native slot consumes the ordinary member's single mechanic slot");
                    }
                }
            }
        }
    }

    @Test void mutantCreeperLeadsWithBothSlotsReservedAndNoPaidMechanics() {
        var registry=productionRegistry();
        var cfg=config("camp_mutant_creeper_iv");
        var gate=fixture("camp_mutant_creeper_iv");
        var plan=EncounterBudget.select(cfg,gate.defaultSeed(),0,10,"default",registry);
        assertTrue(plan.squad().contains(SpecialMobCompat.MUTANT_CREEPER),"the creeper must lead");
        assertEquals("elite",plan.squadRoles().get(0),"the creeper leads the squad");
        for(int i=0;i<plan.squad().size();i++) {
            if(SpecialMobCompat.MUTANT_CREEPER.equals(plan.squad().get(i))) {
                assertEquals(2,registry.nativeCount(plan.squad().get(i)),
                        "jump/death explosions and minion spawning fill both slots");
                assertTrue(plan.squadMechanics().get(i).isEmpty(),"no paid mechanic can stack");
                assertEquals(-1,plan.guards().get(i),"a full-slot creeper can never be guarded");
            }
        }
        assertTrue(plan.usedBudget()<=cfg.budget());
        assertEquals(9,SpecialMobCompat.minimumCost("elite",SpecialMobCompat.MUTANT_CREEPER));
    }

    @Test void twoCreepersInAPaidPoolStayIndependentAndSaturated() {
        var gate=fixture("camp_mutant_creeper_pair_iv");
        var cfg=config(gate.id());
        assertEquals(20261026L,gate.defaultSeed());
        assertEquals(0,cfg.reservePoints());
        assertEquals(List.of("armor","guard"),cfg.mechanics());
        var plan=EncounterBudget.select(cfg,gate.defaultSeed(),0,10,"default",gate.choice().snapshot());
        assertEquals(2,Collections.frequency(plan.squad(),SpecialMobCompat.MUTANT_CREEPER));
        assertEquals(2,Collections.frequency(plan.squad(),"minecraft:zombie"));
        int paid=0;
        for(int i=0;i<plan.squad().size();i++) {
            if(SpecialMobCompat.MUTANT_CREEPER.equals(plan.squad().get(i))) {
                assertTrue(plan.squadMechanics().get(i).isEmpty());
                assertEquals(0,plan.memberFees().get(i));
                assertEquals(-1,plan.guards().get(i));
            } else if(plan.squadMechanics().get(i).contains("armor")) {
                assertEquals(2,plan.memberFees().get(i));
                paid++;
            }
        }
        assertTrue(paid>0,"positive control for paid mechanics");
        assertEquals(20+2*paid,plan.usedBudget());
        assertTrue(plan.usedBudget()<=24);
    }

    @Test void p3TierThreeAdmissionStaysReviewed() {
        assertTrue(SpecialMobCompat.isReviewedTierThree(SpecialMobCompat.SKELETON_DEMOMAN));
        assertTrue(SpecialMobCompat.isReviewedTierThree(SpecialMobCompat.FIRELIGHT));
        assertTrue(SpecialMobCompat.isReviewedTierThree(SpecialMobCompat.SIAMESE));
        assertTrue(SpecialMobCompat.isReviewedTierThree(SpecialMobCompat.NIGHTMARE_STALKER));
        assertFalse(SpecialMobCompat.isReviewedTierThree(SpecialMobCompat.MUTANT_CREEPER),
                "the mutant creeper stays elite-only");
        assertFalse(SpecialMobCompat.isReviewedTierThree("born_in_chaos_v1:zombie_bruiser"),
                "unreviewed III admission stays rejected");
        EncounterScale.validatePool(3,config("camp_demoman_iii"));
        EncounterScale.validatePool(3,config("camp_firelight_iii"));
    }
}
