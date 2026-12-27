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
    @Test void productionRejectsEveryTrialMarkerEvenWhenMalformed(@TempDir Path temp) throws Exception {
        TowerRouting.requireReleaseRoot(temp);
        for(var name:List.of(DevelopmentWorldGate.FILE,RoutingPair.FILE,TowerTrial.FILE)){
            var dir=Files.createTempDirectory(temp,"marker");
            Files.writeString(dir.resolve(name),"{");
            assertThrows(IllegalStateException.class,()->TowerRouting.requireReleaseRoot(dir));
        }
    }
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
        Files.writeString(file,ON.replace("redirect","observe_sites"));
        assertEquals(TowerTrial.Mode.OBSERVE_SITES,TowerTrial.read(root));
        Files.writeString(file,ON.replace("redirect","redirect_sites"));
        assertEquals(TowerTrial.Mode.REDIRECT_SITES,TowerTrial.read(root));
        for(String invalid:List.of("x".repeat(1025),ON.replace("redirect","all"),ON.replace("redirect","catalog"),
                ON.replace("1","1.1"),ON.replace("1","\"1\""),ON.replace("1","1,\"all\":true"),
                ON.replace("1","1,\"schema\":1"),ON.replace("1","1,\"mode\":\"observe\""))) {
            Files.writeString(file,invalid);
            assertThrows(IllegalArgumentException.class,()->TowerTrial.read(root));
        }
    }

    private TowerTrial redirect(){return new TowerTrial(TowerTrial.Mode.REDIRECT_SITES,EnumSet.allOf(TowerRoutes.class));}

    @Test void fifteenExactIdsTenGatesNoNewDrawTicketsOrDuplicateIdentities() {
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
        assertEquals(10,gates.size());
        assertEquals(15,ids.size());
        assertEquals(DARK,find(OVERWORLD,FOREST));
        assertEquals(BicPilot.DARK_TOWER.target,find(OVERWORLD,FOREST).destination.target());
    }

    @Test void functionalBuildingsAndOtherDimensionsNeverRoutedEvenAfterRealDenial() {
        var trial=redirect();
        for(String id:List.of("minecraft:village_plains","lostcities:city","immersiveengineering:engineers_house",
                "born_in_chaos_v1:farm","born_in_chaos_v1:clown_caravan_desert","born_in_chaos_v1:firewell_copy",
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

    @Test void eleventhCatalogCoversFifteenVerifiedStartsAndRetainsTheFarm(){
        var trial=new TowerTrial(TowerTrial.Mode.CATALOG_V11,EnumSet.allOf(TowerRoutes.class));
        var partial=new TowerTrial(TowerTrial.Mode.CATALOG_V11,EnumSet.complementOf(EnumSet.of(PUMPKIN)));
        assertTrue(trial.pumpkinCatalog()&&trial.darkCatalog()&&trial.fleetCatalog()&&trial.houndCatalog()&&trial.trappedCatalog());
        assertFalse(trial.beforeWrite(OVERWORLD,"born_in_chaos_v1:farm",0,0));
        int n=0;
        for(var route:TowerRoutes.values())for(String id:route.sources){
            assertTrue(trial.beforeWrite(OVERWORLD,id,0,0));
            assertEquals(route!=PUMPKIN,partial.beforeWrite(OVERWORLD,id,0,0));
            assertFalse(trial.beforeWrite(SourceDimensions.NETHER,id,0,0));
            assertFalse(trial.beforeWrite(SourceDimensions.END,id,0,0));
            assertNull(trial.deniedRoute(OVERWORLD,id));
            n++;
        }
        assertEquals(15,n);
        trial.expire();
        assertFalse(trial.beforeWrite(OVERWORLD,PUMPKIN.destination.target(),0,0));
    }
    @Test void fifthCatalogRedirectsTheThreeDarkStartsButNotTheAltar(){
        var full=new TowerTrial(TowerTrial.Mode.CATALOG_V5,EnumSet.allOf(TowerRoutes.class));
        var missing=new TowerTrial(TowerTrial.Mode.CATALOG_V5,Set.of());
        assertTrue(full.darkCatalog()&&full.fleetCatalog()&&full.trappedCatalog());
        int count=0;
        for(var route:TowerRoutes.values())for(var id:route.sources){
            assertFalse(missing.beforeWrite(OVERWORLD,id,1,2));
            assertFalse(full.beforeWrite(SourceDimensions.NETHER,id,1,2));
            assertEquals(route!=TowerRoutes.PUMPKIN,full.beforeWrite(OVERWORLD,id,1,2));
            if(route!=TowerRoutes.PUMPKIN)count++;
        }
        assertEquals(14,count);
    }
    @Test void fleetRedirectsBothLookoutAliasesOnlyAfterPreflight(){
        var full=new TowerTrial(TowerTrial.Mode.CATALOG_V4,EnumSet.allOf(TowerRoutes.class));
        var missing=new TowerTrial(TowerTrial.Mode.CATALOG_V4,Set.of());
        assertTrue(full.fleetCatalog());
        assertTrue(full.houndCatalog());
        for(var id:LOOKOUT.sources){
            assertTrue(full.beforeWrite(OVERWORLD,id,1,2));
            assertNull(full.deniedRoute(OVERWORLD,id));
            assertFalse(missing.beforeWrite(OVERWORLD,id,1,2));
            assertFalse(full.beforeWrite(SourceDimensions.NETHER,id,1,2));
        }
        for(var id:DARK.sources)assertFalse(full.beforeWrite(OVERWORLD,id,1,2));
        full.expire();
        assertFalse(full.beforeWrite(OVERWORLD,LOOKOUT.sources.get(0),1,2));
    }
    @Test void onlyVerifiedThirdCatalogCanRedirectMoundsAndNeverOtherDimensions(){
        var id=HOUNDS.sources.get(0);
        for(var mode:List.of(TowerTrial.Mode.CATALOG,TowerTrial.Mode.CATALOG_V2,TowerTrial.Mode.CATALOG_V3)){
            boolean v3=mode==TowerTrial.Mode.CATALOG_V3;
            var session=new TowerTrial(mode,EnumSet.allOf(TowerRoutes.class));
            assertEquals(v3,session.houndCatalog());
            assertEquals(v3,session.beforeWrite(OVERWORLD,id,3,9));
            assertFalse(session.beforeWrite(SourceDimensions.NETHER,id,3,9));
            assertFalse(session.beforeWrite(OVERWORLD,LOOKOUT.sources.get(0),3,9));
            assertNull(session.deniedRoute(OVERWORLD,id));
            session.expire();
            assertFalse(session.beforeWrite(OVERWORLD,id,3,9));
        }
        assertFalse(new TowerTrial(TowerTrial.Mode.CATALOG_V3,Set.of()).beforeWrite(OVERWORLD,id,3,9));
    }
    @Test void legacyModesDoNotExpandAndNewObservationNeverSuppresses() {
        for(var mode:List.of(TowerTrial.Mode.OBSERVE,TowerTrial.Mode.REDIRECT,TowerTrial.Mode.OBSERVE_SITES)) {
            var trial=new TowerTrial(mode,EnumSet.allOf(TowerRoutes.class));
            for(var route:List.of(CARAVAN,HOUNDS,PUMPKIN,FIREWELL))for(var id:route.sources) {
                assertFalse(trial.beforeWrite(OVERWORLD,id,9,-6));
                assertNull(trial.deniedRoute(OVERWORLD,id));
                assertFalse(redirect().beforeWrite(SourceDimensions.NETHER,id,9,-6));
            }
            assertEquals(mode==TowerTrial.Mode.OBSERVE_SITES?15:9,trial.snapshot().getAsJsonObject("sources").size());
        }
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

    @Test void catalogModeIsNotAFileModeOrADeveloperGateAndOnlyCoversFiveSources() {
        var trial=new TowerTrial(TowerTrial.Mode.CATALOG,EnumSet.allOf(TowerRoutes.class));
        for(var route:values())for(var id:route.sources) {
            assertEquals(Set.of(SPRUCE,LEAF,CARAVAN).contains(route),trial.beforeWrite(OVERWORLD,id,0,-1));
            assertNull(trial.deniedRoute(OVERWORLD,id));
        }
        assertEquals(5,trial.snapshot().getAsJsonObject("sources").size());
        trial.expire();
        assertFalse(trial.beforeWrite(OVERWORLD,SPRUCE.sources.get(0),3,4));
    }

    @Test void secondBatchRoutesOnlyEightVerifiedSourcesAndDoesNotExposeFixedGates() {
        var trial=new TowerTrial(TowerTrial.Mode.CATALOG_V2,EnumSet.allOf(TowerRoutes.class));
        assertTrue(trial.catalog()&&trial.trappedCatalog());
        for(var route:values())for(var id:route.sources) {
            assertEquals(Set.of(MAIN,SAND,SPRUCE,LEAF,CARAVAN,FIREWELL).contains(route),trial.beforeWrite(OVERWORLD,id,0,0));
            assertNull(trial.deniedRoute(OVERWORLD,id));
        }
        assertEquals(8,trial.snapshot().getAsJsonObject("sources").size());
    }

    @Test void wdaSamplesAreDistinctFromTowerDenialsAndExpireWithTheSession() {
        var trial=redirect();
        for(int i=0;i<26;i++)trial.observeWda("merchant_campsite",i,-i,false,false);
        trial.observeWda("illager_fort",9,1,true,false);
        trial.expire();
        trial.observeWda("merchant_campsite",9,1,false,true);
        var rows=trial.snapshot().getAsJsonObject("wda");
        var camp=rows.getAsJsonObject("dungeons_arise:merchant_campsite");
        assertTrue(camp.get("functionalExemption").getAsBoolean());
        assertEquals(26,camp.get("validStarts").getAsInt());
        assertEquals(0,camp.get("suppressedStarts").getAsInt());
        assertEquals(TowerTrial.HISTORY,camp.getAsJsonArray("lastStartChunks").size());
        assertEquals(1,rows.getAsJsonObject("dungeons_arise:illager_fort").get("suppressedStarts").getAsInt());
        var old=new TowerTrial(TowerTrial.Mode.OBSERVE,Set.of());
        old.observeWda("merchant_campsite",0,0,false,false);
        assertFalse(old.snapshot().has("wda"));
    }

    @Test void fieldDrawsKeepThePolicyAtTheTimeOfTheRoll(){
        var trial=redirect();
        for(String name:List.of("merchant_campsite","monastery","greenwood_pub")){
            trial.observeWda(name,3,7,true,true);
            var row=trial.snapshot().getAsJsonObject("wda").getAsJsonObject("dungeons_arise:"+name);
            assertEquals(1,row.get("fieldStarts").getAsInt());
            assertFalse(row.get("functionalExemption").getAsBoolean());
            trial.observeWda(name,-2,8,false,false);
            var mixed=trial.snapshot().getAsJsonObject("wda").getAsJsonObject("dungeons_arise:"+name);
            assertEquals(1,mixed.get("fieldStarts").getAsInt());
            assertEquals(2,mixed.get("validStarts").getAsInt());
        }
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
