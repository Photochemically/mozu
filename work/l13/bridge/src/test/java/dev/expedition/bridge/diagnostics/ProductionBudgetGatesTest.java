package dev.expedition.bridge.diagnostics;

import com.google.gson.JsonParser;
import dev.expedition.bridge.content.DungeonSpecJson;
import dev.expedition.bridge.domain.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ProductionBudgetGatesTest {
    private static final Map<String,Integer> TIERS=Map.ofEntries(
            Map.entry("camp_iv",4),Map.entry("camp_v",5),
            Map.entry("monastery_iii",3),Map.entry("monastery_iv",4),Map.entry("monastery_v",5),
            Map.entry("hind_iv",4),Map.entry("hind_v",5),Map.entry("palace_iv",4),Map.entry("palace_v",5),
            Map.entry("infested_iv",4),Map.entry("infested_v",5),Map.entry("plague_iv",4),Map.entry("plague_v",5),
            Map.entry("thornborn_iv",4),Map.entry("thornborn_v",5));
    private static AcceptanceFixtures.Fixture fixture(String id) {
        var gates=AcceptanceFixtures.all().stream().filter(f->f.id().equals(id)).toList();
        assertEquals(1,gates.size(),id);
        return gates.get(0);
    }
    private static EncounterBudget.Config config(String id) {
        var choice=fixture(id).choice();
        return EncounterBudget.configFor(choice.content(),choice.tier());
    }
    /** The production registry is what real generation draws from; gates must exercise it too. */
    private static MechanicRegistry productionRegistry() {
        try {
            return MechanicRegistry.read(JsonParser.parseString(Files.readString(
                    Path.of("src/main/resources/data/expedition_bridge/expedition_dungeons/mechanics.json"))).getAsJsonObject());
        } catch(java.io.IOException failure) {
            throw new IllegalStateException("Missing production mechanic registry",failure);
        }
    }

    @Test void fiveGatesPinTheActualBundledCatalogAndLeaveOldControlsAlone() throws Exception {
        for(var id:TIERS.keySet()) {
            var gate=fixture(id);
            String name=id.startsWith("camp_")?"merchant_campsite":id.startsWith("monastery_")?"monastery"
                    :id.startsWith("hind_")?"ceryneian_hind":id.startsWith("palace_")?"shiraz_palace"
                    :id.startsWith("infested_")?"infested_temple":id.startsWith("plague_")?"plague_asylum":"thornborn_towers";
            var file=Path.of("src/main/resources/data/expedition_bridge/expedition_dungeons/"+name+".json");
            var expected=DungeonSpecJson.read("expedition_bridge:"+name,JsonParser.parseString(Files.readString(file)).getAsJsonObject());
            assertEquals(expected,gate.choice().content());
            assertEquals(TIERS.get(id).intValue(),gate.choice().tier());
            assertEquals(gate.door().tier,gate.choice().tier());
            assertNotNull(config(id));
            assertEquals(expected,DungeonSpecJson.readSnapshot(expected.id(),DungeonSpecJson.write(expected)));
        }
        assertEquals(8,config("camp_elite").budget());
        assertEquals(10,config("camp_boss").budget());
        assertNull(config("camp_respawn"));
    }

    @Test void stagedBossHasFirstClaimAndEscortsUseOnlyTheRemainingPoints() {
        var registry=productionRegistry();
        for(var id:List.of("camp_v","monastery_v","pub_v")) {
            var gate=fixture(id);
            var cfg=config(id);
            assertEquals(1,cfg.retainedCost());
            assertEquals("boss",cfg.leadRole());
            assertEquals(id.equals("camp_v")?30:32,cfg.budget());
            int cost=cfg.role("boss").cost();
            for(int retained=0;retained<=cfg.budget();retained++) {
                var plan=EncounterBudget.select(cfg,gate.defaultSeed(),retained,8,"default",registry);
                assertEquals(retained,plan.pointsDeducted());
                assertTrue(plan.usedBudget()<=cfg.budget());
                int spent=retained+plan.mechanicPoints();
                for(var role:plan.squadRoles())spent+=cfg.role(role).cost();
                assertEquals(spent,plan.usedBudget());
                if(retained+cost<=cfg.budget()) {
                    assertEquals(BossEncounter.CALLER,plan.squad().get(0));
                    assertEquals(1,plan.byRole().get("boss"));
                    assertEquals(retained+cost,plan.placed(cfg,1,(i,j)->false).usedBudget());
                } else assertFalse(plan.byRole().containsKey("boss"));
            }
            assertEquals(List.of(BossEncounter.CALLER),EncounterBudget.select(cfg,42,0,1).squad());
            assertTrue(EncounterBudget.select(cfg,42,0,0).squad().isEmpty());
        }
    }

    @Test void bossDiagnosticsSeparateUnavailableSlotsPointsAndRollback() {
        var cfg=config("pub_v");
        var report=new WdaBuildReport(UUID.randomUUID(),"test:pub",42,0);
        record Case(int retained,int slots,int placed,String status) {}
        var registry=productionRegistry();
        for(var row:List.of(new Case(0,0,0,"no_positions"),new Case(21,13,0,"insufficient_budget"),
                new Case(2,13,0,"planned_not_committed"),new Case(2,13,1,"placed"))) {
            int retained=row.retained(),slots=row.slots(),placed=row.placed();
            var p=EncounterBudget.select(cfg,42,retained,slots,"default",registry);
            report.encounter(cfg,p,retained,slots,placed);
            var data=report.snapshot(1).getAsJsonObject("encounterBudget");
            assertEquals(row.status(),data.get("bossStatus").getAsString());
            assertEquals(p.squad().size()-placed,data.get("unplacedMembers").getAsInt());
            assertEquals(cfg.budget(),data.get("unspentAtPlanning").getAsInt()+
                    data.get("refundedPoints").getAsInt()+data.get("usedPoints").getAsInt());
        }
    }

    @Test void practicalSlotCountsReachBudgetWithMultipleCompositionsAndAnEliteLeadAtIV() {
        var registry=productionRegistry();
        for(var id:List.of("camp_iv","monastery_iii","monastery_iv")) {
            var cfg=config(id);
            int slots=id.startsWith("camp_")?10:8;
            var combinations=new HashSet<Map<String,Integer>>();
            var mechanicDraws=new HashSet<Map<String,Integer>>();
            int max=0;
            for(long seed=1;seed<=10_000;seed++) {
                var plan=EncounterBudget.select(cfg,seed,0,slots,"default",registry);
                combinations.add(plan.byRole());
                mechanicDraws.add(plan.byMechanic());
                max=Math.max(max,plan.usedBudget());
                assertTrue(plan.usedBudget()<=cfg.budget() && plan.squad().size()<=slots);
                if(TIERS.get(id)==4)assertEquals("elite",plan.squadRoles().get(0));
                plan.byRole().forEach((role,count)->assertTrue(count<=cfg.role(role).cap()));
                // Mechanic draws respect the per-mob caps and the shared budget.
                for(int i=0;i<plan.squad().size();i++) {
                    String role=plan.squadRoles().get(i);
                    String entity=plan.squad().get(i);
                    int cap=(role.equals("elite")?2:1)-registry.nativeCount(entity);
                    assertTrue(plan.squadMechanics().get(i).size()<=cap);
                }
            }
            assertEquals(cfg.budget(),max,id+" stays fully usable with mechanics");
            assertTrue(combinations.size()>1,id);
            assertTrue(mechanicDraws.size()>1,id+" mechanic assignment spreads across seeds");
        }
    }

    @Test void productionMechanicsApplyOnlyToEscortsAndNeverTheBoss() {
        var registry=productionRegistry();
        assertEquals(List.of("armor","tough","frenzy"),config("camp_iv").mechanics());
        assertEquals(List.of("armor","tough"),config("monastery_iii").mechanics());
        assertEquals(List.of("armor","tough","frenzy","guard"),config("monastery_iv").mechanics());
        for(var id:List.of("camp_v","monastery_v","pub_v")) {
            boolean upgradedEscort=false;
            for(long seed=1;seed<=40;seed++) {
                var plan=EncounterBudget.select(config(id),seed,0,8,"default",registry);
                assertEquals(BossEncounter.CALLER,plan.squad().get(0));
                assertEquals(1,plan.byRole().get("boss"));
                assertTrue(plan.squadMechanics().get(0).isEmpty());
                assertEquals(-1,plan.guards().get(0));
                assertTrue(plan.squad().size()>1 && plan.squad().size()<=7);
                upgradedEscort|=plan.mechanicPoints()>0;
            }
            assertTrue(upgradedEscort);
        }
        for(var id:List.of("camp_iv","monastery_iii","monastery_iv")) {
            var plan=EncounterBudget.select(config(id),20261104L,0,id.startsWith("camp_")?10:8,"default",registry);
            assertEquals(plan,EncounterBudget.select(config(id),20261104L,0,id.startsWith("camp_")?10:8,"default",registry),
                    id+" same seed and registry never re-roll mechanics");
        }
    }

    @Test void largeMapGatesKeepTheFormationIdentityAndTheReservedWaves() {
        var registry=productionRegistry();
        for(var id:List.of("infested_iv","infested_v","plague_iv","plague_v","thornborn_iv","thornborn_v")) {
            var cfg=config(id);
            int tier=TIERS.get(id);
            assertTrue(cfg.sizeBonus()>=6,id+" keeps its large-map bonus");
            assertEquals(tier==4?1:2,cfg.reinforcementWaves());
            assertEquals(tier==4?"elite":"boss",cfg.leadRole());
            assertEquals(2,cfg.role("elite").cap());
            assertEquals(tier==5?1:0,cfg.role("boss")==null?0:1);
            if(tier==5) {assertEquals(1,cfg.role("boss").cap());assertEquals(12,cfg.role("boss").cost());}
            // Same seed and registry never re-roll; squads respect the caps and stay in budget.
            var a=EncounterBudget.select(cfg,20261104L,0,16,"default",registry);
            assertEquals(a,EncounterBudget.select(cfg,20261104L,0,16,"default",registry));
            assertTrue(a.usedBudget()+cfg.reservePoints()<=cfg.battlePoints());
            a.byRole().forEach((role,count)->assertTrue(count<=cfg.role(role).cap()));
            if(!a.squad().isEmpty())assertEquals(tier==5?"boss":"elite",a.squadRoles().get(0));
        }
        // Spawner-dense infested and plague keep lower opening points than the clean hind.
        // opening = battle_points - wave reserve + size bonus, so the L maps read
        // 25-3+6=28 / 34-6+6=34 (infested), 24-3+6=27 / 33-6+6=33 (plague).
        assertEquals(28,config("infested_iv").budget());
        assertEquals(34,config("infested_v").budget());
        assertEquals(27,config("plague_iv").budget());
        assertEquals(33,config("plague_v").budget());
        assertEquals(34,config("thornborn_iv").budget());
        assertEquals(40,config("thornborn_v").budget());
    }

    @Test void openingRanksRoundTripAndOldSnapshotsKeepTheOldComposition() {
        for(var id:List.of("infested_iv","plague_v","thornborn_v")) {
            var spec=fixture(id).choice().content();
            var json=DungeonSpecJson.write(spec);
            assertEquals(spec,DungeonSpecJson.readSnapshot(spec.id(),json));
            int tier=TIERS.get(id);
            var node=json.getAsJsonObject("encounter_budget").getAsJsonObject(String.valueOf(tier));
            var roles=node.remove("opening_roles").getAsJsonArray();
            var legacy=DungeonSpecJson.readSnapshot(spec.id(),json).encounterBudget().get(tier);
            assertTrue(legacy.openingRoles().isEmpty());
            var plan=EncounterBudget.select(legacy,43,0,16);
            assertFalse(plan.squadRoles().subList(0,roles.size()).contains("mobile"));
            node.add("opening_roles",roles);
            roles.set(0,new com.google.gson.JsonPrimitive("ranged"));
            assertThrows(IllegalArgumentException.class,()->DungeonSpecJson.readSnapshot(spec.id(),json));
        }
    }

    @Test void invalidOpeningCostsOrCapsAreRejected() {
        var spec=fixture("plague_iv").choice().content();
        var json=DungeonSpecJson.write(spec);
        var node=json.getAsJsonObject("encounter_budget").getAsJsonObject("4");
        var melee=node.getAsJsonObject("roles").getAsJsonObject("melee");
        melee.addProperty("cost",100);
        assertThrows(IllegalArgumentException.class,()->DungeonSpecJson.readSnapshot(spec.id(),json));
        melee.addProperty("cost",1);
        melee.addProperty("cap",1);
        assertThrows(IllegalArgumentException.class,()->DungeonSpecJson.readSnapshot(spec.id(),json));
    }

    @Test void savedThreatCostAndLeaderAreIndependentOfDefaultsAndNewConfig() {
        var spec=fixture("camp_iv").choice().content();
        var snapshot=DungeonSpecJson.write(spec);
        var config=snapshot.getAsJsonObject("encounter_budget").getAsJsonObject("4");
        config.addProperty("retained_cost",3);
        var saved=DungeonSpecJson.readSnapshot(spec.id(),snapshot);
        assertEquals(3,EncounterBudget.select(saved.encounterBudget().get(4),42,1,8).pointsDeducted());
        assertEquals(saved,DungeonSpecJson.readSnapshot(spec.id(),DungeonSpecJson.write(saved)));
        config.remove("retained_cost");
        config.remove("lead_role");
        var old=DungeonSpecJson.readSnapshot(spec.id(),snapshot).encounterBudget().get(4);
        assertNull(old.leadRole());
        assertEquals(1,old.retainedCost());
        config.addProperty("retained_cost",-1);
        assertThrows(IllegalArgumentException.class,()->DungeonSpecJson.read(spec.id(),snapshot));
    }

    @Test void reportDistinguishesPartialPlacementFromPlanAndZeroCommittedAfterRollback() {
        var cfg=config("camp_iv");
        var plan=EncounterBudget.select(cfg,42,1,10);
        var report=new WdaBuildReport(UUID.randomUUID(),"test:camp",42,0);
        report.encounter(cfg,plan,1,10,1);
        var data=report.snapshot(1).getAsJsonObject("encounterBudget");
        assertEquals(1,data.get("deducted").getAsInt());
        assertEquals(5,data.get("usedPoints").getAsInt());
        assertTrue(data.get("plannedPoints").getAsInt()>5);
        assertEquals(1,data.getAsJsonObject("placedRoles").get("elite").getAsInt());
        report.encounter(cfg,plan,1,10,0);
        assertEquals(1,report.snapshot(2).getAsJsonObject("encounterBudget").get("usedPoints").getAsInt());
        assertEquals(1,data.get("placedMembers").getAsInt());
    }
}
