package dev.expedition.bridge.portal;

import com.google.gson.*;
import dev.expedition.bridge.content.DungeonSpecJson;
import dev.expedition.bridge.diagnostics.AcceptanceFixtures;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.storage.PortalNbt;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ReinforcementEventsTest {
    private static final String PUB="expedition_bridge:greenwood_pub";
    private static JsonObject pub() throws Exception {
        return JsonParser.parseString(Files.readString(Path.of(
                "src/main/resources/data/expedition_bridge/expedition_dungeons/greenwood_pub.json"))).getAsJsonObject();
    }
    private PortalRecord ready(String id) {
        var gate=AcceptanceFixtures.all().stream().filter(f->f.id().equals(id)).findFirst().orElseThrow();
        var p=gate.record(new PortalRecord.Site("minecraft:overworld",0,65,0),gate.defaultSeed());
        String dim="dimdoors:dungeon_pockets";
        p.reserve(p.selection().content().target(),new PortalRecord.Destination(dim,12,
                new BlockBounds(0,50,0,50,110,50),new PortalRecord.Site(dim,5,60,5)));
        p.registerExit(new PortalRecord.Site(dim,40,60,40));
        p.generationStarted();
        p.generationComplete();
        return p;
    }

    @Test void sizeAddsOnceAndNeverUnlocksHigherPools() throws Exception {
        var json=pub();
        for(var tier:List.of("4","5")) {
            var roles=json.getAsJsonObject("encounter_budget").getAsJsonObject(tier).getAsJsonObject("roles");
            roles.getAsJsonObject("melee").addProperty("cap",8);
            roles.getAsJsonObject("ranged").addProperty("cap",5);
        }
        for(var size:EncounterScale.values()) {
            json.addProperty("encounter_size",size.name());
            var spec=DungeonSpecJson.read(PUB,json);
            var configs=spec.encounterBudget();
            assertEquals(18+size.bonus(),configs.get(3).budget());
            assertEquals(24+size.bonus(),configs.get(4).budget());
            assertEquals(30+size.bonus(),configs.get(5).budget());
            assertEquals(36+size.bonus(),configs.get(5).battlePoints());
            assertEquals(Set.of("melee"),configs.get(2).roles().keySet());
            assertFalse(configs.get(3).roles().containsKey("elite"));
            assertFalse(configs.get(4).roles().containsKey("boss"));
            for(int tier=2;tier<=5;tier++)assertEquals(Math.max(0,tier-3),configs.get(tier).reinforcementWaves());
            for(int pass=0;pass<3;pass++) {
                var snapshot=DungeonSpecJson.write(spec);
                assertFalse(snapshot.has("encounter_size"));
                var copy=DungeonSpecJson.readSnapshot(PUB,snapshot);
                assertEquals(spec,copy);
                spec=copy;
            }
        }
        assertThrows(ArithmeticException.class,()->EncounterScale.X.opening(Integer.MAX_VALUE,4,0));
    }

    @Test void legacyBudgetRemainsFlatAndDoesNotAcquireWaves() throws Exception {
        var json=pub();
        json.remove("encounter_size");
        for(var t:json.getAsJsonObject("encounter_budget").entrySet()) {
            var cfg=t.getValue().getAsJsonObject();
            cfg.remove("battle_points");cfg.remove("reinforcement_waves");cfg.addProperty("budget",14);
        }
        var legacy=DungeonSpecJson.readSnapshot(PUB,json);
        for(var cfg:legacy.encounterBudget().values()) {
            assertEquals(14,cfg.budget());
            assertEquals(0,cfg.sizeBonus());
            assertEquals(0,cfg.reservePoints());
        }
        assertEquals(legacy,DungeonSpecJson.readSnapshot(PUB,DungeonSpecJson.write(legacy)));
    }

    @Test void invalidWavesPoolsAndCostsAreRejectedBeforeWorldAllocation() throws Exception {
        for(int tier=2;tier<=5;tier++) {
            var root=pub();
            root.getAsJsonObject("encounter_budget").getAsJsonObject(""+tier)
                    .addProperty("reinforcement_waves",EncounterScale.maxWaves(tier)+1);
            assertThrows(IllegalArgumentException.class,()->DungeonSpecJson.read(PUB,root));
        }
        var root=pub();
        var rows=root.getAsJsonObject("encounter_budget");
        rows.getAsJsonObject("3").getAsJsonObject("roles").add("elite",
                rows.getAsJsonObject("4").getAsJsonObject("roles").get("elite"));
        assertThrows(IllegalArgumentException.class,()->DungeonSpecJson.read(PUB,root));
        var wrong=pub();
        wrong.getAsJsonObject("encounter_budget").getAsJsonObject("5").getAsJsonObject("roles")
                .getAsJsonObject("ranged").addProperty("cost",1);
        assertThrows(IllegalArgumentException.class,()->DungeonSpecJson.read(PUB,wrong));
        var mixed=pub();
        mixed.getAsJsonObject("encounter_budget").getAsJsonObject("4").addProperty("budget",999);
        assertThrows(IllegalArgumentException.class,()->DungeonSpecJson.read(PUB,mixed));
    }

    @Test void twoPlayersShareDefeatsAndRestartCannotReplayAClaimedWave() {
        var p=ready("pub_v");
        UUID a=UUID.randomUUID(),b=UUID.randomUUID();
        p.entered(a);p.entered(b);
        var first=UUID.randomUUID();
        assertEquals(0,p.reinforcements().defeat(first,5,2));
        p=PortalNbt.read(PortalNbt.write(p));
        assertEquals(-1,p.reinforcements().defeat(first,5,2));
        assertEquals(1,p.reinforcements().defeat(UUID.randomUUID(),5,2));
        p.reinforcements().admitted(2); // only the skeleton made it
        p=PortalNbt.read(PortalNbt.write(p));
        assertEquals(1,p.reinforcements().claimed());
        assertEquals(2,p.reinforcements().spent());
        assertEquals(0,p.reinforcements().defeat(UUID.randomUUID(),5,2));
        assertEquals(2,p.reinforcements().defeat(UUID.randomUUID(),5,2));
        p=PortalNbt.read(PortalNbt.write(p)); // no new admission after an interrupted second wave
        assertEquals(-1,p.reinforcements().defeat(UUID.randomUUID(),5,2));
        assertEquals(1,p.reinforcements().joined());
        assertEquals(2,p.reinforcements().claimed());
        assertEquals(0,ready("pub_v").reinforcements().claimed());
    }

    @Test void capsApplyEvenToAnEmptyOrRejectedWave() {
        for(int tier=1;tier<=5;tier++) {
            var ledger=new ReinforcementLedger();
            for(int i=0;i<30;i++)ledger.defeat(UUID.randomUUID(),tier,EncounterScale.maxWaves(tier));
            assertEquals(tier==5?2:tier==4?1:0,ledger.claimed());
            assertEquals(0,ledger.spent());
            assertEquals(-1,ledger.defeat(UUID.randomUUID(),tier,3));
        }
        var low=ready("pub_iii");
        assertEquals(-1,low.reinforcements().defeat(UUID.randomUUID(),3,1));
        var p=ready("pub_iv");
        var ledger=p.reinforcements();
        assertThrows(IllegalStateException.class,()->ledger.admitted(1));
        ledger.defeat(UUID.randomUUID(),4,1);
        ledger.defeat(UUID.randomUUID(),4,1);
        ledger.admitted(1);ledger.admitted(2);
        assertThrows(IllegalStateException.class,()->ledger.admitted(1));
        var nbt=PortalNbt.write(p);
        nbt.getCompound("Reinforcements").putInt("Spent",4);
        assertThrows(IllegalArgumentException.class,()->PortalNbt.read(nbt));
    }

    @Test void foreignPocketEntrancesExitsAndClearedBossesCannotReceiveWaves() {
        var p=ready("pub_v");
        var inside=new BlockPos(20,60,20);
        assertTrue(ReinforcementEvents.owns(p,12,inside));
        assertFalse(ReinforcementEvents.owns(p,13,inside));
        assertFalse(ReinforcementEvents.owns(p,12,new BlockPos(-1,60,10)));
        assertFalse(ReinforcementEvents.owns(ready("pub_iii"),12,inside));
        assertFalse(ReinforcementEvents.awayFromDoors(p,new BlockPos(7,60,5)));
        assertFalse(ReinforcementEvents.awayFromDoors(p,new BlockPos(40,60,39)));
        assertTrue(ReinforcementEvents.awayFromDoors(p,inside));
        p.recordBossDefeat(BossEncounter.encounterId(0));
        assertFalse(ReinforcementEvents.owns(p,12,inside));
    }

    @Test void minionLaunchChecksTheWholeAirborneVolumeAndBothDoors() {
        var portal=ready("camp_mutant_creeper_iv");
        var open=new net.minecraft.world.phys.AABB(10.25,60.25,5.25,10.85,61.25,5.85);
        assertTrue(SpecialMobEvents.safeMinionBox(portal,open));
        assertTrue(SpecialMobEvents.safeMinionBox(portal,open.expandTowards(4.85,0,0)));
        assertFalse(SpecialMobEvents.safeMinionBox(portal,open.expandTowards(-2,0,0)));
        assertFalse(SpecialMobEvents.safeMinionBox(portal,open.move(30,0,34.5)));
        assertFalse(SpecialMobEvents.safeMinionBox(portal,open.move(40.25,0,0)));
        assertFalse(SpecialMobEvents.safeMinionBox(portal,open.move(0,50,0)));
        assertFalse(SpecialMobEvents.safeMinionBox(portal,open.expandTowards(Double.NaN,0,0).move(Double.NaN,0,0)));
    }
}
