package dev.expedition.bridge.diagnostics;

import com.google.gson.JsonParser;
import dev.expedition.bridge.content.DungeonSpecJson;
import dev.expedition.bridge.domain.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ProductionBudgetGatesTest {
    private static final Map<String,Integer> TIERS=Map.of("camp_iv",4,"camp_v",5,
            "monastery_iii",3,"monastery_iv",4,"monastery_v",5);
    private static AcceptanceFixtures.Fixture fixture(String id) {
        var gates=AcceptanceFixtures.all().stream().filter(f->f.id().equals(id)).toList();
        assertEquals(1,gates.size(),id);
        return gates.get(0);
    }
    private static EncounterBudget.Config config(String id) {
        var choice=fixture(id).choice();
        return EncounterBudget.configFor(choice.content(),choice.tier());
    }

    @Test void fiveGatesPinTheActualBundledCatalogAndLeaveOldControlsAlone() throws Exception {
        for(var id:TIERS.keySet()) {
            var gate=fixture(id);
            String name=id.startsWith("camp_")?"merchant_campsite":"monastery";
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

    @Test void twoRetainedEnemiesFitButAThirdCannotOverspendOrCreateADuplicateBoss() {
        for(var id:List.of("camp_v","monastery_v")) {
            var cfg=config(id);
            assertEquals(1,cfg.retainedCost());
            for(int retained=0;retained<=2;retained++) {
                var plan=EncounterBudget.select(cfg,42,retained,8);
                assertEquals(retained,plan.pointsDeducted());
                assertEquals(List.of(BossEncounter.CALLER),plan.squad());
                assertEquals(cfg.role("boss").cost()+retained,plan.usedBudget());
            }
            assertTrue(EncounterBudget.select(cfg,42,3,8).squad().isEmpty());
            assertTrue(EncounterBudget.select(cfg,42,0,0).squad().isEmpty());
        }
    }

    @Test void practicalSlotCountsReachBudgetWithMultipleCompositionsAndAnEliteLeadAtIV() {
        for(var id:List.of("camp_iv","monastery_iii","monastery_iv")) {
            var cfg=config(id);
            int slots=id.startsWith("camp_")?10:8;
            var combinations=new HashSet<Map<String,Integer>>();
            int max=0;
            for(long seed=1;seed<=10_000;seed++) {
                var plan=EncounterBudget.select(cfg,seed,0,slots);
                combinations.add(plan.byRole());
                max=Math.max(max,plan.usedBudget());
                assertTrue(plan.usedBudget()<=cfg.budget() && plan.squad().size()<=slots);
                if(TIERS.get(id)==4)assertEquals("elite",plan.squadRoles().get(0));
                plan.byRole().forEach((role,count)->assertTrue(count<=cfg.role(role).cap()));
            }
            assertEquals(cfg.budget(),max,id);
            assertTrue(combinations.size()>1,id);
        }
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
