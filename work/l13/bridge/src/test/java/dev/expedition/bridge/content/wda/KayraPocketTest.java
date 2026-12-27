package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.BuildingBudget.*;
import dev.expedition.bridge.diagnostics.AcceptanceFixtures;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import net.minecraft.nbt.*;
import net.minecraft.world.level.block.Rotation;
import org.junit.jupiter.api.Test;
import java.nio.file.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class KayraPocketTest {
    private static final WdaStructurePlanner.Environment ENV=new WdaStructurePlanner.Environment(65,8,6,32,
            IslandPlan.Surface.ROCK,0,false,DungeonSpec.EntryMode.START_ROOM);
    private static BlockPos point(JsonElement e){
        var a=e.getAsJsonArray();
        return new BlockPos(a.get(0).getAsInt(),a.get(1).getAsInt(),a.get(2).getAsInt());
    }
    private static final BlockPos ORIGIN=new BlockPos(-301,53,171);
    private static WdaTemplatePiece piece(String id,BlockPos p,Rotation r,int w,int h,int d){
        var last=p.offset(new BlockPos(w-1,h-1,d-1).rotate(r));
        return new WdaTemplatePiece(id,p,r,new BlockBounds(Math.min(p.getX(),last.getX()),p.getY(),Math.min(p.getZ(),last.getZ()),
                Math.max(p.getX(),last.getX()),last.getY(),Math.max(p.getZ(),last.getZ())),false);
    }

    private static List<WdaTemplatePiece> graph(Rotation r,int variant){
        var out=new ArrayList<WdaTemplatePiece>();
        out.add(piece(KayraLayout.MAIN,ORIGIN,r,163,250,163));
        for(var row:KayraLayout.DATA.getAsJsonArray("sockets")){
            var a=row.getAsJsonArray();
            var options=KayraLayout.DATA.getAsJsonObject("variants").entrySet().stream()
                    .filter(e->e.getValue().getAsJsonObject().get("joint").equals(a.get(3))).toList();
            var id=options.get(variant%options.size()).getKey();
            out.add(piece(id,point(a).rotate(r).offset(ORIGIN),Rotation.values()[variant%4],1,2,1));
        }
        return out;
    }
    @Test void obsoleteVibrationIsRemovedOnlyFromTheCopy(){
        var old=new CompoundTag();old.putString("id","minecraft:sculk_sensor");old.putInt("last_vibration_frequency",1);
        var listener=new CompoundTag();var source=new CompoundTag();
        source.putString("type","minecraft:block");source.putIntArray("pos",new int[]{-242,-20,603});
        listener.put("source",source);listener.putInt("range",8);listener.putInt("event_delay",0);
        old.put("listener",listener);
        var copy=KayraSlices.sensor(old);
        assertFalse(copy.contains("listener"));assertTrue(old.contains("listener"));
        assertEquals(1,copy.getInt("last_vibration_frequency"));
        listener.put("selector",new CompoundTag());assertSame(old,KayraSlices.sensor(old));
        listener.remove("selector");source.putIntArray("pos",new int[]{-241,-20,603});
        assertSame(old,KayraSlices.sensor(old));
    }
    @Test void allFramesAndVariationsMoveWithTheNativeStart(){
        var covered=new HashSet<String>();
        for(var r:Rotation.values())for(int i=0;i<9;i++){
            var parts=graph(r,i);
            parts.stream().skip(1).forEach(p->covered.add(p.id()));
            var before=KayraLayout.inspect(parts,ENV);
            var after=before.move(800,-64,168);
            assertEquals(before.doors.stream().map(p->p.offset(800,-64,168)).toList(),after.doors);
            assertEquals(List.of(12,51,109,179),after.doors.stream().map(p->p.getY()-after.base.getY()).toList());
            assertEquals(168,after.cages.stream().map(KayraLayout.Cage::pos).distinct().count());
            assertEquals(84,after.boxes.stream().map(KayraLayout.Box::pos).distinct().count());
            assertEquals(968,after.cells.stream().map(KayraLayout.Cell::pos).distinct().count());
            for(var cell:after.cells)if(cell.role().startsWith("ladder"))assertFalse(after.clearApproach(cell.pos()));
            assertEquals(12,after.groups.size());assertEquals(20,after.paintings.size());
            for(var t:after.boxes)assertTrue(after.cells.stream().noneMatch(c->c.pos().equals(t.pos())));
        }
        assertEquals(KayraLayout.DATA.getAsJsonObject("variants").keySet(),covered);
    }
    @Test void tallAllocationHasRoomAboveTheVanillaCeilingAndMovesAllFourDoors(){
        for(var r:Rotation.values()){
            var graph=graph(r,3);
            var building=graph.get(0).bounds();
            var island=new IslandPlan(building,65,8,6,32,IslandPlan.Surface.ROCK);
            var complete=island.completeBounds();
            assertThrows(IllegalArgumentException.class,()->ReservationGeometry.plan(complete,16,0,256));
            var slot=ReservationGeometry.plan(complete,16,0,512);
            assertEquals(314,slot.padded().height());
            assertEquals(223,slot.padded().width());
            var content=slot.translatedContent(-422,777);
            assertEquals(297,content.maxY());
            var layout=KayraLayout.inspect(graph,ENV).move(content.minX()-complete.minX(),
                    content.minY()-complete.minY(),content.minZ()-complete.minZ());
            for(var door:layout.doors){
                assertTrue(door.getX()>=content.minX()&&door.getX()<=content.maxX());
                assertTrue(door.getZ()>=content.minZ()&&door.getZ()<=content.maxZ());
            }
            assertEquals(List.of(60,99,157,227),layout.doors.stream().map(BlockPos::getY).toList());
        }
    }
    @Test void rejectsDriftBeforeReservation(){
        assertThrows(IllegalArgumentException.class,()->KayraSite.height(511));
        KayraSite.height(512);
        var graph=graph(Rotation.NONE,2);
        graph.set(0,piece(KayraLayout.MAIN,ORIGIN.below(),Rotation.NONE,163,250,163));
        assertThrows(IllegalArgumentException.class,()->KayraLayout.inspect(graph,ENV));
        graph.set(0,piece(KayraLayout.MAIN,ORIGIN,Rotation.NONE,163,250,163));
        graph.set(1,graph.get(2));
        assertThrows(IllegalArgumentException.class,()->KayraLayout.inspect(graph,ENV));
        graph.remove(1);
        assertThrows(IllegalArgumentException.class,()->KayraLayout.inspect(graph,ENV));
    }
    @Test void chunksUseMathematicalFloorAndPreserveSourceOrder(){
        for(var turn:Rotation.values()){
            var slices=new KayraSlices(Map.of(),1);
            var all=new ArrayList<StructureBlockInfo>();
            var expected=new TreeMap<Long,List<StructureBlockInfo>>();
            for(int i=0;i<32768;i++){
                var info=new StructureBlockInfo(new BlockPos(i%163,i/163,i*73%163),null,null);
                all.add(info);
                var p=info.pos().rotate(turn).offset(ORIGIN);
                long key=ChunkPos.asLong(Math.floorDiv(p.getX(),16),Math.floorDiv(p.getZ(),16));
                expected.computeIfAbsent(key,k->new ArrayList<>()).add(info);
            }
            var source=Collections.nCopies(KayraSlices.SIZE,all.get(0));
            assertThrows(IllegalStateException.class,()->slices.bind(ORIGIN,turn,all));
            var padded=new AbstractList<StructureBlockInfo>(){
                public int size(){return source.size();}
                public StructureBlockInfo get(int index){return index<all.size()?all.get(index):source.get(index);}
            };
            slices.bind(ORIGIN,turn,padded);
            slices.advance(4096,System.nanoTime()-1);
            assertFalse(slices.ready());
            long first=expected.firstKey();
            assertThrows(IllegalStateException.class,()->slices.take(ORIGIN,turn,padded,first));
            while(!slices.ready())slices.advance(4096,System.nanoTime()+1000000000L);
            assertThrows(IllegalStateException.class,()->slices.take(ORIGIN,turn,source,first));
            var rest=expected.get(ChunkPos.asLong(ORIGIN.getX()>>4,ORIGIN.getZ()>>4));
            rest.addAll(Collections.nCopies(source.size()-all.size(),all.get(0)));
            long big=ChunkPos.asLong(ORIGIN.getX()>>4,ORIGIN.getZ()>>4);
            assertThrows(IllegalStateException.class,()->slices.prefix(big,b->true,()->true));
            for(int n=0;n<2;n++){
                var prefix=List.copyOf(rest.subList(0,3072));
                assertTrue(slices.prefix(big,b->true,()->{
                    assertThrows(IllegalStateException.class,()->slices.take(ORIGIN,turn,padded,big+1));
                    assertEquals(prefix,slices.take(ORIGIN,turn,padded,big));
                    assertThrows(IllegalStateException.class,()->slices.take(ORIGIN,turn,padded,big));
                    return true;
                }));
                rest.subList(0,3072).clear();
            }
            assertFalse(slices.prefix(big,b->false,()->fail("wet block passed")));
            expected.forEach((key,v)->assertEquals(v,slices.take(ORIGIN,turn,padded,key)));
            assertThrows(IllegalStateException.class,()->slices.take(ORIGIN,turn,padded,expected.firstKey()));
            assertEquals(expected.size(),slices.verify());
        }
    }
    @Test void payloadCopiesNeverChangeTheSharedTemplate(){
        var layout=KayraLayout.inspect(graph(Rotation.NONE,0),ENV);
        for(int tier=1;tier<=5;tier++){
            int total=0;
            for(var payload:layout.fixtures.values()){
                var nbt=new CompoundTag();var list=new ListTag();nbt.put("Items",list);
                for(String effect:payload.potions()){
                    var entry=new CompoundTag();var tag=new CompoundTag();tag.putString("Potion",effect);
                    entry.put("tag",tag);entry.putString("id","minecraft:splash_potion");entry.putByte("Count",(byte)1);
                    entry.putByte("Slot",(byte)list.size());list.add(entry);
                }
                var copy=KayraSlices.limit(nbt,payload,tier);
                total+=copy.getList("Items",10).size();
                assertEquals(payload.potions().size(),list.size());
                list.getCompound(1).putByte("Slot",(byte)0);
                assertThrows(IllegalArgumentException.class,()->KayraSlices.limit(nbt,payload,1));
            }
            assertEquals(new int[]{17,26,43,60,77}[tier-1],total);assertEquals(KayraSite.potions(tier),total);
            assertEquals(new int[]{92,118,178,262,364}[tier-1]*36,KayraSite.stock36(tier));
        }
    }
    private static PortalRecord portal(int tier){
        var f=AcceptanceFixtures.withSiteCases().stream().filter(g->g.id().equals("kayra_"+tier)).findFirst().orElseThrow();
        var p=f.record(new PortalRecord.Site(SourceDimensions.OVERWORLD,0,64,0),f.defaultSeed());
        var dim=TechSupplies.DIMENSION;
        p.reserve(KayraSite.TARGET,new PortalRecord.Destination(dim,18,new BlockBounds(-10,0,-10,270,511,270),
                new PortalRecord.Site(dim,1,64,1)));
        p.generationStarted();p.resolveWdaStartRoomArrival(new PortalRecord.Site(dim,71,9,75));
        return p;
    }
    @Test void garrisonAndEntrySurviveReload(){
        for(int tier=1;tier<=5;tier++){
            var p=portal(tier);
            if(tier==1)WdaBuildQueue.validateBeforeAllocation(p.selection(),KayraSite.TARGET);
            assertTrue(p.selection().watchesGarrison());
            var cfg=p.selection().encounter();
            if(tier==1)assertNull(cfg);
            else EncounterScale.validatePool(tier,cfg);
            if(tier>1)for(int seed=0;seed<24;seed++){
                var plan=EncounterBudget.select(cfg,seed,0,80,EncounterBudget.environmentKey(p.selection().content()),p.selection().snapshot());
                assertEquals(new int[]{0,18,44,56,72}[tier-1],plan.squad().size());
                assertEquals(tier>=3,p.selection().dense());
                assertEquals(tier==5?1:0,Collections.frequency(plan.squadRoles(),"boss"));
                assertEquals(tier==5?6:tier==4?4:0,Collections.frequency(plan.squadRoles(),"elite"));
                assertTrue(plan.usedBudget()<=cfg.budget());
            }
            for(int i=0;i<4;i++)p.registerExit(new PortalRecord.Site(TechSupplies.DIMENSION,80,64+30*i,80));
            p.generationComplete();
            var data=new dev.expedition.bridge.storage.ExpeditionSavedData();data.add(p);
            var loaded=dev.expedition.bridge.storage.ExpeditionSavedData.load(data.save(new CompoundTag())).get(p.id());
            assertEquals(p.selection(),loaded.selection());assertEquals(p.destination(),loaded.destination());
            assertEquals(p.exits(),loaded.exits());
        }
    }
    @Test void everySignedSiteKeepsItsQuotaThroughReverseOpenAndReload()throws Exception{
        for(int tier=1;tier<=5;tier++){
            var p=portal(tier);var ledger=new GemLedger();
            var account=new GemLedger.Account(p,new GemBudget.Rules(15,true));
            var sites=new ArrayList<TechSupplies.Site>();
            for(var e:KayraLayout.DATA.getAsJsonArray("boxes")){
                var c=point(e);var s=new TechSupplies.Site(c.getX(),c.getY(),c.getZ(),e.getAsJsonArray().get(3).getAsString());
                assertTrue(account.stamp(p,s,27,new CompoundTag()));sites.add(s);
            }
            account.endow(new SiteEndowment(KayraSite.stock36(tier),List.of()));
            assertTrue(ledger.register(account));p.generationComplete();
            int remaining=TierCatalog.units(KayraSite.TARGET,tier,84)-KayraSite.stock36(tier);
            assertTrue(remaining>0);
            assertEquals(remaining,account.remainingUnits());
            assertEquals((account.totalUnits()-KayraSite.allowance36(tier))*15/3600,account.cap);
            Collections.reverse(sites);
            int diamonds=0,metal=0,index=0;
            for(var s:sites){
                var claim=ledger.open(p,s,27,p.id(),0);
                var quota=claim.quota();
                diamonds+=quota.diamonds();metal+=quota.fragments();
                if(quota.fragments()>0)assertTrue(s.table().endsWith("_treasure"));
                var offer=new Offer(Group.BULK,36,0,0,false);
                var held=claim.hold(List.of(new Line(offer,64))).held();
                claim.finish(false,held);
                if(tier==5 && index<5)assertTrue(held.units()>=25*BuildingBudget.UNIT);
                if(tier==5 && index==5)assertTrue(held.units()<12*BuildingBudget.UNIT);
                ++index;
                if(index==4 || index%12==0){
                    var restored=GemLedger.load(GemLedgerTest.round(ledger.save(new CompoundTag())));
                    assertEquals(ledger.snapshot(p),restored.snapshot(p));
                    assertTrue(restored.snapshot(p).get("remaining36").getAsInt()>=0);
                    ledger=restored;
                }
                assertEquals(GemBudget.Decision.REPLAY,ledger.open(p,s,27,p.id(),0).decision);
            }

            assertEquals(new int[]{0,0,3,9,15}[tier-1],diamonds);
            assertEquals(tier==5?8:0,metal);
            var corrupt=ledger.save(new CompoundTag());
            corrupt.getList("Accounts",10).getCompound(0).getCompound("InitialV1").putInt("Stock36",1);
            assertThrows(IllegalArgumentException.class,()->GemLedger.load(corrupt));
        }
    }
    @Test void allSixNativeTablesHavePricesAndGearUsesSharedQuotas(){
        for(var item:KayraLayout.DATA.getAsJsonArray("items"))for(int t=1;t<=5;t++){
            String id=item.getAsString();
            var q=KayraSite.price(t,id,null,BuildingBudget.quote(t,id,0,false,null,true));
            assertTrue(q==Offer.BLOCK||q.price()>0,id+" at tier "+t);
        }
        var balance=new FoundryBudget.Balance(new FoundryBudget.Quota(4,1));
        assertEquals(1,KayraSite.take(balance,"minecraft:diamond_sword",2));
        assertEquals(0,KayraSite.take(balance,"minecraft:diamond",1));
        assertEquals(1,KayraSite.take(balance,"minecraft:netherite_leggings",1));
        assertEquals(0,KayraSite.take(balance,"minecraft:netherite_boots",1));
    }

    @Test void theTwelveKeepWingsCanFieldSixEachWithoutRelyingOnUnsurveyedFloor(){
        for(var r:Rotation.values()){
            var layout=KayraLayout.inspect(graph(r,3),ENV).move(800,-64,168);
            var doors=layout.doors.stream().map(p->new PortalRecord.Site(TechSupplies.DIMENSION,p.getX(),p.getY(),p.getZ())).toList();
            var surveyed=new HashSet<BlockPos>();
            layout.fullGroups.forEach(surveyed::addAll);
            assertEquals(72,surveyed.size());
            var guards=FieldGarrison.GIANT_V_2.ranks();
            var search=new FieldPositions(layout.groups,List.of(),guards.size(),null,true,layout);
            int turns=0;
            while(!search.step(System.nanoTime(),Long.MAX_VALUE,
                    p->surveyed.contains(p)&&layout.clearApproach(p)&&LargeEncounterSites.awayFromDoors(p,doors)))
                assertTrue(++turns<60);
            assertEquals(12,search.surveyed().size());
            assertTrue(search.surveyed().stream().allMatch(row->row.size()==6));
            var used=new HashSet<BlockPos>();
            assertEquals(72,LargeEncounterSites.place(search.sectors(),guards,(index,p)->{
                assertTrue(used.stream().noneMatch(q->p.distSqr(q)<9));
                return used.add(p);
            }).size());
            assertEquals(surveyed,used);
            assertEquals(10,used.stream().map(BlockPos::getY).distinct().count());
        }
    }
}
