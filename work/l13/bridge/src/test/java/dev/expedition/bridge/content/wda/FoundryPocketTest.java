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

class FoundryPocketTest {
    private static final WdaStructurePlanner.Environment ENV=new WdaStructurePlanner.Environment(
            64,10,6,12,IslandPlan.Surface.ROCK,0,false,DungeonSpec.EntryMode.START_ROOM);
    private static Cell local(Placed root,int x,int y,int z){
        var p=root.at(new BlockPos(x,y,z));return new Cell(p.getX(),p.getY(),p.getZ());
    }
    private static List<Placed> assemble(Map<String,Template> all,Rotation rotation,String variant,String upper){
        var root=new Placed(all.get("crossing_start_0"),new BlockPos(-133,-10,287),rotation);
        var stair=connect(root,root.template().joint("foundry_passage_exterior_stairway",Direction.WEST),
                all.get("passage_0_stairway_exterior"),Direction.WEST);
        var annex=connect(stair,stair.template().joint("foundry_passage_exterior",Direction.EAST),all.get(upper),Direction.WEST);
        var corridor=connect(root,root.template().joint("foundry_corridor",Direction.WEST),all.get(variant),Direction.NORTH);
        return List.of(root,stair,annex,corridor);
    }
    private static Cell exit(Terrain world,Placed root,int floor,List<Cell> selected){
        var search=new FoundryWalk(world.island.building(),root.bounds(),local(root,5,floor,13),world::at,
                p->danger(world,p),selected);
        int steps=0;
        while(!search.step())assertTrue(++steps<=16384);
        var result=search.result();
        assertFalse(root.bounds().contains(result.x(),result.y(),result.z()));
        assertTrue(FoundryWalk.safe(result,world::at,p->danger(world,p)));
        return result;
    }
    private static boolean danger(Terrain w,Cell p){
        var s=w.placed.get(p);
        return s!=null&&Set.of("minecraft:lava","minecraft:magma_block","minecraft:water",
                "minecraft:campfire","minecraft:dispenser","minecraft:spawner","minecraft:fire","minecraft:soul_fire").contains(s.id());
    }
    @Test void realHubHasDryShaftAndReachableRoutesOnBothDecksInEveryRotation() throws Exception {
        var t=templates("foundry");
        assertEquals(47,t.size());
        for(var r:Rotation.values()){
            var pieces=assemble(t,r,"corridor_crossing_3","passage_2_straight_exterior");
            var root=pieces.get(0);var world=new Terrain(pieces);
            var layout=FoundryLayout.inspect(pieces.stream().map(Placed::piece).toList(),ENV);
            var moved=layout.move(311,73,-211);
            assertEquals(layout.at(6,2,13).offset(311,73,-211),moved.at(6,2,13));
            assertEquals(1,layout.roots.get(FoundryBudget.ROOT+"treasure"));
            var bounds=world.island.building();
            var rock=new IslandPlan(bounds,FoundrySite.roof(bounds),10,6,12,IslandPlan.Surface.ROCK);
            InteriorRoom.requireRockCover(rock);
            assertEquals(8,rock.terrainBounds().maxY()-bounds.maxY());
            assertEquals(12,bounds.minY()-rock.bottom());
            ReservationGeometry.plan(rock.completeBounds(),16,0,256);
            for(int y=2;y<=31;y++){
                var at=local(root,6,y,13);
                assertEquals(y==31?"minecraft:red_terracotta":"minecraft:air",world.placed.get(at).id());
                if(y<28)for(int i=-1;i<=1;i++){
                    var cell=local(root,i==0?7:6,y,13+i);
                    assertEquals("minecraft:air",world.placed.get(cell).id());
                    world.blocked.add(cell);
                }
                else assertEquals(InteriorBlockRules.Type.SUPPORT,world.at(local(root,7,y,13)));
                world.blocked.add(at);
            }
            assertEquals("minecraft:lava",world.placed.get(local(root,6,1,13)).id());
            var gate=local(root,3,32,13);
            assertTrue(FoundryWalk.safe(gate,world::at,p->danger(world,p)));
            assertFalse(FoundryWalk.safe(gate,world::at,p->p.equals(gate.move(2,0,0))));
            var upper=exit(world,root,32,List.of(gate));
            var lower=exit(world,root,3,List.of(gate,upper));
            assertTrue(lower.y()<upper.y());
            // The real arch is wider than its single jigsaw. Blocking the centre still leaves a detour.
            world.blocked.add(local(root,0,3,15));
            assertDoesNotThrow(()->exit(world,root,3,List.of(gate,upper)));
            for(int z=0;z<=30;z++)for(int y=0;y<=30;y++)world.blocked.add(local(root,0,y,z));
            assertThrows(IllegalStateException.class,()->exit(world,root,3,List.of(gate,upper)));
        }
    }
    @Test void independentlyCheckAllNativeMainCorridorAndUpperBranchChoices() throws Exception{
        var t=templates("foundry");
        int cases=0;
        for(var part:t.values())if(part.pools().contains("dungeons_arise:underworld/foundry/foundry_corridors")){
            var casesUpper=List.of("passage_1_quad_exterior","passage_2_straight_exterior","passage_3_exterior_spawner");
            var pieces=assemble(t,Rotation.NONE,part.id(),casesUpper.get(cases%3));
            var world=new Terrain(pieces);var root=pieces.get(0);
            var gate=local(root,3,32,13);
            var upper=assertDoesNotThrow(()->exit(world,root,32,List.of(gate)),part.id()+" upper");
            assertDoesNotThrow(()->exit(world,root,3,List.of(gate,upper)),part.id()+" lower");
            cases++;
        }
        assertEquals(11,cases);
    }
    @Test void missingDeckOrChangedPieceIsNotSilentlyClipped() throws Exception{
        var pieces=assemble(templates("foundry"),Rotation.NONE,"corridor_0","passage_2_straight_exterior");
        var list=pieces.stream().map(Placed::piece).toList();
        assertThrows(IllegalArgumentException.class,()->FoundryLayout.inspect(list.subList(0,3),ENV));
        assertThrows(IllegalArgumentException.class,()->FoundryLayout.inspect(List.of(list.get(0),list.get(3)),ENV));
        assertThrows(IllegalArgumentException.class,()->FoundryLayout.inspect(list,
                new WdaStructurePlanner.Environment(64,10,6,12,IslandPlan.Surface.ROCK)));
    }
    private static PortalRecord build(int tier){
        var gate=AcceptanceFixtures.withSiteCases().stream().filter(f->f.id().equals("foundry_"+tier)).findFirst().orElseThrow();
        var p=gate.record(new PortalRecord.Site(SourceDimensions.OVERWORLD,0,64,0),gate.defaultSeed());
        assertTrue(FoundrySite.selected(p.selection().content()));
        var dim=TechSupplies.DIMENSION;
        var start=new PortalRecord.Site(dim,1,64,1);
        p.reserve(p.selection().content().target(),new PortalRecord.Destination(dim,18,new BlockBounds(-10,0,-10,180,120,20),start));
        p.generationStarted();p.resolveWdaStartRoomArrival(new PortalRecord.Site(dim,3,65,3));
        return p;
    }
    @Test void signedStockAndQuotasSurviveOppositeOrderAndReload() throws Exception {
        for(int tier=1;tier<=5;tier++)for(boolean reverse:List.of(true,false)){
            var p=build(tier);
            var a=new GemLedger.Account(p,new GemBudget.Rules(15,true));
            var ledger=new GemLedger();
            var tables=new TreeMap<String,Integer>();var sites=new ArrayList<Site>();
            for(String root:List.of("normal","chains","passage_normal","treasure","treasure","lava_pit","passage_exterior")){
                var site=new Site(sites.size(),70,3,FoundryBudget.ROOT+root);
                tables.merge(site.table(),1,Integer::sum);sites.add(site);
                assertTrue(a.stamp(p,site,17,new CompoundTag()));
            }
            var receipt=new FoundryReceipt(new FoundryBudget.Stock(reverse?6:0,4,12),tables,6);
            a.endow(receipt.endow(tier));
            assertTrue(ledger.register(a));p.generationComplete();
            assertEquals(TierCatalog.units(p.structureId(),tier,7)-receipt.endow(tier).stock36(),a.remainingUnits());
            if(reverse)Collections.reverse(sites);
            int metal=FoundrySite.keep(tier,receipt.original()).debris(),diamonds=0;
            for(var site:sites){
                var claim=ledger.open(p,site,17,p.id(),0);
                metal+=claim.quota().fragments();diamonds+=claim.quota().diamonds();
                var held=claim.hold(List.of(new Line(new Offer(Group.BULK,36,0,0,false),64))).held();
                claim.finish(false,held);
                var saved=GemLedgerTest.round(ledger.save(new CompoundTag()));
                var restored=GemLedger.load(saved);
                assertEquals(ledger.snapshot(p),restored.snapshot(p));
                ledger=restored;
                assertEquals(GemBudget.Decision.REPLAY,ledger.open(p,site,17,p.id(),0).decision);
            }
            assertTrue(metal<=(tier<3?0:4));assertTrue(diamonds<=(tier<3?0:9));
            var corrupt=ledger.save(new CompoundTag());
            corrupt.getList("Accounts",10).getCompound(0).getCompound("InitialV1")
                    .getCompound("FoundryV1").getCompound("Tables").putInt(FoundryBudget.ROOT+"normal",5);
            assertThrows(IllegalArgumentException.class,()->GemLedger.load(corrupt));
        }
    }
    @Test void unbuiltSelectionRoundTripsAndMixedTablesAreRejected(){
        var data=new dev.expedition.bridge.storage.ExpeditionSavedData();
        for(var f:AcceptanceFixtures.withSiteCases())if(f.id().startsWith("foundry_")){
            var p=f.record(new PortalRecord.Site(SourceDimensions.OVERWORLD,f.door().tier*8,64,0),42);
            data.add(p);
            var copy=dev.expedition.bridge.storage.ExpeditionSavedData.load(data.save(new CompoundTag())).get(p.id());
            assertEquals(p.selection(),copy.selection());
            assertEquals(3,copy.selection().content().exits());
        }
        assertEquals(5,data.records().size());
        var p=build(4);
        var a=new GemLedger.Account(p,new GemBudget.Rules(15,true));
        assertFalse(a.stamp(p,new Site(0,70,3,ExternalLoot.CAMP),1,new CompoundTag()));
        assertTrue(a.stamp(p,new Site(1,70,3,FoundryBudget.ROOT+"chains"),1,new CompoundTag()));
        a.endow(new FoundryReceipt(FoundryBudget.Stock.EMPTY,Map.of(FoundryBudget.ROOT+"normal",1),0).endow(4));
        assertThrows(IllegalArgumentException.class,()->new GemLedger().register(a));
    }
    @Test void chestlessGraphStillDebitsPhysicalStockOnReload() throws Exception{
        var p=build(5);
        var a=new GemLedger.Account(p,new GemBudget.Rules(15,true));
        var ledger=new GemLedger();
        a.endow(new FoundryReceipt(new FoundryBudget.Stock(6,2,4),Map.of(),3).endow(5));
        assertTrue(ledger.register(a));p.generationComplete();
        assertEquals((720-40-108-24)*36,a.remainingUnits());
        assertEquals(ledger.snapshot(p),GemLedger.load(GemLedgerTest.round(ledger.save(new CompoundTag()))).snapshot(p));
    }
    @Test void unknownCagesFailClosedAndLimitsArePerSpecies(){
        assertEquals(0,FoundrySite.cap(5,"minecraft:zombie"));
        assertEquals(0,FoundrySite.cap(1,"minecraft:magma_cube"));
        assertEquals(2,FoundrySite.cap(3,"minecraft:magma_cube"));
        assertEquals(0,FoundrySite.cap(3,"minecraft:piglin_brute"));
        assertEquals(3,FoundrySite.cap(5,"minecraft:blaze"));
    }
    @Test void rawMaterialsAndConvertedStacksCannotEscapeTheSameQuota(){
        assertSame(Offer.BLOCK,FoundrySite.price(2,"minecraft:netherite_scrap",null,Offer.PASS));
        assertSame(Offer.BLOCK,FoundrySite.price(4,"minecraft:netherite_ingot",null,Offer.PASS));
        assertEquals(40*36,FoundrySite.price(5,"minecraft:netherite_ingot",null,Offer.PASS).price());
        var q=new FoundryBudget.Balance(new FoundryBudget.Quota(4,6));
        assertEquals(0,q.take("minecraft:netherite_block",1));
        assertEquals(1,q.take("minecraft:netherite_ingot",4));
        assertEquals(0,q.take("minecraft:netherite_scrap",9));
        assertEquals(0,q.take("minecraft:diamond_block",1));
        assertEquals(6,q.take("minecraft:diamond",9));
        assertEquals(0,q.take("minecraft:diamond",64));
    }
}
