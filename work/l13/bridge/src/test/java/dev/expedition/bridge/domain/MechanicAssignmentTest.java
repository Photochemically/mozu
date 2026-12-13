package dev.expedition.bridge.domain;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Mechanic assignment inside the shared encounter budget: determinism, caps, conflicts, synergy. */
class MechanicAssignmentTest {
    private static final Set<String> ALL=Set.of("guard","frenzy","armor","tough","tough_rare","strong");

    private static MechanicRegistry registry() {
        return MechanicRegistry.read(com.google.gson.JsonParser.parseString("""
                {"schema":1,"none_weight":5,
                 "synergy_costs":[{"a":"strong","b":"frenzy","cost":1}],
                 "native_abilities":{"born_in_chaos_v1:skeleton_thrasher":1,"born_in_chaos_v1:zombie_bruiser":1},
                 "mechanics":{
                   "guard":{"cost":4,"weight":1,"roles":["elite"],"conflicts":["frenzy"]},
                   "frenzy":{"cost":3,"weight":2,"roles":["melee","elite"],"conflicts":["guard"]},
                   "armor":{"cost":2,"weight":3,"roles":["melee","ranged","elite"],"conflicts":["tough","tough_rare","strong"]},
                   "tough":{"cost":2,"weight":3,"roles":["melee","elite"],"conflicts":["armor","tough_rare","strong"]},
                   "tough_rare":{"cost":4,"weight":1,"roles":["melee","elite"],"conflicts":["armor","tough","strong"]},
                   "strong":{"cost":3,"weight":2,"roles":["elite"],"conflicts":["armor","tough","tough_rare"]}}}""").getAsJsonObject());
    }

    private static EncounterBudget.Config cfg(int budget,List<String> mechanics) {
        return new EncounterBudget.Config(budget,Map.of(
                "melee",new EncounterBudget.Role("melee",1,2,6,List.of("minecraft:zombie")),
                "ranged",new EncounterBudget.Role("ranged",2,2,3,List.of("minecraft:skeleton")),
                "elite",new EncounterBudget.Role("elite",4,1,2,List.of("born_in_chaos_v1:skeleton_thrasher"))),
                1,null,mechanics,5);
    }

    @Test void sameSeedAndRegistryAlwaysAssignTheSameMechanics() {
        var config=cfg(20,List.of("armor","tough","frenzy"));
        var a=EncounterBudget.select(config,20261104L,0,10,"default",registry());
        assertEquals(a,EncounterBudget.select(config,20261104L,0,10,"default",registry()));
        var seen=new HashSet<Map<String,Integer>>();
        for(long seed=1;seed<=24;seed++)seen.add(EncounterBudget.select(config,seed,0,10,"default",registry()).byMechanic());
        assertTrue(seen.size()>1,"different seeds spread across mechanic assignments");
    }

    @Test void mechanicCostsShareTheSameBudgetAsMembers() {
        var config=cfg(10,List.of("armor","tough","frenzy"));
        for(long seed=1;seed<=200;seed++) {
            var plan=EncounterBudget.select(config,seed,0,10,"default",registry());
            assertTrue(plan.usedBudget()<=plan.budget());
            int mobCost=plan.squadRoles().stream().mapToInt(r->config.role(r).cost()).sum();
            assertEquals(mobCost+plan.mechanicPoints(),plan.usedBudget()-plan.pointsDeducted());
        }
    }

    @Test void perMobCapsFollowTheRoleAndNativeAbilities() {
        var config=cfg(40,List.of("armor","tough","frenzy","strong","guard","tough_rare"));
        for(long seed=1;seed<=300;seed++) {
            var plan=EncounterBudget.select(config,seed,0,12,"default",registry());
            for(int i=0;i<plan.squad().size();i++) {
                String role=plan.squadRoles().get(i);
                String entity=plan.squad().get(i);
                int expectedCap=role.equals("elite")?2:1;
                if(entity.equals("born_in_chaos_v1:skeleton_thrasher"))expectedCap--; // native shield ability counts one
                assertTrue(plan.squadMechanics().get(i).size()<=expectedCap,
                        "member "+i+" ("+role+" "+entity+") exceeds its mechanic cap");
            }
        }
    }

