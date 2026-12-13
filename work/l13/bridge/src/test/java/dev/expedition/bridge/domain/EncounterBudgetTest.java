package dev.expedition.bridge.domain;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Point-budget squad selection for the B3 follow-up pool (FORMAL_TIERS.md). */
class EncounterBudgetTest {
    private static EncounterBudget.Config sample() {
        var roles=new LinkedHashMap<String,EncounterBudget.Role>();
        roles.put("melee",new EncounterBudget.Role("melee",1,3,6,List.of("minecraft:zombie")));
        roles.put("ranged",new EncounterBudget.Role("ranged",2,2,2,List.of("minecraft:skeleton")));
        return new EncounterBudget.Config(10,roles);
    }

    private static DungeonSpec budgetSpec(Map<Integer,List<String>> encounters,
                                          Map<Integer,List<String>> replacements,
                                          Map<Integer,EncounterBudget.Config> budgets) {
        return new DungeonSpec("test:camp",DungeonSpec.Provider.WDA,"dungeons_arise:merchant_campsite",
                Set.of(1,2,3,4,5),10,new DungeonSpec.Environment(96,8,6,16,IslandPlan.Surface.GRASS),2,
                List.of(),encounters,replacements,budgets);
    }

    @Test void sameSeedAndInputsSelectTheIdenticalSquad() {
        var plan=EncounterBudget.select(sample(),20261104L,0,10);
        assertEquals(plan,EncounterBudget.select(sample(),20261104L,0,10),"same seed never re-rolls");
        var seen=new HashSet<EncounterBudget.Plan>();
        for(long seed=1;seed<=24;seed++)seen.add(EncounterBudget.select(sample(),seed,0,10));
        assertTrue(seen.size()>1,"different seeds spread across squad compositions");
    }

    @Test void budgetAndRoleCapsBoundTheSquad() {
        for(long seed=1;seed<=50;seed++) {
            var plan=EncounterBudget.select(sample(),seed,0,10);
            assertTrue(plan.usedBudget()<=plan.budget());
            assertTrue(plan.squad().size()<=8,"melee cap 6 + ranged cap 2 is the hard ceiling");
            assertTrue(plan.byRole().getOrDefault("melee",0)<=6);
            assertTrue(plan.byRole().getOrDefault("ranged",0)<=2);
            assertFalse(plan.squad().isEmpty(),"the sample budget always affords at least one draw");
        }
    }

    @Test void positionCountTrimsTheSquadWithoutOverfilling() {
        var plan=EncounterBudget.select(sample(),20261104L,0,3);
        assertTrue(plan.squad().size()<=3);
        assertTrue(plan.usedBudget()<=plan.budget());
        assertTrue(EncounterBudget.select(sample(),20261104L,0,0).squad().isEmpty(),"no positions, no squad");
    }

    @Test void underFillWhenTheRemainderCannotAffordAnyRole() {
        var cfg=new EncounterBudget.Config(1,Map.of("melee",
                new EncounterBudget.Role("melee",2,1,5,List.of("minecraft:zombie"))));
        var plan=EncounterBudget.select(cfg,7,0,10);
        assertTrue(plan.squad().isEmpty(),"one point below the cheapest cost must under-fill");
        assertEquals(0,plan.usedBudget());
    }

    @Test void underFillWhenEveryRoleIsCapped() {
        var cfg=new EncounterBudget.Config(100,Map.of(
                "melee",new EncounterBudget.Role("melee",1,1,1,List.of("minecraft:zombie")),
                "ranged",new EncounterBudget.Role("ranged",2,1,1,List.of("minecraft:skeleton"))));
        var plan=EncounterBudget.select(cfg,7,0,10);
        assertEquals(2,plan.squad().size(),"caps stop the squad long before the budget or positions");
        assertEquals(1,plan.byRole().getOrDefault("melee",0));
        assertEquals(1,plan.byRole().getOrDefault("ranged",0));
    }

