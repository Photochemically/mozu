package dev.expedition.bridge.diagnostics;

import dev.expedition.bridge.domain.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Frozen acceptance gates for the second mechanic batch: symbiosis pairing and adaptation. */
class SymbiosisAdaptationGateTest {
    private static AcceptanceFixtures.Fixture gate(String id) {
        return AcceptanceFixtures.all().stream().filter(f->f.id().equals(id)).findFirst().orElseThrow();
    }
    private static EncounterBudget.Config config(String id) {
        var choice=gate(id).choice();
        return choice.content().encounterBudget().get(choice.tier());
    }
    private static EncounterBudget.Plan draw(String id,long seed) {
        var choice=gate(id).choice();
        return EncounterBudget.select(config(id),seed,0,10,
                EncounterBudget.environmentKey(choice.content()),choice.snapshot());
    }

    @Test void symbiosisGateFreezesOnePaidPairAndTwoPlainZombies() {
        var plan=draw("camp_symbiosis_iii",20260000L);
        assertEquals(List.of(List.of("symbiosis"),List.of("symbiosis"),List.of(),List.of(),List.of()),
                plan.squadMechanics());
        assertEquals(List.of(1,0,-1,-1,-1),plan.symbionts(),"members 0 and 1 share one link");
        assertEquals(List.of(3,3,0,0,0),plan.memberFees(),"each side pays its own mechanic cost");
        assertEquals(6,plan.mechanicPoints(),"the pair costs 2x3 points");
        assertEquals(11,plan.usedBudget());
        assertEquals(14,plan.budget());
    }

    @Test void adaptationGateFreezesThreeAdaptedZombies() {
        var plan=draw("camp_adaptation_iii",20260000L);
        assertEquals(5,plan.squad().size());
        assertEquals(List.of(List.of("adaptation"),List.of(),List.of("adaptation"),List.of(),List.of("adaptation")),
                plan.squadMechanics());
        assertEquals(List.of(2,0,2,0,2),plan.memberFees());
        assertEquals(6,plan.mechanicPoints());
        assertEquals(11,plan.usedBudget());
        assertEquals(12,plan.budget());
    }

    @Test void unpairedSymbiontsLoseTheMechanicAndItsCost() {
        var cfg=config("camp_symbiosis_iii");
        var registry=gate("camp_symbiosis_iii").choice().snapshot();
        var plan=EncounterBudget.select(cfg,20260000L,0,10,"default",registry);
        // Placement with nobody in range drops both sides and refunds the full pair price.
        var separated=plan.placed(cfg,plan.squad().size(),(a,b)->true,(a,b)->false);
        assertTrue(separated.squadMechanics().stream().allMatch(List::isEmpty));
        assertTrue(separated.symbionts().stream().allMatch(i->i<0));
        assertEquals(0,separated.mechanicPoints());
        assertEquals(5,separated.usedBudget(),"only the five plain zombies remain billed");
        assertFalse(separated.byMechanic().containsKey("symbiosis"));
    }

    @Test void oddSymbiosisDrawsDropTheUnpairedSurplusDeterministically() {
        // Budget 22 leaves room for three symbiosis members (3x4=12) plus fillers; the third
        // holder cannot form a pair and must refund. Scan deterministically for such a seed.
        var cfg=new EncounterBudget.Config(22,Map.of(
                "melee",new EncounterBudget.Role("melee",1,2,8,List.of("minecraft:zombie"))),
                1,null,List.of("symbiosis"),1);
        var registry=gate("camp_symbiosis_iii").choice().snapshot();
        var plan=java.util.stream.LongStream.range(0,4000)
                .mapToObj(seed->EncounterBudget.select(cfg,seed,0,10,"default",registry))
                .filter(p->Collections.frequency(p.symbionts(),-1)==p.symbionts().size()-2
                        && p.byMechanic().getOrDefault("symbiosis",0)==2)
                .findFirst().orElseThrow();
        assertEquals(2,plan.byMechanic().get("symbiosis"));
        assertEquals(2,plan.squadMechanics().stream().filter(m->m.contains("symbiosis")).count());
        assertEquals(6,plan.mechanicPoints(),"the surviving pair still pays 2x3");
        int pairs=0;
        for(int i=0;i<plan.symbionts().size();i++)if(plan.symbionts().get(i)>i)pairs++;
        assertEquals(1,pairs);
    }