    @Test void statBoostsStayMutuallyExclusiveAndGuardNeverMeetsFrenzy() {
        var config=cfg(40,List.of("armor","tough","tough_rare","strong","frenzy","guard"));
        for(long seed=1;seed<=300;seed++) {
            var plan=EncounterBudget.select(config,seed,0,12,"default",registry());
            for(var mechanics:plan.squadMechanics()) {
                long stat=mechanics.stream().filter(m->m.equals("armor")||m.equals("tough")||m.equals("tough_rare")||m.equals("strong")).count();
                assertTrue(stat<=1,"armor/tough/tough_rare/strong are mutually exclusive");
                assertFalse(mechanics.contains("guard") && mechanics.contains("frenzy"),"guard and frenzy conflict");
            }
        }
    }

    private static MechanicRegistry registryNoNatives() {
        return MechanicRegistry.read(com.google.gson.JsonParser.parseString("""
                {"schema":1,"none_weight":5,
                 "synergy_costs":[{"a":"strong","b":"frenzy","cost":1}],
                 "mechanics":{
                   "frenzy":{"cost":3,"weight":2,"roles":["melee","elite"]},
                   "strong":{"cost":3,"weight":2,"roles":["elite"]}}}""").getAsJsonObject());
    }

    @Test void synergySurchargesAreChargedOncePerPair() {
        // The pair can only co-occur on an elite with no counted native abilities; production
        // elites currently carry one, so this exercises the future-proofed surcharge directly.
        var config=new EncounterBudget.Config(30,Map.of(
                "melee",new EncounterBudget.Role("melee",1,2,6,List.of("minecraft:zombie")),
                "elite",new EncounterBudget.Role("elite",4,1,2,List.of("born_in_chaos_v1:skeleton_thrasher"))),
                1,null,List.of("frenzy","strong"),5);
        var registry=registryNoNatives();
        boolean foundSynergy=false;
        for(long seed=1;seed<=400 && !foundSynergy;seed++) {
            var plan=EncounterBudget.select(config,seed,0,12,"default",registry);
            // Recompute the exact charged points from the registry and compare with the plan total.
            int expected=0;
            for(var mechanics:plan.squadMechanics()) {
                if(mechanics.contains("frenzy") && mechanics.contains("strong"))foundSynergy=true;
                for(String m:mechanics)expected+=registry.def(m).cost();
                for(int i=0;i<mechanics.size();i++)for(int j=i+1;j<mechanics.size();j++)
                    expected+=registry.synergyCost(mechanics.get(i),mechanics.get(j));
            }
            assertEquals(expected,plan.mechanicPoints(),"charged mechanic points always match the registry");
        }
        assertTrue(foundSynergy,"the sweep must hit the synergy pair at least once");
    }

    @Test void noneWeightKeepsZeroMechanicMobsCommonAndBudgetShortfallsDropMechanics() {
        var config=cfg(9,List.of("armor","tough"));
        int zeros=0,assignments=0;
        for(long seed=1;seed<=200;seed++) {
            var plan=EncounterBudget.select(config,seed,0,10,"default",registry());
            for(var mechanics:plan.squadMechanics()) {
                assignments++;
                if(mechanics.isEmpty())zeros++;
                assertTrue(mechanics.size()<=1);
            }
        }
        assertTrue(zeros>0 && zeros<assignments,"both plain and mechanic mobs appear");
        // A budget that only affords the cheapest mob cannot also buy mechanics.
        var tight=new EncounterBudget.Config(1,Map.of("melee",
                new EncounterBudget.Role("melee",1,1,6,List.of("minecraft:zombie"))),1,null,List.of("armor"),5);
        var plan=EncounterBudget.select(tight,7,0,10,"default",registry());
        assertEquals(1,plan.squad().size());
        assertTrue(plan.squadMechanics().get(0).isEmpty(),"one point buys the mob, no mechanic");
    }

    @Test void bossTiersNeverAssignMechanicsInTheFirstBatch() {
        var boss=new EncounterBudget.Config(14,Map.of("boss",
                new EncounterBudget.Role("boss",12,1,1,List.of(BossEncounter.CALLER))),1,null,ALL.stream().sorted().toList(),5);
        var plan=EncounterBudget.select(boss,42,0,4,"default",registry());
        assertEquals(List.of(BossEncounter.CALLER),plan.squad());
        assertTrue(plan.squadMechanics().get(0).isEmpty(),
                "the staged caller carries two counted native abilities, leaving no mechanic slots");
    }
}
