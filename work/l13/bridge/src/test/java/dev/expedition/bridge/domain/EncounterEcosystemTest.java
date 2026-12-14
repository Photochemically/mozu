package dev.expedition.bridge.domain;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Boss encounter identity, extended roles, environment eligibility and budget-mob review gates. */
class EncounterEcosystemTest {
    private static EncounterBudget.Role role(String name,int cost,int weight,int cap,String... entities) {
        return new EncounterBudget.Role(name,cost,weight,cap,List.of(entities));
    }
    private static EncounterBudget.Role roleEnv(String name,int cost,int weight,int cap,Set<String> environments,String... entities) {
        return new EncounterBudget.Role(name,cost,weight,cap,List.of(entities),environments);
    }

    @Test void bossIdentityIsStableAndRecoverable() {
        assertEquals("budget_boss_0",BossEncounter.encounterId(0));
        assertEquals("expedition_bridge:boss_budget_boss_3",BossEncounter.tagFor(3));
        assertEquals("budget_boss_3",BossEncounter.encounterIdFromTag("expedition_bridge:boss_budget_boss_3"));
        assertNull(BossEncounter.encounterIdFromTag("expedition_bridge:other"));
        assertNull(BossEncounter.encounterIdFromTag("expedition_bridge:boss_boss_3"));
        assertThrows(IllegalArgumentException.class,()->BossEncounter.encounterId(-1));
    }

    @Test void newRolesAreAcceptedAndUnknownRolesRejected() {
        assertEquals(Set.of("melee","ranged","mobile","control","elite","boss"),EncounterBudget.ROLES);
        assertThrows(IllegalArgumentException.class,()->role("swarm",1,1,1,"minecraft:zombie"));
    }

    @Test void bossRolesRequireExactlyOneMemberPerInstance() {
        assertThrows(IllegalArgumentException.class,()->role("boss",8,1,2,"born_in_chaos_v1:fallen_chaos_knight"));
        var boss=role("boss",8,1,1,"born_in_chaos_v1:fallen_chaos_knight");
        assertEquals(1,boss.cap());
    }

    @Test void budgetMobsComeFromTheReviewedSet() {
        assertThrows(IllegalArgumentException.class,()->role("melee",1,1,6,"born_in_chaos_v1:krampus"),
                "unreviewed BiC mobs cannot enter a budget");
        assertThrows(IllegalArgumentException.class,()->role("melee",1,1,6,"minecraft:creeper"),
                "unreviewed vanilla mobs cannot enter a budget");
        assertTrue(EncounterPolicy.reviewedBudgetMob("born_in_chaos_v1:zombie_bruiser"));
        assertTrue(EncounterPolicy.reviewedBudgetMob("born_in_chaos_v1:fallen_chaos_knight"));
        assertTrue(EncounterPolicy.reviewedBudgetMob("minecraft:spider"));
        assertFalse(EncounterPolicy.reviewedBudgetMob("born_in_chaos_v1:krampus"));
        // Plain 1:1 replacements keep the strict position audit.
        assertTrue(EncounterPolicy.reviewedReplacement("minecraft:zombie"));
        assertFalse(EncounterPolicy.reviewedReplacement("minecraft:spider"));
    }

    @Test void environmentRestrictionsExcludeRolesDeterministically() {
        var cfg=new EncounterBudget.Config(12,Map.of(
                "melee",role("melee",1,1,6,"minecraft:zombie"),
                "mobile",roleEnv("mobile",1,1,2,Set.of("water"),"born_in_chaos_v1:bone_imp")));
        var dry=EncounterBudget.select(cfg,42,0,8,"default");
        assertFalse(dry.squad().contains("born_in_chaos_v1:bone_imp"),"water-only role stays out of dry ground");
        var wet=EncounterBudget.select(cfg,42,0,8,"water");
        assertTrue(wet.squad().contains("born_in_chaos_v1:bone_imp"),"water environment admits the test role");
        var waterOnly=new EncounterBudget.Config(4,Map.of(
                "mobile",roleEnv("mobile",2,1,2,Set.of("water"),"born_in_chaos_v1:bone_imp")));
        assertTrue(EncounterBudget.select(waterOnly,42,0,8,"default").squad().isEmpty(),
                "environment exclusion can under-fill to an empty squad instead of forcing a mismatch");
    }

