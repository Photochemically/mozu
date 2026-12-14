package dev.expedition.bridge.domain;

import dev.expedition.bridge.content.DungeonSpecJson;
import dev.expedition.bridge.diagnostics.AcceptanceFixtures;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EcosystemRegressionTest {
    @Test void evenRoleAndEntityPoolsDoNotShareParity() {
        var cfg=new EncounterBudget.Config(4,Map.of(
                "melee",new EncounterBudget.Role("melee",1,1,4,List.of("minecraft:zombie","born_in_chaos_v1:zombie_bruiser")),
                "mobile",new EncounterBudget.Role("mobile",1,1,4,List.of("minecraft:spider","minecraft:cave_spider"))));
        var counts=new TreeMap<String,Integer>();
        for(int seed=0;seed<10000;seed++)for(String id:EncounterBudget.select(cfg,seed,0,4).squad())
            counts.merge(id,1,Integer::sum);
        assertEquals(4,counts.size());
        for(int n:counts.values())assertTrue(n>9400 && n<10600,counts.toString());
    }

    private DungeonCatalog.Choice camp(String name) {
        return AcceptanceFixtures.all().stream().filter(f->f.id().equals("camp_"+name)).findFirst().orElseThrow().choice();
    }

    @Test void newDoorsIsolateRespawnEliteAndSecondPhase() {
        var baseline=camp("respawn").content();
        assertFalse(EncounterPolicy.keepsTemplateEntity(baseline,2,"minecraft:villager"));
        assertTrue(baseline.encounterBudget().isEmpty());
        assertFalse(EncounterPolicy.replacesDroppedEntities(baseline,2));
        var elite=EncounterBudget.select(camp("elite").content().encounterBudget().get(4),20261104,0,10);
        assertEquals(Map.of("elite",2),elite.byRole());
        var boss=EncounterBudget.select(camp("boss").content().encounterBudget().get(5),20261104,0,10);
        assertEquals(List.of(BossEncounter.CALLER),boss.squad());
        assertEquals(List.of("boss"),boss.squadRoles());
    }

    @Test void savedHeldCandidatesDecodeButCannotEnterFreshGeneration() {
        var spec=camp("boss").content();
        // Still-quarantined BiC entities fail the budget review outright.
        for(String suffix:List.of("skeleton_demoman","firelight")) {
            String id="born_in_chaos_v1:"+suffix;
            assertRejectedEverywhere(spec,id);
        }
        // P1 batch (2026-12-14): siamese and phantom creepers left quarantine under the family
        // model, but the boss pool still rejects them because neither is boss-eligible.
        for(String suffix:List.of("siamese_skeletons","phantom_creeper")) {
            String id="born_in_chaos_v1:"+suffix;
            assertRejectedEverywhere(spec,id);
            assertTrue(EncounterPolicy.reviewedRole("melee",id),"P1 family mob is melee-eligible: "+id);
            assertFalse(EncounterPolicy.reviewedRole("boss",id),"family mobs never head a boss role: "+id);
        }
        // P2 batch (2026-12-14): nightmare stalker and restless spirit left quarantine under
        // the daylight-vanish guards; the boss pool still rejects them as melee-only mobs.
        for(String suffix:List.of("nightmare_stalker","restless_spirit")) {
            String id="born_in_chaos_v1:"+suffix;
            assertRejectedEverywhere(spec,id);
            assertTrue(EncounterPolicy.reviewedRole("melee",id),"P2 spirit is melee-eligible: "+id);
            assertFalse(EncounterPolicy.reviewedRole("boss",id),"spirits never head a boss role: "+id);
        }
        assertFalse(EncounterPolicy.reviewedRole("ranged",BossEncounter.CALLER));
    }

    private static void assertRejectedEverywhere(DungeonSpec spec,String id) {
        var json=DungeonSpecJson.write(spec);
        var pool=json.getAsJsonObject("encounter_budget").getAsJsonObject("5").getAsJsonObject("roles")
                .getAsJsonObject("boss").getAsJsonArray("entities");
        pool.set(0,new com.google.gson.JsonPrimitive(id));
        assertThrows(IllegalArgumentException.class,()->DungeonSpecJson.read(spec.id(),json));
        var saved=DungeonSpecJson.readSnapshot(spec.id(),json);
        assertEquals(List.of(id),saved.encounterBudget().get(5).role("boss").entities());
        assertThrows(IllegalArgumentException.class,()->EncounterPolicy.validateBudget(saved.encounterBudget().get(5)));
        assertThrows(IllegalArgumentException.class,()->EncounterBudget.select(saved.encounterBudget().get(5),42,0,5));
    }

    @Test void completionPersistsOnceWithoutChangingTheSelection() {
        var gate=AcceptanceFixtures.all().stream().filter(f->f.id().equals("camp_boss")).findFirst().orElseThrow();
        var record=gate.record(new PortalRecord.Site("minecraft:overworld",1,67,1),20261104);
        var arrival=new PortalRecord.Site("dimdoors:dungeon_pockets",10,70,10);
        record.reserve(record.selection().content().target(),new PortalRecord.Destination(
                arrival.dimension(),2,new BlockBounds(0,0,0,64,128,64),arrival));
        record.generationStarted();
        record.registerExit(arrival);
        record.generationComplete();
        var data=new dev.expedition.bridge.storage.ExpeditionSavedData();
        data.add(record);
        String key=BossEncounter.encounterId(0);
        assertTrue(record.recordBossDefeat(key));
        var loaded=dev.expedition.bridge.storage.ExpeditionSavedData.load(data.save(new net.minecraft.nbt.CompoundTag())).get(record.id());
        assertEquals(record.selection(),loaded.selection());
        assertFalse(loaded.recordBossDefeat(key));
        assertEquals(Set.of(key),loaded.defeatedBosses());
    }

    @Test void defeatRequiresActualRemovalOfTheLastPhase() {
        String root=BossEncounter.CALLER, last=BossEncounter.STAGE_TWO;
        assertFalse(BossEncounter.terminal(root,root,true,true));
        assertFalse(BossEncounter.terminal(root,last,false,true));
        assertFalse(BossEncounter.terminal(root,last,true,false));
        assertFalse(BossEncounter.terminal(root,"minecraft:zombie",true,true));
        assertTrue(BossEncounter.terminal(root,last,true,true));
        assertTrue(BossEncounter.terminal("born_in_chaos_v1:fallen_chaos_knight",
                "born_in_chaos_v1:fallen_chaos_knight",true,true));
        assertNull(BossEncounter.encounterIdFromTag(BossEncounter.TAG_PREFIX+"budget_boss_-1"));
    }
}
