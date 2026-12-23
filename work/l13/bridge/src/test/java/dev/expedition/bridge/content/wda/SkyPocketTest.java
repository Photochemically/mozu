package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.BuildingBudget.*;
import dev.expedition.bridge.diagnostics.AcceptanceFixtures;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.*;
import net.minecraft.world.level.block.Rotation;
import org.junit.jupiter.api.Test;
import java.nio.file.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class SkyPocketTest {
    private static final WdaStructurePlanner.Environment ENV=new WdaStructurePlanner.Environment(200,6,4,8,
            IslandPlan.Surface.VOID,0,false,DungeonSpec.EntryMode.START_DECK);
    private static JsonObject manifest() throws Exception{
        return JsonParser.parseString(Files.readString(Path.of("src/main/resources/sky-v9.json"))).getAsJsonObject();
    }
    private static BlockPos point(JsonElement e){
        var a=e.getAsJsonArray();
        return new BlockPos(a.get(0).getAsInt(),a.get(1).getAsInt(),a.get(2).getAsInt());
    }
    private static final BlockPos ORIGIN=new BlockPos(-301,19,171);
    private static WdaTemplatePiece piece(String id,BlockPos p,Rotation r,int w,int h,int d){
        var last=p.offset(new BlockPos(w-1,h-1,d-1).rotate(r));
        return new WdaTemplatePiece(id,p,r,new BlockBounds(Math.min(p.getX(),last.getX()),p.getY(),Math.min(p.getZ(),last.getZ()),
                Math.max(p.getX(),last.getX()),last.getY(),Math.max(p.getZ(),last.getZ())),false);
    }
    private static List<WdaTemplatePiece> graph(JsonObject data,String root,Rotation r,int variant){
        var out=new ArrayList<WdaTemplatePiece>();
        for(var e:data.getAsJsonObject("origins").entrySet()){
            var a=e.getValue().getAsJsonArray();
            var p=piece(e.getKey(),point(a).rotate(r).offset(ORIGIN),r,a.get(3).getAsInt(),a.get(4).getAsInt(),a.get(5).getAsInt());
            if(e.getKey().equals(root))out.add(0,p);else out.add(p);
        }
        for(var row:data.getAsJsonArray("sockets")){
            var a=row.getAsJsonArray();boolean actor=a.get(4).getAsBoolean();
            var p=point(a).rotate(r).offset(ORIGIN).above(actor?1:0);
            var options=data.getAsJsonObject("variants").entrySet().stream()
                    .filter(e->e.getValue().getAsJsonObject().get("socket").equals(a.get(3))).toList();
            var id=options.get(variant%options.size()).getKey();
            out.add(piece(id,p,Rotation.values()[variant],1,actor?3:2,1));
        }
        return out;
    }
    @Test void allStartsAndRotationsKeepTheirOwnAnchorsAndCompleteNativeHulls()throws Exception{
        var all=manifest();int checks=0;
        for(var ship:SkySite.values()){
            var info=all.getAsJsonObject(ship.name);
            assertEquals(ship.resources,info.getAsJsonObject("pins").size());
            assertEquals(SkyLayout.pool(ship),info.get("start").getAsString());
            for(var first:info.getAsJsonArray("roots"))for(var r:Rotation.values())for(int i=0;i<2;i++){
                var parts=graph(info,first.getAsString(),r,i);
                var a=SkyLayout.inspect(ship,parts,ENV);
                var b=a.move(105,-17,72);
                assertEquals(a.root,first.getAsString());
                assertEquals(ship.sockets-ship.actors(5),a.cages.size());
                assertEquals(ship.exits(),a.doors.size());
                assertEquals(ship.boxes(),b.boxes.size());
                assertEquals(ship==SkySite.CHALLENGER?2:0,b.protectedBoxes.size());
                assertEquals(a.doors.stream().map(p->p.offset(105,-17,72)).toList(),b.doors);
                for(var p:a.actors)assertTrue(b.actors.contains(p.offset(105,-17,72)));
                for(var c:a.cages)assertTrue(b.cages.contains(new SkyLayout.Cage(c.pos().offset(105,-17,72),c.mob(),c.rider())));
                var occupied=new HashSet<BlockPos>();
                for(var tile:b.cells)assertTrue(occupied.add(tile.pos())&&!b.boxes.containsKey(tile.pos()));
                for(var p:b.doors)for(var q:b.doors)if(!p.equals(q))assertTrue(p.distManhattan(q)>=8);
                checks++;
            }
        }
        assertEquals(80,checks);
    }
    @Test void rejectsLostSectionsForeignStartsMisplacedCabinsAndWrongSockets()throws Exception{
        var all=manifest();
        for(var ship:SkySite.values()){
            var data=all.getAsJsonObject(ship.name);
            var parts=graph(data,data.getAsJsonArray("roots").get(0).getAsString(),Rotation.NONE,0);
            assertThrows(IllegalArgumentException.class,()->SkyLayout.inspect(ship,parts,aviaryEnvironment()));
            var p=parts.get(1);
            parts.set(1,piece(p.id(),p.origin().east(),Rotation.NONE,p.bounds().width(),p.bounds().height(),p.bounds().depth()));
            assertThrows(IllegalArgumentException.class,()->SkyLayout.inspect(ship,parts,ENV));
            parts.set(1,p);
            Collections.swap(parts,0,ship.parts);
            assertThrows(IllegalArgumentException.class,()->SkyLayout.inspect(ship,parts,ENV));
            Collections.swap(parts,0,ship.parts);
            var c=parts.get(ship.parts);
            parts.set(ship.parts,piece("unknown",c.origin(),c.rotation(),1,2,1));
            assertThrows(IllegalArgumentException.class,()->SkyLayout.inspect(ship,parts,ENV));
            parts.remove(ship.parts);
            assertThrows(IllegalArgumentException.class,()->SkyLayout.inspect(ship,parts,ENV));
        }
    }
    private static WdaStructurePlanner.Environment aviaryEnvironment(){
        return new WdaStructurePlanner.Environment(50,6,4,8,IslandPlan.Surface.VOID,0,false,DungeonSpec.EntryMode.START_DECK);
    }
    @Test void eachDockHasClearHeadroomGuardedStairsAndOriginalDeckSupport()throws Exception{
        var all=manifest();
        for(var ship:SkySite.values()){
            var info=all.getAsJsonObject(ship.name);var cells=new HashMap<BlockPos,String>();
            for(var e:info.getAsJsonArray("cells"))cells.put(point(e),e.getAsJsonArray().get(3).getAsString());
            for(var dock:info.getAsJsonArray("docks")){
                var a=dock.getAsJsonArray();int dx=a.get(3).getAsInt(),rise=a.get(4).getAsInt(),length=a.get(5).getAsInt();
                var p=point(a);
                assertEquals("support",cells.get(p.below()));
                for(int i=1;i<length-2;i++){
                    var above=p.offset(dx*i,Math.min(i-1,rise),0);
                    assertEquals(i<=rise?(dx<0?"up_west":"up_east"):"air",cells.get(above));
                    if(i>rise)assertEquals("floor",cells.get(above.below()));
                    assertEquals("air",cells.get(above.above()));
                    assertEquals("air",cells.get(above.above(2)));
                    for(int y=0;y<=(i<=rise?2:1);y++)for(int z:new int[]{-1,1})
                        assertTrue(Set.of("wall","light").contains(cells.get(above.offset(0,y,z))));
                }
            }
            if(ship==SkySite.CHALLENGER)for(int d:new int[]{1,-1})for(int y=24;y<=36;y++){
                var rung=new BlockPos(30+d*8,y,71);
                assertEquals(d==1?"ladder_west":"ladder_east",cells.get(rung));
                assertTrue(Set.of("back","light").contains(cells.get(rung.offset(d,0,0))));
                assertEquals("wall",cells.get(rung.north()));assertEquals("wall",cells.get(rung.south()));
            }
        }
    }
    private static PortalRecord portal(SkySite ship,int tier){
        var f=AcceptanceFixtures.withSiteCases().stream().filter(g->g.id().equals("sky_"+ship.name+"_"+tier)).findFirst().orElseThrow();
        var p=f.record(new PortalRecord.Site(SourceDimensions.OVERWORLD,0,64,0),f.defaultSeed());
        var dim=TechSupplies.DIMENSION;
        p.reserve(ship.target,new PortalRecord.Destination(dim,18,new BlockBounds(-10,0,-10,180,120,180),
                new PortalRecord.Site(dim,1,64,1)));
        p.generationStarted();p.resolveWdaStartRoomArrival(new PortalRecord.Site(dim,71,9,75));
        return p;
    }
    @Test void legacyChoicesRemainReadableButCannotAllocateNewHulls(){
        var old=new DungeonSpec("test:air",DungeonSpec.Provider.WDA,SkySite.RIDER.target,Set.of(4),1,
                new DungeonSpec.Environment(96,8,6,24,IslandPlan.Surface.VOID,0,false,DungeonSpec.EntryMode.START_DECK),1);
        var choice=new DungeonCatalog.Choice(4,old);
        assertThrows(IllegalArgumentException.class,()->WdaBuildQueue.validateBeforeAllocation(choice,old.target()));
        assertThrows(IllegalArgumentException.class,()->new DungeonCatalog(false,List.of(old),List.of()));
        for(var ship:SkySite.values()){
            var p=portal(ship,4);
            WdaBuildQueue.validateBeforeAllocation(p.selection(),ship.target);
            for(int i=0;i<ship.exits();i++)p.registerExit(new PortalRecord.Site(TechSupplies.DIMENSION,80+i,64,80));
            p.generationComplete();
            var data=new dev.expedition.bridge.storage.ExpeditionSavedData();data.add(p);
            var loaded=dev.expedition.bridge.storage.ExpeditionSavedData.load(data.save(new CompoundTag())).get(p.id());
            assertEquals(p.selection(),loaded.selection());assertEquals(p.destination(),loaded.destination());
            assertEquals(p.exits(),loaded.exits());
        }
    }
    @Test void finishedGearAndRawMetalCompeteForTheSameSlot(){
        for(var kind:List.of("hoe","boots","pickaxe","helmet")){
            var id="minecraft:netherite_"+kind;
            var balance=new FoundryBudget.Balance(new FoundryBudget.Quota(4,0));
            assertEquals(1,SkySite.take(balance,id,2));
            assertEquals(0,SkySite.take(balance,"minecraft:netherite_scrap",1));
            assertEquals(0,SkySite.take(new FoundryBudget.Balance(new FoundryBudget.Quota(3,0)),id,1));
        }
    }
    @Test void everySignedSiteKeepsItsQuotaThroughReverseOpenAndReload()throws Exception{
        for(var ship:SkySite.values())for(int tier=1;tier<=5;tier++){
            var p=portal(ship,tier);var ledger=new GemLedger();
            var account=new GemLedger.Account(p,new GemBudget.Rules(15,true));
            var sites=new ArrayList<TechSupplies.Site>();
            for(var e:manifest().getAsJsonObject(ship.name).getAsJsonArray("boxes")){
                var c=point(e);var s=new TechSupplies.Site(c.getX(),c.getY(),c.getZ(),e.getAsJsonArray().get(3).getAsString());
                assertTrue(account.stamp(p,s,27,new CompoundTag()));sites.add(s);
            }
            account.endow(new SiteEndowment(ship.stock36(tier),List.of()));
            assertTrue(ledger.register(account));p.generationComplete();
            int remaining=TierCatalog.units(ship.target,tier,ship.boxes())-ship.stock36(tier);
            assertTrue(remaining>0);
            assertEquals(remaining,account.remainingUnits());
            assertEquals((account.totalUnits()-ship.allowance36(tier))*15/3600,account.cap);
            Collections.reverse(sites);
            int diamonds=0,metal=0;
            for(var s:sites){
                var claim=ledger.open(p,s,27,p.id(),0);
                var quota=claim.quota();
                diamonds+=quota.diamonds();metal+=quota.fragments();
                if(quota.fragments()>0)assertTrue(s.table().endsWith("_treasure")||s.table().endsWith("_theater"));
                var offer=new Offer(Group.BULK,36,0,0,false);
                var held=claim.hold(List.of(new Line(offer,64))).held();
                claim.finish(false,held);
                var restored=GemLedger.load(GemLedgerTest.round(ledger.save(new CompoundTag())));
                assertEquals(ledger.snapshot(p),restored.snapshot(p));
                assertTrue(restored.snapshot(p).get("remaining36").getAsInt()>=0);
                ledger=restored;
                assertEquals(GemBudget.Decision.REPLAY,ledger.open(p,s,27,p.id(),0).decision);
            }
            assertEquals((switch(ship){
                case RIDER -> new int[]{0,0,1,2,2};
                case CONQUEROR -> new int[]{0,0,2,4,5};
                case CHALLENGER -> new int[]{0,0,3,7,10};
            })[tier-1],diamonds);
            assertEquals((switch(ship){
                case RIDER -> new int[5];
                case CONQUEROR -> new int[]{0,0,1,2,2};
                case CHALLENGER -> new int[]{0,0,1,3,7};
            })[tier-1],metal);
            var corrupt=ledger.save(new CompoundTag());
            corrupt.getList("Accounts",10).getCompound(0).getCompound("InitialV1").putInt("Stock36",1);
            assertThrows(IllegalArgumentException.class,()->GemLedger.load(corrupt));
        }
    }
    @Test void coversTenRootsAndFortressSubtable(){
        for(String path:("red_wool wither_rose rose_bush stone carrot pumpkin gold_nugget emerald chorus_fruit "+
                "netherite_helmet netherite_boots netherite_pickaxe netherite_hoe netherite_scrap netherite_ingot diamond splash_potion potion totem_of_undying wither_skeleton_skull "+
                "paper sugar magma_cream brewing_stand glistering_melon_slice pumpkin_pie golden_carrot enchanted_golden_apple "+
                "golden_apple experience_bottle gold_ingot diamond_sword crossbow diamond_boots diamond_helmet diamond_leggings "+
                "diamond_chestplate book enchanted_book iron_ingot flint_and_steel nether_wart saddle golden_horse_armor "+
                "diamond_horse_armor iron_horse_armor obsidian golden_sword golden_chestplate").split(" ")){
            String id="minecraft:"+path;
            for(int t=1;t<=5;t++){
                var q=SkySite.price(t,id,null,BuildingBudget.quote(t,id,0,false,null,true));
                assertTrue(q==Offer.BLOCK||q.price()>0,id+" at tier "+t);
            }
        }
        for(String path:List.of("diamond","diamond_boots","netherite_scrap","netherite_ingot","totem_of_undying"))
            assertSame(Offer.BLOCK,SkySite.price(2,"minecraft:"+path,null,Offer.PASS));
        for(var s:SkySite.values())assertFalse(TierCatalog.eligible(s.target,MiningSite.TREASURE));
    }
    @Test void cageAndTheaterLimitsAreCombinedAndMountedMonstersStayGated(){
        for(var ship:SkySite.values()){
            for(int t=1;t<=5;t++){
                assertTrue(ship.cap(t,"minecraft:wither_skeleton")>=ship.actors(t));
                assertEquals(0,ship.cap(t,"minecraft:untracked"));
                if(t<3)for(var mob:List.of("minecraft:hoglin","minecraft:phantom","minecraft:slime"))
                    assertEquals(0,ship.cap(t,mob));
                if(t==1)assertEquals(0,ship.actors(t));
            }
        }
    }
    @Test void repeatedOrSubstitutedTablesCannotCreateAnExtraEntitlement(){
        for(var ship:SkySite.values()){
            var boxes=new ArrayList<FoundryBudget.Chest>();
            ship.tables.forEach((key,count)->{
                for(int i=0;i<count;i++)boxes.add(new FoundryBudget.Chest(new UUID(0,boxes.size()),key,1L));
            });
            var grants=ship.shares(5,boxes);Collections.reverse(boxes);
            assertEquals(grants,ship.shares(5,boxes));
            var entry=boxes.get(0);
            boxes.set(0,new FoundryBudget.Chest(boxes.get(1).ticket(),entry.table(),1L));
            assertThrows(IllegalArgumentException.class,()->ship.shares(5,boxes));
            boxes.set(0,new FoundryBudget.Chest(entry.ticket(),AviarySite.BARREL,1L));
            assertThrows(IllegalArgumentException.class,()->ship.shares(5,boxes));
        }
    }
}