    @Test void keptHostileThreatsFoldIntoTheBudgetThroughTheMeleeCost() {
        var cfg=new EncounterBudget.Config(10,Map.of("melee",
                new EncounterBudget.Role("melee",2,1,5,List.of("minecraft:zombie"))));
        var plan=EncounterBudget.select(cfg,42,2,10);
        assertEquals(4,plan.pointsDeducted(),"two kept hostile template mobs consume the melee cost each");
        assertEquals(3,plan.squad().size(),"remaining six points buy exactly three zombies");
        assertEquals(List.of("minecraft:zombie","minecraft:zombie","minecraft:zombie"),plan.squad());
        assertEquals(10,plan.usedBudget(),"deduction plus draws consume the whole budget");
        var capped=EncounterBudget.select(cfg,42,9,10);
        assertEquals(10,capped.pointsDeducted(),"nine threats saturate the ten-point budget");
        assertTrue(capped.squad().isEmpty(),"nothing is left to draw");
        assertEquals(10,capped.usedBudget());
    }

    @Test void withoutMeleeRoleUsesCheapestRoleCost() {
        var cfg=new EncounterBudget.Config(4,Map.of("ranged",
                new EncounterBudget.Role("ranged",2,1,3,List.of("minecraft:skeleton"))));
        var plan=EncounterBudget.select(cfg,42,5,10);
        assertEquals(4,plan.pointsDeducted());
        assertTrue(plan.squad().isEmpty());
    }

    @Test void threatCostConsumesPartialRemainderWithoutOverflow() {
        var cfg=new EncounterBudget.Config(5,Map.of(
                "melee",new EncounterBudget.Role("melee",2,1,5,List.of("minecraft:zombie")),
                "ranged",new EncounterBudget.Role("ranged",1,Integer.MAX_VALUE,5,List.of("minecraft:skeleton"))));
        assertTrue(EncounterBudget.select(cfg,42,3,10).squad().isEmpty());
        assertEquals(5,EncounterBudget.select(cfg,42,Integer.MAX_VALUE,10).pointsDeducted());
        assertFalse(EncounterBudget.select(cfg,42,0,10).squad().isEmpty());
    }

    @Test void leaderConsumesOneNormalSlotAndNeverBypassesPriceOrEnvironment() {
        var roles=Map.of(
                "elite",new EncounterBudget.Role("elite",4,1,1,List.of("born_in_chaos_v1:skeleton_thrasher"),Set.of("interior")),
                "melee",new EncounterBudget.Role("melee",1,1000,6,List.of("minecraft:zombie")));
        var cfg=new EncounterBudget.Config(6,roles,2,"elite");
        for(int seed=0;seed<100;seed++) {
            var plan=EncounterBudget.select(cfg,seed,1,8,"interior");
            assertEquals(List.of("elite"),plan.squadRoles());
            assertEquals(6,plan.usedBudget());
            assertEquals(2,plan.pointsDeducted());
            assertEquals(List.of("melee","melee"),EncounterBudget.select(cfg,seed,2,8,"interior").squadRoles());
            assertEquals(List.of("melee"),EncounterBudget.select(cfg,seed,0,1,"water").squadRoles());
            assertTrue(EncounterBudget.select(cfg,seed,0,0,"interior").squad().isEmpty());
            assertTrue(EncounterBudget.select(cfg,seed,Integer.MAX_VALUE,8,"interior").squad().isEmpty());
        }
        assertThrows(IllegalArgumentException.class,()->new EncounterBudget.Config(6,roles,0,null));
        assertThrows(IllegalArgumentException.class,()->new EncounterBudget.Config(6,roles,1,"bad"));
        assertThrows(IllegalArgumentException.class,()->new EncounterBudget.Config(3,roles,1,"elite"));
    }

    @Test void ordinaryThreatDoesNotInheritTheBossPriceInAnOldBossOnlyConfig() {
        var cfg=new EncounterBudget.Config(11,Map.of("boss",new EncounterBudget.Role("boss",10,1,1,List.of(BossEncounter.CALLER))));
        var result=EncounterBudget.select(cfg,42,1,1);
        assertEquals(1,result.pointsDeducted());
        assertEquals(List.of(BossEncounter.CALLER),result.squad());
        assertEquals(11,result.usedBudget());
    }

