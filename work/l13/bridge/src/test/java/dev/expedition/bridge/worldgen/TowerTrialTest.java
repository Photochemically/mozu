package dev.expedition.bridge.worldgen;

import dev.expedition.bridge.diagnostics.DevelopmentWorldGate;
import dev.expedition.bridge.domain.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.bridge.domain.SourceDimensions.OVERWORLD;
import static dev.expedition.bridge.domain.TowerRoutes.*;

class TowerTrialTest {
    private static final String FOREST="born_in_chaos_v1:dark_tower_forest";
    private static final String ON="{\"schema\":1,\"mode\":\"redirect\"}";

    @Test void bothMarkersRequiredAndNoImplicitActivation(@TempDir Path root) throws Exception {
        var file=root.resolve(TowerTrial.FILE);
        assertNull(TowerTrial.read(root));
        Files.writeString(file,ON);
        assertThrows(IllegalStateException.class,()->TowerTrial.read(root));
        Files.writeString(root.resolve(DevelopmentWorldGate.FILE),
                "{\"schema\":1,\"purpose\":\"l13_disposable_acceptance\",\"allow_test_entrances\":true}");
        assertEquals(TowerTrial.Mode.REDIRECT,TowerTrial.read(root));
        Files.writeString(file,ON.replace("redirect","observe"));
        assertEquals(TowerTrial.Mode.OBSERVE,TowerTrial.read(root));
        for(String invalid:List.of("x".repeat(1025),ON.replace("redirect","all"),
                ON.replace("1","1.1"),ON.replace("1","\"1\""),ON.replace("1","1,\"all\":true"),
                ON.replace("1","1,\"schema\":1"),ON.replace("1","1,\"mode\":\"observe\""))) {
            Files.writeString(file,invalid);
            assertThrows(IllegalArgumentException.class,()->TowerTrial.read(root));
        }
    }

    private TowerTrial redirect(){return new TowerTrial(TowerTrial.Mode.REDIRECT,EnumSet.allOf(TowerRoutes.class));}

    @Test void nineExactIdsSixExistingGatesNoNewDrawTicketsOrDuplicateIdentities() {
        var trial=redirect();
        var gates=new HashSet<String>();
        var ids=new HashSet<String>();
        for(var family:values()) {
            var gate=TowerRouting.fixture(family);
            assertTrue(gates.add(gate.id()));
            assertThrows(IllegalArgumentException.class,()->new DungeonCatalog(true,List.of(family.destination),List.of(1,1,1,1,1)));
            var pos=new PortalRecord.Site(OVERWORLD,-345,119,1225);
            var expected=gate.record(pos,gate.defaultSeed());
            for(String source:family.sources) {
                assertTrue(ids.add(source));
                assertNull(trial.deniedRoute(OVERWORLD,source));
                assertTrue(trial.beforeWrite(OVERWORLD,source,-20,78));
                assertEquals(family,trial.deniedRoute(OVERWORLD,source));
                var canonical=TowerRouting.fixture(trial.deniedRoute(OVERWORLD,source));
                var record=canonical.record(pos,canonical.defaultSeed());
                assertEquals(expected.id(),record.id());
                assertEquals(expected.selection(),record.selection());
                assertEquals(family==DARK,BossEncounter.tower(record));
            }
        }
        assertEquals(6,gates.size());
        assertEquals(9,ids.size());
        assertEquals(DARK,find(OVERWORLD,FOREST));
        assertEquals(BicPilot.DARK_TOWER.target,find(OVERWORLD,FOREST).destination.target());
    }

    @Test void functionalBuildingsAndOtherDimensionsNeverRoutedEvenAfterRealDenial() {
        var trial=redirect();
        for(String id:List.of("minecraft:village_plains","lostcities:city","immersiveengineering:engineers_house",
                "born_in_chaos_v1:farm","born_in_chaos_v1:clown_caravan_plains","born_in_chaos_v1:firewell",
                "born_in_chaos_v1:grave_memesus","born_in_chaos_v1:dark_tower",FOREST+"_copy","other:dark_tower_forest",
                "apotheosis:tower_other","dimdoors:enclosed_gateway","dungeons_arise:keep_kayra"))
            assertFalse(trial.beforeWrite(OVERWORLD,id,4,-8));
        assertTrue(trial.beforeWrite(OVERWORLD,FOREST,-20,78));
        for(String dimension:List.of(SourceDimensions.NETHER,SourceDimensions.END,"lostcities:lostcity",
                "dimdoors:dungeon_pockets","dimdoors:personal_pockets","custom:overworld")) {
            assertFalse(trial.beforeWrite(dimension,FOREST,-20,78));
            assertNull(trial.deniedRoute(dimension,FOREST));
        }
        assertEquals(1,trial.snapshot().getAsJsonObject("sources").getAsJsonObject(FOREST).get("validStarts").getAsInt());
    }

    @Test void observationReportsValidStartsButNeverUnlocksRedirection() {
        var trial=new TowerTrial(TowerTrial.Mode.OBSERVE,Set.of(DARK));
        assertFalse(trial.beforeWrite(OVERWORLD,FOREST,-20,78));
        var row=trial.snapshot().getAsJsonObject("sources").getAsJsonObject(FOREST);
        assertEquals(1,row.get("validStarts").getAsInt());
        assertEquals(0,row.get("suppressedStarts").getAsInt());
        assertEquals("[[-20,78]]",row.get("lastStartChunks").toString());
        assertNull(trial.deniedRoute(OVERWORLD,FOREST));
    }

    @Test void failedFamilyAndExpiredChecksLeaveNaturalStartsIntact() {
        var trial=new TowerTrial(TowerTrial.Mode.REDIRECT,Set.of(DARK));
        assertFalse(trial.beforeWrite(OVERWORLD,LOOKOUT.sources.get(0),3,9));
        assertNull(trial.deniedRoute(OVERWORLD,LOOKOUT.sources.get(0)));
        assertTrue(trial.beforeWrite(OVERWORLD,FOREST,0,0));
        trial.expire();
        assertFalse(trial.beforeWrite(OVERWORLD,FOREST,1,1));
        assertTrue(trial.snapshot().get("expired").getAsBoolean());
        assertNull(trial.deniedRoute(OVERWORLD,FOREST));
        assertNull(redirect().deniedRoute(OVERWORLD,FOREST));
    }

    @Test void concurrentChunksKeepBoundedSamplesAndExactCounts() throws Exception {
        var trial=redirect();
        var workers=Executors.newFixedThreadPool(4);
        try {
            var tasks=new ArrayList<Future<Boolean>>();
            for(int n=0;n<256;n++) {
                int i=n;
                tasks.add(workers.submit(()->trial.beforeWrite(OVERWORLD,FOREST,i,-i)));
            }
            for(var task:tasks)assertTrue(task.get(10,TimeUnit.SECONDS));
        } finally {workers.shutdownNow();}
        var row=trial.snapshot().getAsJsonObject("sources").getAsJsonObject(FOREST);
        assertEquals(256,row.get("validStarts").getAsInt());
        assertEquals(256,row.get("suppressedStarts").getAsInt());
        assertEquals(TowerTrial.HISTORY,row.getAsJsonArray("lastStartChunks").size());
    }
}
