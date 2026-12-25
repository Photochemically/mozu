package dev.expedition.bridge.worldgen;

import com.google.gson.*;
import dev.expedition.bridge.content.*;
import dev.expedition.bridge.diagnostics.DevelopmentWorldGate;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.storage.PortalNbt;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class RoutingPairTest {
    private final UUID id=UUID.randomUUID();
    private String marker(Path root,String side){
        var obj=new JsonObject();
        obj.addProperty("format","mozu_v11_pair_1");
        obj.addProperty("pair",id.toString());
        obj.addProperty("world",root.getFileName().toString());
        obj.addProperty("seed",Long.toString(Long.MIN_VALUE));
        obj.addProperty("side",side);
        return obj.toString();
    }
    @Test void aClosedSingleSaveMarkerCannotActOnAnotherSave(@TempDir Path root)throws Exception{
        assertNull(RoutingPair.read(root,42,false,true));
        var file=root.resolve(RoutingPair.FILE);
        var input=marker(root,"routed");
        Files.writeString(file,input);
        assertThrows(IllegalStateException.class,()->RoutingPair.read(root,Long.MIN_VALUE,true,false));
        Files.writeString(root.resolve(DevelopmentWorldGate.FILE),
                "{\"schema\":1,\"purpose\":\"l13_disposable_acceptance\",\"allow_test_entrances\":true}");
        assertEquals(new RoutingPair(id,true),RoutingPair.read(root,Long.MIN_VALUE,true,false));
        Files.writeString(file,input.replace("pair_1","pair_2"));
        assertEquals(new RoutingPair(id,true,true),RoutingPair.read(root,Long.MIN_VALUE,true,false));
        Files.writeString(file,marker(root,"control").replace("pair_1","pair_2"));
        assertEquals(new RoutingPair(id,false,true),RoutingPair.read(root,Long.MIN_VALUE,true,false));
        Files.writeString(file,input.replace("pair_1","pair_3"));
        assertThrows(IllegalArgumentException.class,()->RoutingPair.read(root,Long.MIN_VALUE,true,false));
        Files.writeString(file,input);
        assertThrows(IllegalArgumentException.class,()->RoutingPair.read(root,42,true,false));
        assertThrows(IllegalArgumentException.class,()->RoutingPair.read(root,Long.MIN_VALUE,false,false));
        assertThrows(IllegalArgumentException.class,()->RoutingPair.read(root,Long.MIN_VALUE,true,true));
        for(String bad:List.of(marker(root.resolve("other"),"routed"),marker(root,"catalog"),input+" {}",
                input.replace("{","{\"side\":\"control\","),input.replace("\"routed\"","true"),"x".repeat(2049))){
            Files.writeString(file,bad);
            assertThrows(Exception.class,()->RoutingPair.read(root,Long.MIN_VALUE,true,false));
        }
        Files.writeString(file,marker(root,"control"));
        assertFalse(RoutingPair.read(root,Long.MIN_VALUE,true,false).routed());
        Files.writeString(root.resolve(TowerTrial.FILE),"{}");
        assertThrows(IllegalArgumentException.class,()->RoutingPair.read(root,Long.MIN_VALUE,true,false));
    }
    private static DungeonCatalog closed()throws Exception{
        var dir=Path.of("src/main/resources/data/expedition_bridge/expedition_dungeons");
        var settings=JsonParser.parseString(Files.readString(dir.resolve("settings.json"))).getAsJsonObject();
        assertFalse(settings.get("enabled").getAsBoolean());
        var entries=new ArrayList<DungeonSpec>();
        try(var files=Files.list(dir)){
            for(var f:files.toList()){
                var name=f.getFileName().toString();
                if(!name.endsWith(".json")||Set.of("mechanics.json","settings.json").contains(name))continue;
                entries.add(DungeonSpecJson.read("expedition_bridge:"+name.replace(".json",""),
                        JsonParser.parseString(Files.readString(f)).getAsJsonObject()));
            }
        }
        return new DungeonCatalog(false,entries,List.of(15,25,30,20,10),InstanceRespawnRoster.read(settings),
                ExclusivePools.read(settings),MechanicRegistry.read(JsonParser.parseString(
                Files.readString(dir.resolve("mechanics.json"))).getAsJsonObject()));
    }
    @Test void exactFunctionsAndAllMemorialsInBothWorlds()throws Exception{
        var disabled=closed();
        var catalog=disabled.comparisonCopy();
        assertFalse(disabled.enabled());assertEquals(31,disabled.entries().size());
        assertEquals(51,catalog.entries().size());assertTrue(catalog.fields()&&catalog.routesPumpkin());
        assertThrows(IllegalStateException.class,catalog::comparisonCopy);
        assertThrows(IllegalStateException.class,DungeonCatalog.disabled()::comparisonCopy);
        String over=SourceDimensions.OVERWORLD,bic="born_in_chaos_v1:";
        for(boolean routed:List.of(false,true)){
            var trial=new TowerTrial(routed?TowerTrial.Mode.REDIRECT_SITES:TowerTrial.Mode.OBSERVE_SITES,
                    EnumSet.allOf(TowerRoutes.class),true);
            assertFalse(trial.beforeWrite(over,bic+"farm",-5,2));
            assertFalse(trial.beforeWrite(over,bic+"grave_other",0,0));
            for(var site:FieldTemplates.ALL.values()){
                if(site.house()){
                    assertTrue(CareerPiece.matches("immersiveengineering",site.path()));
                    assertFalse(CareerPiece.matches("other",site.path()));
                    continue;
                }
                assertEquals(routed,trial.beforeWrite(over,bic+site.id(),3,-4));
                assertFalse(trial.beforeWrite(SourceDimensions.NETHER,bic+site.id(),3,-4));
            }
            for(String path:List.of("greenwood_pub","merchant_campsite","monastery")){
                boolean consumed=NaturalGenerationRules.consumeValidDraw(routed,over,"dungeons_arise",path,catalog);
                assertEquals(routed,consumed);
                trial.observeWda(path,1,1,consumed,routed);
            }
            var json=trial.snapshot();assertEquals(20,json.getAsJsonObject("fieldSites").size());
            assertTrue(json.getAsJsonObject("fieldSites").getAsJsonObject(bic+"farm").get("functionalExemption").getAsBoolean());
            assertEquals(3,json.getAsJsonObject("wda").size());
            assertFalse(trial.beforeWrite(over,"minecraft:village_plains",0,2));
            trial.expire();assertFalse(trial.beforeWrite(over,bic+"gravecarrionexe",0,1));
        }
    }
    @Test void boundedObservationsAndUnchangedControls()throws Exception{
        var audit=new RoutingAudit(new RoutingPair(id,false),closed().comparisonCopy(),NaturalEntryPlan.Policy.defaults());
        audit.careers(5,0);
        assertThrows(IllegalArgumentException.class,()->audit.careers(5,1));
        for(int i=0;i<=RoutingAudit.HISTORY;i++)audit.fresh(i);
        assertFalse(audit.recent(0));assertTrue(audit.recent(1));
        assertFalse(audit.witnessed(1));
        for(int i=0;i<=RoutingAudit.HISTORY;i++)audit.generating(i);
        assertFalse(audit.witnessed(0));assertTrue(audit.witnessed(1));
        audit.generating(-77);assertFalse(audit.recent(-77));assertTrue(audit.witnessed(-77));
    }
    @Test void settlementPadsInReportAreTheOnesAllowedByThisSeed()throws Exception{
        var catalog=closed().comparisonCopy();
        var plan=new NaturalEntryPlan(-9303127,NaturalEntryPlan.Policy.defaults().forSettlements());
        for(int i=-100;i<100;i++)for(var c:plan.region(i,0)){
            var pads=plan.settlementPads(c);
            if(pads.isEmpty()||c.type().kind==PortalKind.GOLD)continue;
            var p=pads.get(0);
            var record=new PortalRecord(c.id(),c.type(),c.type().naturalTier(c.contentSeed()),
                    new PortalRecord.Site(c.dimension(),p.x(),64,p.z()),c.contentSeed());
            record.selectContent(catalog.select(record));
            var row=RoutingAudit.proposal(catalog,plan,c,PortalNbt.read(PortalNbt.write(record)));
            assertTrue(row.get("matches").getAsBoolean());
            var list=row.getAsJsonArray("pads");
            assertEquals(pads.size(),list.size());
            assertEquals(NaturalEntryPlan.padCode(p),list.get(0).getAsInt());
            var other=new PortalRecord(c.id(),c.type(),c.type().naturalTier(c.contentSeed()),
                    new PortalRecord.Site(c.dimension(),p.x()+16,64,p.z()),c.contentSeed());
            assertFalse(RoutingAudit.proposal(catalog,plan,c,other).get("matches").getAsBoolean());
            return;
        }
        fail("no extended choices");
    }
    @Test void surfaceFallbacksKeepContentSpacingAndStableIdentitiesAcrossNegativeChunks()throws Exception{
        var catalog=closed().comparisonCopy();
        var plan=new NaturalEntryPlan(-9303127,NaturalEntryPlan.Policy.defaults());
        var choices=new ArrayList<NaturalEntryPlan.Candidate>();
        var types=EnumSet.noneOf(NaturalEntryPlan.Type.class);
        int moved=0,draws=0;
        var doors=new TreeMap<String,Integer>();
        var jobs=new TreeMap<String,Integer>();
        var maps=new TreeSet<String>();
        var tiers=new TreeMap<Integer,Integer>();
        for(int x=-12;x<=12;x++)for(int z=-12;z<=12;z++)for(var c:plan.region(x,z)){
            draws++;
            var options=plan.surfaceOptions(c);
            assertEquals(plan.survivesSpacing(c),!options.isEmpty());
            if(options.isEmpty())continue;
            assertEquals(c,options.get(0));assertTrue(options.size()<=5);
            var spot=options.get(options.size()-1);
            if(!c.equals(spot))moved++;
            assertEquals(c.id(),spot.id());assertEquals(c.contentSeed(),spot.contentSeed());
            assertEquals(c.facing(),spot.facing());assertEquals(c.type(),spot.type());
            assertEquals(c.chunkX(),spot.chunkX());assertEquals(c.chunkZ(),spot.chunkZ());
            assertTrue((spot.x()&15)>=2&&(spot.x()&15)<=13&&(spot.z()&15)>=2&&(spot.z()&15)<=13);
            for(var prior:choices)assertFalse(NaturalEntryPlan.tooClose(prior.x(),prior.z(),spot.x(),spot.z(),48));
            choices.add(spot);types.add(c.type());
            var p=new PortalRecord(c.id(),c.type(),c.type().naturalTier(c.contentSeed()),
                    new PortalRecord.Site(c.dimension(),spot.x(),63,spot.z()),c.contentSeed());
            if(c.type().kind!=PortalKind.GOLD)p.selectContent(catalog.select(p));
            var row=RoutingAudit.proposal(catalog,plan,c,PortalNbt.read(PortalNbt.write(p)));
            assertTrue(row.get("matches").getAsBoolean());
            assertEquals(c.type()==NaturalEntryPlan.Type.CHERRY,row.has("job"));
            doors.merge(c.type().name(),1,Integer::sum);
            if(row.has("job"))jobs.merge(row.get("job").getAsString(),1,Integer::sum);
            if(c.type().kind!=PortalKind.GOLD){
                maps.add(row.get("predictedMap").getAsString());
                tiers.merge(row.get("predictedTier").getAsInt(),1,Integer::sum);
            }
        }
        assertEquals(7,types.size());assertTrue(moved>500);
        assertEquals(Set.copyOf(FieldEdition.JOBS),jobs.keySet());
        assertEquals(Set.of(1,2,3,4,5),tiers.keySet());
        System.out.println("Layout sample "+new com.google.gson.Gson().toJson(Map.of(
                "regions",625,"draws",draws,"spaced",choices.size(),"alternateAvailable",moved,
                "doors",doors,"jobs",jobs,"maps",maps.size(),"tiers",tiers)));
        var other=new NaturalEntryPlan(1,NaturalEntryPlan.Policy.defaults(),SourceDimensions.NETHER);
        assertThrows(IllegalArgumentException.class,()->other.surfaceOptions(other.region(0,0).get(0)));
    }

    @Test void farmObservationsAreBoundedByOriginAndSession(){
        var audit=new SettlementAudit();
        var pos=new net.minecraft.core.BlockPos(1380,73,6692);
        var a=new FarmSite(pos,net.minecraft.world.level.block.Rotation.NONE);
        var b=new FarmSite(pos,net.minecraft.world.level.block.Rotation.CLOCKWISE_90);
        for(int i=0;i<9;i++)audit.farmer(a,java.util.UUID.randomUUID(),i,"TICK",pos);
        assertEquals(8,audit.events(a).size());
        assertEquals(1,audit.events(a).get(0).time());
        assertTrue(audit.events(b).isEmpty());
        assertTrue(new SettlementAudit().events(a).isEmpty());
    }
}