    @Test void rolePickIsDeterministicPerDraw() {
        var role=new EncounterBudget.Role("melee",1,1,3,List.of("minecraft:zombie","born_in_chaos_v1:zombie_bruiser"));
        var seen=new HashSet<String>();
        for(int draw=0;draw<40;draw++) {
            var pick=role.pick(20261104L,draw);
            assertEquals(pick,role.pick(20261104L,draw),"same draw index never re-rolls");
            assertTrue(List.of("minecraft:zombie","born_in_chaos_v1:zombie_bruiser").contains(pick));
            seen.add(pick);
        }
        assertTrue(seen.size()>1,"draws spread across the role entities");
    }

    @Test void roleOrderInTheConfigCannotChangeTheSelection() {
        var a=new EncounterBudget.Config(10,Map.of(
                "melee",new EncounterBudget.Role("melee",1,3,6,List.of("minecraft:zombie")),
                "ranged",new EncounterBudget.Role("ranged",2,2,2,List.of("minecraft:skeleton"))));
        var b=new EncounterBudget.Config(10,Map.of(
                "ranged",new EncounterBudget.Role("ranged",2,2,2,List.of("minecraft:skeleton")),
                "melee",new EncounterBudget.Role("melee",1,3,6,List.of("minecraft:zombie"))));
        assertEquals(EncounterBudget.select(a,42,0,10),EncounterBudget.select(b,42,0,10));
    }

    @Test void roleAndConfigValidationRejectsUnsafePools() {
        assertThrows(IllegalArgumentException.class,()->new EncounterBudget.Role("archer",1,1,1,List.of("minecraft:zombie")));
        assertThrows(IllegalArgumentException.class,()->new EncounterBudget.Role("melee",0,1,1,List.of("minecraft:zombie")));
        assertThrows(IllegalArgumentException.class,()->new EncounterBudget.Role("melee",1,0,1,List.of("minecraft:zombie")));
        assertThrows(IllegalArgumentException.class,()->new EncounterBudget.Role("melee",1,1,0,List.of("minecraft:zombie")));
        assertThrows(IllegalArgumentException.class,()->new EncounterBudget.Role("melee",1,1,1,List.of()));
        assertThrows(IllegalArgumentException.class,()->new EncounterBudget.Role("melee",1,1,1,List.of("minecraft:creeper")),
                "unreviewed types can never enter a role");
        assertThrows(IllegalArgumentException.class,()->new EncounterBudget.Role("melee",1,1,1,List.of("minecraft:villager")));
        assertThrows(IllegalArgumentException.class,()->new EncounterBudget.Config(0,Map.of("melee",
                new EncounterBudget.Role("melee",1,1,1,List.of("minecraft:zombie")))));
        assertThrows(IllegalArgumentException.class,()->new EncounterBudget.Config(5,Map.of()));
        assertThrows(IllegalArgumentException.class,()->EncounterBudget.select(sample(),1,0,-1));
        assertThrows(IllegalArgumentException.class,()->EncounterBudget.select(sample(),1,-1,10));
    }

    @Test void specValidationRequiresHostileOnlyAndRejectsRosterMixing() {
        assertDoesNotThrow(()->budgetSpec(Map.of(3,List.of(EncounterPolicy.HOSTILE_ONLY)),Map.of(),Map.of(3,sample())));
        assertThrows(IllegalArgumentException.class,()->budgetSpec(Map.of(),Map.of(),Map.of(3,sample())),
                "a budget without hostile_only has nothing to replace");
        assertThrows(IllegalArgumentException.class,()->budgetSpec(
                Map.of(3,List.of(EncounterPolicy.HOSTILE_ONLY,EncounterPolicy.HOSTILE_REPLACE)),
                Map.of(3,List.of("minecraft:zombie")),Map.of(3,sample())),
                "a plain roster and a budget at the same tier would be ambiguous");
        assertThrows(IllegalArgumentException.class,()->budgetSpec(Map.of(0,List.of(EncounterPolicy.HOSTILE_ONLY)),Map.of(),Map.of(0,sample())));
        assertThrows(IllegalArgumentException.class,()->budgetSpec(Map.of(6,List.of(EncounterPolicy.HOSTILE_ONLY)),Map.of(),Map.of(6,sample())));
    }
}