    @Test void roleEligibilityMatchesTheReviewedMechanisms() {
        assertTrue(EncounterPolicy.reviewedRole("melee","minecraft:zombie"));
        assertTrue(EncounterPolicy.reviewedRole("ranged","minecraft:skeleton"));
        assertTrue(EncounterPolicy.reviewedRole("mobile","minecraft:spider"));
        assertTrue(EncounterPolicy.reviewedRole("mobile","born_in_chaos_v1:bone_imp"));
        assertTrue(EncounterPolicy.reviewedRole("melee","born_in_chaos_v1:decrepit_skeleton"));
        assertTrue(EncounterPolicy.reviewedRole("elite","born_in_chaos_v1:zombie_bruiser"));
        assertTrue(EncounterPolicy.reviewedRole("elite","born_in_chaos_v1:door_knight"));
        assertTrue(EncounterPolicy.reviewedRole("elite","born_in_chaos_v1:fallen_chaos_knight"));
        assertTrue(EncounterPolicy.reviewedRole("boss","born_in_chaos_v1:fallen_chaos_knight"));
        assertTrue(EncounterPolicy.reviewedRole("boss",BossEncounter.CALLER));
        assertTrue(EncounterPolicy.reviewedRole("melee","born_in_chaos_v1:skeleton_thrasher"));
        assertTrue(EncounterPolicy.reviewedRole("elite","born_in_chaos_v1:skeleton_thrasher"));
        assertFalse(EncounterPolicy.reviewedRole("ranged","minecraft:zombie"),"zombies never hold ranged posts");
        assertFalse(EncounterPolicy.reviewedRole("ranged","born_in_chaos_v1:decrepit_skeleton"),
                "the scythe skeleton is not ranged-only reviewed");
        assertFalse(EncounterPolicy.reviewedRole("ranged","minecraft:spider"),"spiders climb, they do not shoot");
        assertFalse(EncounterPolicy.reviewedRole("elite","born_in_chaos_v1:bone_imp"),"bone imp stays a mobile pick");
        assertFalse(EncounterPolicy.reviewedRole("boss","minecraft:zombie"),"vanilla mobs never head a boss role");
        assertFalse(EncounterPolicy.reviewedRole("boss","born_in_chaos_v1:skeleton_thrasher"),"thrashers are elites, not bosses");
        assertFalse(EncounterPolicy.reviewedRole("elite",BossEncounter.CALLER),"the staged caller is boss-only");
        assertTrue(EncounterPolicy.reviewedRole("melee","born_in_chaos_v1:siamese_skeletons"),"siamese skeletons split into melee twins");
        assertTrue(EncounterPolicy.reviewedRole("melee","born_in_chaos_v1:phantom_creeper"),"phantom creepers split into melee copies");
        assertTrue(EncounterPolicy.reviewedRole("elite","mutantmonsters:mutant_zombie"),"mutant zombies are downed-revive elites");
        assertTrue(EncounterPolicy.reviewedRole("elite","mutantmonsters:mutant_skeleton"),"mutant skeletons are volley elites");
        assertFalse(EncounterPolicy.reviewedRole("melee","mutantmonsters:mutant_zombie"),"mutants are elite-only");
        assertFalse(EncounterPolicy.reviewedRole("control","minecraft:zombie"),"control stays empty until a control mob is reviewed");
    }

    @Test void squadRolesFollowTheDrawOrderForBossTagging() {
        var cfg=new EncounterBudget.Config(30,Map.of(
                "melee",role("melee",1,1,6,"minecraft:zombie"),
                "boss",role("boss",10,2,1,"born_in_chaos_v1:fallen_chaos_knight")));
        var plan=EncounterBudget.select(cfg,7,0,12);
        assertEquals(plan.squad().size(),plan.squadRoles().size());
        for(int i=0;i<plan.squad().size();i++) {
            if(plan.squad().get(i).equals("born_in_chaos_v1:fallen_chaos_knight"))
                assertEquals("boss",plan.squadRoles().get(i),"boss entities come from the boss role");
            else assertEquals("minecraft:zombie",plan.squad().get(i));
        }
        assertTrue(plan.squad().stream().filter(e->e.equals("born_in_chaos_v1:fallen_chaos_knight")).count()<=1);
    }

    @Test void environmentKeyFollowsTheIslandSurfaceAndEntryMode() {
        assertEquals("default",EncounterBudget.environmentKey(new DungeonSpec("test:ground",DungeonSpec.Provider.WDA,"dungeons_arise:merchant_campsite",Set.of(1),1,
                new DungeonSpec.Environment(96,8,6,16,IslandPlan.Surface.GRASS),2)));
        assertEquals("water",EncounterBudget.environmentKey(new DungeonSpec("test:water",DungeonSpec.Provider.WDA,"dungeons_arise:typhon",Set.of(1),1,
                new DungeonSpec.Environment(96,8,6,16,IslandPlan.Surface.WATER,12,true),2)));
        assertEquals("void",EncounterBudget.environmentKey(new DungeonSpec("test:void",DungeonSpec.Provider.WDA,"dungeons_arise:mechanical_nest",Set.of(1),1,
                new DungeonSpec.Environment(96,8,6,16,IslandPlan.Surface.VOID,0,false,DungeonSpec.EntryMode.START_DECK),2)));
        assertEquals("interior",EncounterBudget.environmentKey(new DungeonSpec("test:interior",DungeonSpec.Provider.WDA,"dungeons_arise:plague_asylum",Set.of(1),1,
                new DungeonSpec.Environment(96,8,6,16,IslandPlan.Surface.ROCK,0,false,DungeonSpec.EntryMode.START_ROOM),2)));
        assertThrows(IllegalArgumentException.class,()->EncounterBudget.select(
                new EncounterBudget.Config(4,Map.of("melee",role("melee",1,1,6,"minecraft:zombie"))),1,0,4,"moon"));
    }
}
