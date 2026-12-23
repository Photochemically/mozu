package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.BoardingRouteSearch.Cell;
import dev.expedition.bridge.domain.BuildingBudget.*;
import dev.expedition.bridge.domain.TechSupplies.Site;
import dev.expedition.bridge.diagnostics.AcceptanceFixtures;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.Rotation;
import org.junit.jupiter.api.Test;
import static dev.expedition.bridge.content.wda.WdaTemplateFixture.*;
import static org.junit.jupiter.api.Assertions.*;

class MiningPocketTest {
    private static final WdaStructurePlanner.Environment ENV=new WdaStructurePlanner.Environment(
            64,10,6,12,IslandPlan.Surface.ROCK,0,false,DungeonSpec.EntryMode.START_ROOM);
    private static List<Placed> assemble(Map<String,Template> all,String start,Rotation rot){
        var root=new Placed(all.get(start+"_0"),new BlockPos(-131,5,371),rot);
        var parts=new ArrayList<Placed>();
        parts.add(root);
        parts.add(connect(root,root.template().joint("mining_system_main_1",Direction.WEST),all.get("straight_0"),Direction.EAST));
        if(start.equals("turn")){
            parts.add(connect(root,root.template().joint("mining_system_main_1",Direction.SOUTH),all.get("straight_0"),Direction.EAST));
        }else{
            parts.add(connect(root,root.template().joint("mining_system_main_0",Direction.EAST),all.get("turn_0"),Direction.WEST));
        }
        if(start.equals("triple")){
            parts.add(connect(root,root.template().joint("mining_system_main_1",Direction.NORTH),all.get("descent_0"),Direction.EAST));
        }
        int i=0;
        for(var piece:List.copyOf(parts)){
            for(var b:piece.template().blocks())if(b.data().getString("target").equals("dungeons_arise:spawner"))
                parts.add(connect(piece,b,all.get("spawner_skeleton_"+(i++%4)),Direction.DOWN));
        }
        return parts;
    }
    private static MiningLayout inspect(List<Placed> parts){
        return MiningLayout.inspect(parts.stream().map(Placed::piece).toList(),ENV);
    }
    private static MiningWalk.Result walk(MiningLayout layout,Terrain world){
        var route=new MiningWalk(layout,world::at);
        int n=1;
        while(!route.advance())assertTrue(++n<=layout.receipt.rails());
        var result=route.finish();
        assertEquals(layout.receipt.rails(),n);
        return result;
    }
    @Test void allFourStartingTemplatesWithDifferentRotationsSupportThreeDryDoorsAndOneSiding() throws Exception{
        var all=templates("mining_system");
        assertEquals(8,all.size());
        for(String root:List.of("descent","triple","straight","turn"))for(var rot:Rotation.values()){
            var parts=assemble(all,root,rot);
            var layout=inspect(parts);
            var world=new Terrain(parts);
            var rock=new IslandPlan(world.island.building(),FoundrySite.roof(world.island.building()),10,6,12,IslandPlan.Surface.ROCK);
            InteriorRoom.requireRockCover(rock);
            assertEquals(layout.receipt.segments()+layout.receipt.cages(),parts.size());
            for(var f:layout.features){
                String id=world.placed.get(MiningWalk.cell(f.pos())).id();
                assertEquals("minecraft:"+(f.kind().equals("cage")?"spawner":f.kind().equals("bubble_base")?"magma_block":f.kind()),id);
            }
            for(var s:layout.stops){
                assertTrue(InteriorSiteSearch.clearPlatform(MiningWalk.cell(s.gate().pos()),world::at));
                assertTrue(MiningWalk.approach(world::at,s.berth()));
            }
            var r=walk(layout,world);
            assertEquals(layout.stops.get(0).gate().pos(),r.gates().get(0));
            assertEquals(3,new HashSet<>(r.gates()).size());
            assertTrue(r.gates().stream().allMatch(p->p.distManhattan(r.cart())>=6));
            assertEquals(layout.receipt.descent()*7,r.high()-r.low());
            if(layout.receipt.descent()>0)assertTrue(r.gates().stream().map(BlockPos::getY).distinct().count()>=2);
            assertEquals(r,walk(layout,world));
            var moved=layout.move(-80,53,61);
            assertEquals(layout.receipt,moved.receipt);
            assertEquals(r.gates().get(0).offset(-80,53,61),moved.stops.get(0).gate().pos());
        }
    }
    @Test void everyCompatiblePairOfRealSocketsMeetsOnDryTrackInBothDirections() throws Exception{
        var all=templates("mining_system");
        int checks=0;
        for(var t:all.values())for(var b:t.blocks()){
            if(!b.data().getString("pool").endsWith("mining_system_main"))continue;
            for(var child:all.values())for(var inlet:child.blocks()){
                if(!inlet.data().getString("name").equals(b.data().getString("target")))continue;
                var facing=Direction.byName(inlet.props().getString("orientation").split("_")[0]);
                for(var rotation:Rotation.values()){
                    var parent=new Placed(t,new BlockPos(-315,-27,101),rotation);
                    var next=connect(parent,b,child,facing);
                    var left=parent.at(b.pos()).below();var right=next.at(inlet.pos()).below();
                    assertEquals(1,left.distManhattan(right));assertEquals(left.getY(),right.getY());
                    assertTrue(t.blocks().stream().anyMatch(q->q.id().endsWith("rail")&&q.pos().equals(b.pos().below())));
                    assertTrue(child.blocks().stream().anyMatch(q->q.id().endsWith("rail")&&q.pos().equals(inlet.pos().below())));
                    checks++;
                }
            }
        }
        assertEquals(144,checks);
    }
    @Test void missingSupportFloodsAndLowCeilingsBlockTheActualRailRoute() throws Exception{
        var parts=assemble(templates("mining_system"),"descent",Rotation.NONE);
        var layout=inspect(parts);
        var world=new Terrain(parts);
        var p=parts.get(0).at(new BlockPos(21,13,19));
        for(int y=-1;y<=2;y++){
            world.blocked.add(MiningWalk.cell(p.offset(0,y,0)));
            assertThrows(IllegalStateException.class,()->walk(layout,world));
            world.blocked.clear();
        }
        var pos=MiningWalk.cell(p);
        var original=world.placed.put(pos,new State("minecraft:water",new CompoundTag(),null,new CompoundTag()));
        assertThrows(IllegalStateException.class,()->walk(layout,world));
        world.placed.put(pos,original);
        world.blocked.add(MiningWalk.cell(layout.stops.get(0).gate().pos()));
        assertThrows(IllegalStateException.class,()->walk(layout,world));
    }
    @Test void noDetachedExitsAndNoSpuriousOrOverlappingPieces() throws Exception{
        var parts=assemble(templates("mining_system"),"straight",Rotation.CLOCKWISE_90);
        var p=parts.get(1);
        parts.set(1,new Placed(p.template(),p.origin().offset(-100,0,100),p.rotation()));
        assertThrows(IllegalStateException.class,()->walk(inspect(parts),new Terrain(parts)));
        assertThrows(IllegalArgumentException.class,()->inspect(parts.subList(0,2)));
        parts.add(parts.get(0));
        assertThrows(IllegalArgumentException.class,()->inspect(parts));
    }
    private static PortalRecord build(int tier){
        var gate=AcceptanceFixtures.withSiteCases().stream().filter(f->f.id().equals("mining_"+tier)).findFirst().orElseThrow();
        var p=gate.record(new PortalRecord.Site(SourceDimensions.OVERWORLD,0,64,0),gate.defaultSeed());
        assertTrue(MiningSite.selected(p.selection().content()));
        var dim=TechSupplies.DIMENSION;
        var start=new PortalRecord.Site(dim,1,64,1);
        p.reserve(p.selection().content().target(),new PortalRecord.Destination(dim,18,new BlockBounds(-10,0,-10,180,120,20),start));
        p.generationStarted();p.resolveWdaStartRoomArrival(new PortalRecord.Site(dim,3,65,3));
        return p;
    }
    @Test void fixedGatesUseAnOriginalDescentFirstDraw() throws Exception{
        try(var zip=new java.util.zip.ZipFile(JAR.toFile())){
            var start=json(zip,"data/dungeons_arise/worldgen/structure/mining_system.json");
            assertEquals(5,start.getAsJsonObject("start_height").get("absolute").getAsInt());
            var pool=json(zip,"data/dungeons_arise/worldgen/template_pool/underworld/mining_system/mining_system_main.json");
            var draws=new ArrayList<String>();
            for(var value:pool.getAsJsonArray("elements")){
                var element=value.getAsJsonObject();
                draws.addAll(Collections.nCopies(element.get("weight").getAsInt(),
                        element.getAsJsonObject("element").get("location").getAsString()));
            }
            for(var f:AcceptanceFixtures.withSiteCases())if(f.id().startsWith("mining_")){
                var rng=new net.minecraft.world.level.levelgen.WorldgenRandom(new net.minecraft.world.level.levelgen.LegacyRandomSource(0));
                rng.setLargeFeatureSeed(f.defaultSeed(),0,0);
                Rotation.getRandom(rng);
                assertTrue(draws.get(rng.nextInt(draws.size())).endsWith("mining_system_descent_0"));
            }
        }
    }
    @Test void fiveGateChoicesAndFreightIdsSurviveReload(){
        var data=new dev.expedition.bridge.storage.ExpeditionSavedData();
        var ids=new HashSet<UUID>();
        for(var f:AcceptanceFixtures.withSiteCases())if(f.id().startsWith("mining_")){
            var p=f.record(new PortalRecord.Site(SourceDimensions.OVERWORLD,f.door().tier*8,64,0),42);
            data.add(p);
            var copy=dev.expedition.bridge.storage.ExpeditionSavedData.load(data.save(new CompoundTag())).get(p.id());
            assertEquals(p.selection(),copy.selection());
            assertEquals(MiningCart.id(p.id()),MiningCart.id(copy.id()));
            ids.add(MiningCart.id(p.id()));
        }
        assertEquals(5,ids.size());
        assertFalse(TierCatalog.eligible(MiningSite.TARGET,FoundryBudget.ROOT+"normal"));
    }
    @Test void firstOpenAndReverseOrderKeepOneFreightDebitThroughNbtReload() throws Exception{
        var r=new MiningReceipt(1,1,0,1,3);
        for(int tier=1;tier<=5;tier++)for(boolean reverse:List.of(false,true)){
            var p=build(tier);
            var a=new GemLedger.Account(p,new GemBudget.Rules(15,true));
            var ledger=new GemLedger();
            var sites=new ArrayList<Site>();
            for(var table:r.tables().entrySet())for(int i=0;i<table.getValue();i++){
                var site=new Site(sites.size(),70,3,table.getKey());
                sites.add(site);
                assertTrue(a.stamp(p,site,27,new CompoundTag()));
            }
            a.endow(r.endow(tier));
            assertTrue(ledger.register(a));p.generationComplete();
            int cap=TierCatalog.units(p.structureId(),tier,sites.size());
            assertEquals(cap-r.supplies(tier).cost36(),a.remainingUnits());
            if(reverse)Collections.reverse(sites);
            for(var site:sites){
                var claim=ledger.open(p,site,27,p.id(),0);
                var held=claim.hold(List.of(new Line(new Offer(Group.BULK,36,0,0,false),64))).held();
                claim.finish(false,held);
                var restored=GemLedger.load(GemLedgerTest.round(ledger.save(new CompoundTag())));
                assertEquals(ledger.snapshot(p),restored.snapshot(p));
                assertEquals(r.snapshot(tier),restored.snapshot(p).getAsJsonObject("mining"));
                assertTrue(restored.snapshot(p).get("remaining36").getAsInt()>=0);
                ledger=restored;
                assertEquals(GemBudget.Decision.REPLAY,ledger.open(p,site,27,p.id(),0).decision);
            }
            var corrupt=ledger.save(new CompoundTag());
            corrupt.getList("Accounts",10).getCompound(0).getCompound("InitialV1").putInt("Stock36",0);
            assertThrows(IllegalArgumentException.class,()->GemLedger.load(corrupt));
        }
    }
    @Test void wrongTableMixEvenWithSameNumberOfSignedSitesFails(){
        var p=build(3);var a=new GemLedger.Account(p,new GemBudget.Rules(15,true));
        var r=new MiningReceipt(1,1,0,1,0);
        for(int i=0;i<10;i++)assertTrue(a.stamp(p,new Site(i,70,3,MiningSite.BARREL),11,new CompoundTag()));
        a.endow(r.endow(3));
        assertThrows(IllegalArgumentException.class,()->new GemLedger().register(a));
        assertThrows(IllegalArgumentException.class,()->new MiningReceipt(1,1,1,0,5));
        assertThrows(IllegalArgumentException.class,()->new MiningReceipt(1,1,2,1,0));
        assertThrows(IllegalArgumentException.class,()->MiningReceipt.load(new CompoundTag()));
    }
    @Test void finiteOreRetainsEvenSharesAndLeavesRoomForOriginalTables(){
        for(int tier=1;tier<=5;tier++){
            var s=MiningSite.supplies(tier,1000,1000);
            assertTrue(s.cost36()<TierCatalog.units(MiningSite.TARGET,tier,1)/2);
            for(int total:new int[]{1,2,7,16,52,1000})for(int quota:new int[]{s.iron(),s.coal()}){
                int count=0;
                for(int i=0;i<total;i++)if(MiningSite.retain(i,total,Math.min(total,quota)))count++;
                assertEquals(Math.min(total,quota),count);
            }
            assertEquals(0,MiningSite.cap(tier,"minecraft:zombie"));
            assertEquals(new int[]{0,3,5,8,12}[tier-1],MiningSite.cap(tier,"minecraft:skeleton"));
        }
    }
    @Test void storageLootAndMixedDropsRespectExistingRarityAndPriceFloors(){
        assertSame(Offer.BLOCK,MiningSite.price(2,"minecraft:diamond",null,Offer.PASS));
        assertSame(Offer.BLOCK,MiningSite.price(2,"minecraft:diamond_pickaxe",null,Offer.PASS));
        assertSame(Offer.BLOCK,MiningSite.price(3,"minecraft:gold_ore",null,Offer.BLOCK));
        assertEquals(6*36,MiningSite.price(3,"minecraft:powered_rail",null,Offer.PASS).price());
        assertTrue(MiningSite.price(4,"minecraft:music_disc_chirp",null,Offer.PASS).price()>=180);
        assertEquals(9*36,MiningSite.price(3,"minecraft:iron_ore",null,Offer.PASS).price());
    }
}