    @Test void symbiosisAndGuardNeverShareAMember() {
        // One elite (bruiser, native 1) can carry at most one assigned mechanic, and the registry
        // marks symbiosis and guard as conflicting. Across seeds no member may hold both, be a
        // symbiont and a guardian, or be a symbiont and a guarded ally at the same time.
        var cfg=new EncounterBudget.Config(20,Map.of(
                "elite",new EncounterBudget.Role("elite",3,1,2,List.of("born_in_chaos_v1:zombie_bruiser")),
                "melee",new EncounterBudget.Role("melee",1,2,6,List.of("minecraft:zombie"))),
                1,"elite",List.of("guard","symbiosis"),1);
        var registry=gate("camp_symbiosis_iii").choice().snapshot();
        assertTrue(registry.conflicts("symbiosis","guard"));
        assertTrue(registry.conflicts("guard","symbiosis"));
        for(long seed=0;seed<2000;seed++) {
            var plan=EncounterBudget.select(cfg,seed,0,10,"default",registry);
            for(int i=0;i<plan.squad().size();i++) {
                var ids=plan.squadMechanics().get(i);
                assertFalse(ids.contains("guard")&&ids.contains("symbiosis"),"seed "+seed+" member "+i);
                assertFalse(ids.contains("symbiosis")&&plan.guards().get(i)>=0,
                        "a guarded ally cannot also share: seed "+seed);
                if(ids.contains("symbiosis")) {
                    int partner=plan.symbionts().get(i);
                    assertTrue(partner>=0 && partner!=i && plan.symbionts().get(partner)==i,
                            "links are mutual: seed "+seed);
                }
            }
        }
    }

    @Test void customPackCannotGrantGuardToSymbionts() {
        var custom=json();
        custom.getAsJsonObject("mechanics").getAsJsonObject("symbiosis").add("conflicts",new com.google.gson.JsonArray());
        var registry=MechanicRegistry.read(custom);
        assertTrue(registry.conflicts("symbiosis","guard"));
        assertTrue(registry.conflicts("guard","symbiosis"));
        var cfg=new EncounterBudget.Config(35,Map.of(
                "elite",new EncounterBudget.Role("elite",3,1,2,List.of("born_in_chaos_v1:zombie_bruiser")),
                "melee",new EncounterBudget.Role("melee",1,2,6,List.of("minecraft:zombie"))),
                1,"elite",List.of("guard","symbiosis"),1);
        for(int seed=0;seed<2000;seed++) {
            var plan=EncounterBudget.select(cfg,seed,0,10,"default",registry);
            assertTrue(plan.usedBudget()<=35);
            for(int i=0;i<plan.squad().size();i++) {
                var ids=plan.squadMechanics().get(i);
                int links=plan.guards().get(i)<0?0:1;
                assertTrue(registry.nativeCount(plan.squad().get(i))+ids.size()+links<=2);
                if(ids.contains("symbiosis"))assertTrue(links==0 && !ids.contains("guard"));
            }
        }
    }

    @Test void pinnedParametersArePartOfSnapshotIdentity() {
        var original=MechanicRegistry.read(json());
        var copy=MechanicRegistry.read(original.snapshot());
        assertEquals(original,copy);
        assertEquals(original.hashCode(),copy.hashCode());
        for(var pair:Map.of("adaptation_cap",0.75,"adaptation_step",0.07,"adaptation_decay_seconds",20).entrySet()) {
            var modified=original.snapshot();modified.addProperty(pair.getKey(),pair.getValue());
            assertNotEquals(original,MechanicRegistry.read(modified));
        }
    }

    @Test void adaptationParametersLoadFromTheRegistryAndRejectInvalidValues() {
        var registry=gate("camp_adaptation_iii").choice().snapshot();
        assertEquals(0.35,registry.adaptationCap());
        assertEquals(0.05,registry.adaptationStep());
        assertEquals(30,registry.adaptationDecaySeconds());
        var badCap=json();badCap.addProperty("adaptation_cap",1.0);
        assertThrows(IllegalArgumentException.class,()->MechanicRegistry.read(badCap),"cap below 1");
        var badStep=json();badStep.addProperty("adaptation_step",0.9);
        assertThrows(IllegalArgumentException.class,()->MechanicRegistry.read(badStep),"step above cap");
        var badDecay=json();badDecay.addProperty("adaptation_decay_seconds",0);
        assertThrows(IllegalArgumentException.class,()->MechanicRegistry.read(badDecay),"positive decay");
    }

    private static com.google.gson.JsonObject json() {
        try(var in=SymbiosisAdaptationGateTest.class.getResourceAsStream(
                "/data/expedition_bridge/expedition_dungeons/mechanics.json")) {
            return com.google.gson.JsonParser.parseReader(
                    new java.io.InputStreamReader(Objects.requireNonNull(in),java.nio.charset.StandardCharsets.UTF_8))
                    .getAsJsonObject();
        } catch(java.io.IOException failure) {
            throw new IllegalStateException("Cannot read fixture mechanics",failure);
        }
    }
}
