package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.content.wda.BuildingDiscovery.*;
import dev.expedition.bridge.content.wda.ExteriorLedger.*;
import dev.expedition.bridge.domain.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingDiscoveryTest {
    static final String OVER="minecraft:overworld",HOUSE=FieldPriceTest.HOUSE;
    static final String VILLAGE="vanilla/minecraft:village_plains/0/0";
    static Stamp at(int x,String table){
        var p=new BlockPos(x,65,-2);
        return new Stamp(new Site(OVER,"b:"+p.asLong(),"chest",table,4121),p.asLong());
    }
    static Stamp house(int x){return at(x,HOUSE);}
    static BuildingDiscovery run(){return new BuildingDiscovery(OVER,Mode.SURVEY);}
    static int count(BuildingDiscovery d,String key){return d.report().get(key).getAsInt();}
    static void accounting(BuildingDiscovery d){
        int failed=count(d,"expired");
        for(var r:Reason.values())if(r!=Reason.WAITING)failed+=count(d,r.name());
        assertEquals(count(d,"sites"),failed+count(d,"pending")+count(d,"registered")+count(d,"abandoned"));
        assertEquals(count(d,"attempts"),failed+count(d,"groups")+count(d,"retries"));
        assertEquals(count(d,"retries")+count(d,"expired"),
                count(d,"NO_EVIDENCE")+count(d,"UNLOADED")+count(d,"NOT_READY"));
    }
    @Test void onlyTheRequestedFamilyIsQueuedAndEmptyCoverageIsStillObserved(){
        assertThrows(IllegalArgumentException.class,()->new BuildingDiscovery(OVER,Mode.SURVEY,"unlisted"));
        var d=new BuildingDiscovery(OVER,Mode.SETTLE,"village");
        var a=house(1);var b=at(2,"minecraft:chests/shipwreck_map");
        d.capture(a.chunk(),List.of(a,b),0);
        d.capture(ChunkPos.asLong(0,0),List.of(),0);
        d.requireChunk(0,0);
        d.checkChunk(0,-1,"village",List.of(a,b));
        assertEquals("village",d.report().get("filter").getAsString());
        assertEquals(1,count(d,"sites"));
        d.tick(6,s->{assertEquals(a,s);return List.of(s);});
        accounting(d);
    }
    @Test void batchLimitRefusesSurplusWithoutEvictingEvidence(){
        var d=run();
        for(int i=0;i<BuildingDiscovery.MAX_SITES;i++){
            var a=house(16*i);
            d.capture(a.chunk(),List.of(a),0);
        }
        var extra=house(-1);d.capture(extra.chunk(),List.of(extra),0);
        assertEquals(1,count(d,"rejectedChunks"));
        d.checkChunk(0,-1,"village",List.of(house(0)));
        assertThrows(Reject.class,()->d.requireChunk(-1,-1));accounting(d);
    }
    @Test void initialFactsAreImmutableAndNegativeChunksAreExact(){
        var d=run();var a=house(-17);var list=new ArrayList<>(List.of(a));
        assertEquals(ChunkPos.asLong(-2,-1),a.chunk());
        d.capture(a.chunk(),list,0);list.clear();
        d.checkChunk(-2,-1,"village",List.of(a));
        assertEquals(Reason.WAITING,assertThrows(Reject.class,()->d.requireChunk(-1,-1)).reason);
        d.capture(ChunkPos.asLong(-1,-1),List.of(),2);
        d.checkChunk(-1,-1,"village",List.of());
        assertThrows(Reject.class,()->d.checkChunk(-1,-1,"village",List.of(house(-1))));
        accounting(d);
    }
    @Test void lostMovedReplacedAddedOrOpenedMembersCannotBecomeASmallerBuilding(){
        var d=run();var a=house(1);var b=house(2);
        d.capture(a.chunk(),List.of(a,b),0);
        var altered=new Stamp(new Site(OVER,b.site().key(),"chest",HOUSE,901),b.position());
        for(var now:List.of(List.of(a),List.of(a,house(3)),List.of(a,altered),List.of(a,b,house(4)),
                List.of(a,a),List.of(a,at(2,"minecraft:chests/village/village_fisher")))){
            assertEquals(Reason.CHANGED,assertThrows(Reject.class,()->d.checkChunk(0,-1,"village",now)).reason);
        }
        d.checkChunk(0,-1,"village",List.of(b,a,at(3,"minecraft:chests/shipwreck_map")));
        assertThrows(Reject.class,()->d.requireGroup(a,List.of(b)));
        assertThrows(Reject.class,()->d.requireGroup(a,List.of(a,a)));
        assertThrows(Reject.class,()->d.requireGroup(a,List.of(a,altered)));
    }
    @Test void firstSuccessfulProbeConsumesTheWholeGroupOnce(){
        var d=run();var a=house(-1);var b=house(1);
        d.capture(a.chunk(),List.of(a),0);
        d.tick(1,s->fail("premature"));
        d.tick(6,s->{d.requireChunk(0,-1);return List.of(s);});
        assertEquals(1,count(d,"retries"));assertEquals(1,count(d,"NO_EVIDENCE"));
        d.capture(b.chunk(),List.of(b),7);
        d.tick(13,s->{d.requireGroup(s,List.of(a,b));return List.of(a,b);});
        d.tick(200,s->fail("duplicate probe"));
        assertThrows(Reject.class,()->d.requireGroup(b,List.of(a,b)));
        assertEquals(2,count(d,"registered"));assertEquals(1,count(d,"groups"));accounting(d);
    }
    @Test void pendingRetriesExpireWithoutClosingOtherProbes(){
        var d=run();var a=house(2);var b=house(3);d.capture(a.chunk(),List.of(a,b),0);
        for(int i=0;i<=1500;i++)d.tick(i,s->{throw new Reject(Reason.WAITING,"not loaded");});
        assertEquals(2,count(d,"expired"));assertEquals(16,count(d,"attempts"));
        assertEquals(14,count(d,"retries"));assertEquals(0,count(d,"pending"));accounting(d);
    }
    @Test void oneProbePerTickExceptionsIsolatedAndStoppingDoesNotLeaveJobs(){
        var d=run();
        d.capture(house(1).chunk(),List.of(house(1),house(2),house(3),house(4)),0);
        d.tick(6,s->{throw new Reject(Reason.CONFLICT,"manual");});
        assertEquals(3,count(d,"pending"));
        d.tick(7,s->{throw new IllegalArgumentException("no proof");});
        d.tick(8,s->{throw new ReflectiveOperationException("optional API");});
        d.end("operator");d.tick(100,a->fail("stopped"));d.end("operator");
        assertFalse(d.running());assertEquals(1,count(d,"abandoned"));
        for(String k:List.of("CONFLICT","UNSUPPORTED","ERROR"))assertEquals(1,count(d,k));
        accounting(d);
    }
    @Test void unloadedAndUnexpandedWaitsAreNotAbsenceOfGenerationEvidence(){
        var d=run();var a=house(1);d.capture(a.chunk(),List.of(a),0);
        d.tick(8,s->{throw new Reject(Delay.UNLOADED,"neighbour");});
        d.tick(28,s->{throw new Reject(Reason.WAITING,"deferred block entity");});
        d.tick(68,s->List.of(a));
        assertEquals(0,count(d,"NO_EVIDENCE"));assertEquals(1,count(d,"UNLOADED"));
        assertEquals(1,count(d,"NOT_READY"));assertEquals(1,count(d,"groups"));accounting(d);
    }
    @Test void markerLossAbandonsEvenTheCurrentTask(){
        var d=run();d.capture(house(1).chunk(),List.of(house(1)),0);
        d.tick(6,a->{d.end("marker");throw new Reject(Reason.WAITING,"lost");});
        assertFalse(d.running());assertEquals(1,count(d,"abandoned"));accounting(d);
    }
    @Test void sparsePieceFootprintsIncludeSeamsOnceWithoutEmptyCorners(){
        var west=new BoundingBox(-1,50,-16,15,64,0);
        var longHall=new BoundingBox(0,40,0,16*30,52,0);
        var south=new BoundingBox(0,55,0,15,60,16*25);
        var parts=BuildingScan.footprint(List.of(west,longHall,south));
        assertEquals(59,parts.size());
        assertEquals(3,parts.get(ChunkPos.asLong(0,0)).size());
        assertFalse(parts.containsKey(ChunkPos.asLong(30,25)));
        assertTrue(parts.containsKey(ChunkPos.asLong(-1,-1)));
        assertTrue(parts.containsKey(ChunkPos.asLong(30,0)));
        assertTrue(parts.containsKey(ChunkPos.asLong(0,25)));
        assertEquals(Reason.LIMIT,assertThrows(Reject.class,()->BuildingScan.footprint(
                List.of(new BoundingBox(0,0,0,16*256,1,0)))).reason);
        assertThrows(Reject.class,()->BuildingScan.footprint(Collections.nCopies(8193,west)));
        assertThrows(Reject.class,()->BuildingScan.footprint(List.of()));
    }
    @Test void noEvictionAndNoPartialProofOnOverflowOrHostMismatch(){
        var d=run();var a=house(1);
        d.capture(a.chunk(),List.of(a,a),0);
        d.capture(a.chunk(),Collections.nCopies(257,a),0);
        d.capture(0,List.of(a),0);
        d.capture(a.chunk(),List.of(at(1,"minecraft:chests/end_city_treasure")),0);
        assertEquals(4,count(d,"rejectedChunks"));
        assertEquals(0,count(d,"chunks"));
        d.capture(a.chunk(),List.of(a),0);
        d.capture(a.chunk(),List.of(),0);
        for(int i=0;i<BuildingDiscovery.MAX_CHUNKS;i++)d.capture(i,List.of(),0);
        assertEquals(BuildingDiscovery.MAX_CHUNKS,count(d,"chunks"));
        assertEquals(6,count(d,"rejectedChunks"));d.checkChunk(0,-1,"village",List.of(a));accounting(d);
    }
    @Test void stampedMineshaftRequiresTheOriginalVehiclePositionAndSeed(){
        var d=run();var list=new ArrayList<Stamp>();var tag=new CompoundTag();var pos=new ListTag();
        for(double v:new double[]{-0.25,35.4,-1.3})pos.add(DoubleTag.valueOf(v));
        tag.put("Pos",pos);tag.putString("LootTable","minecraft:chests/abandoned_mineshaft");
        tag.putString("id","minecraft:chest_minecart");tag.putLong("LootTableSeed",33);
        assertThrows(IllegalArgumentException.class,()->NaturalBuildings.cart(list,OVER,tag));
        var uuid=UUID.randomUUID();tag.putUUID("UUID",uuid);var before=tag.copy();
        NaturalBuildings.cart(list,OVER,tag);assertEquals(before,tag);
        var a=list.get(0);assertEquals("c:"+uuid,a.site().key());assertEquals("mine",a.family());
        assertEquals(new BlockPos(-1,35,-2),BlockPos.of(a.position()));
        d.capture(a.chunk(),list,0);
        var moved=new Stamp(a.site(),new BlockPos(-2,35,-2).asLong());
        assertThrows(Reject.class,()->d.checkChunk(-1,-1,"mine",List.of(moved)));
        d.checkChunk(-1,-1,"mine",list);
        tag.putUUID("UUID",UUID.randomUUID());var copy=new ArrayList<Stamp>();
        NaturalBuildings.cart(copy,OVER,tag);
        assertThrows(Reject.class,()->d.checkChunk(-1,-1,"mine",copy));
    }
    @Test void packedInputsIgnorePlayerInventoriesAndNonMatchingDimensions(){
        var list=new ArrayList<Stamp>();var pos=new BlockPos(10,44,10);var tag=new CompoundTag();
        tag.put("Items",new ListTag());NaturalBuildings.block(list,OVER,pos,"chest",tag);
        tag.putString("LootTable",HOUSE);tag.putLong("LootTableSeed",73);
        NaturalBuildings.block(list,"minecraft:the_end",pos,"chest",tag);
        NaturalBuildings.block(list,"dimdoors:dungeon_pockets",pos,"chest",tag);
        assertTrue(list.isEmpty());
        tag.remove("Items");NaturalBuildings.block(list,OVER,pos,"chest",tag);
        assertEquals(1,list.size());assertEquals(73,list.get(0).site().seed());
        tag.putString("LootTable",EngineerLoot.ROOT);NaturalBuildings.block(list,OVER,pos,"crate",tag);
        assertEquals("village",list.get(1).family());
        tag.putString("LootTable",RoomOrigin.ROOT);NaturalBuildings.block(list,OVER,pos,"chest",tag);
        assertEquals("room",list.get(2).family());
        tag.putString("LootTable","expedition:city_wrappers/minecraft/chests/end_city_treasure");
        NaturalBuildings.block(list,OVER,pos,"chest",tag);
        assertEquals("city",list.get(3).family());
    }
    @Test void automaticGroupRetainsSharesAndRunAcrossRestart(){
        var l=new ExteriorLedger();var d=run();var a=house(1);var b=house(2);
        var sites=List.of(new Member(a.site(),0),new Member(b.site(),0));
        var pool=l.enroll(VILLAGE,sites,d.mode,d.id);
        assertEquals(2930,pool.limits.cap36());
        assertEquals(pool.limits.cap36(),pool.limits.shares().stream().mapToInt(s->s.base36()).sum());
        assertThrows(IllegalArgumentException.class,()->l.enroll(VILLAGE,sites,Mode.SETTLE,run().id));
        var restored=ExteriorLedger.load(l.save(new CompoundTag()));
        assertEquals(pool.limits,restored.pools.get(VILLAGE).limits);
        assertEquals(d.id,restored.get(a.site().key()).report().getAsJsonObject("building").get("discovery").getAsString());
        assertTrue(restored.get(b.site().key()).ready(b.site(),l.get(b.site().key()).ticket));
        restored.withdraw(restored.pools.get(VILLAGE));assertTrue(restored.entries().isEmpty());
        assertNull(l.arm(house(3).site(),Mode.SETTLE).discovery);
    }
    @Test void openingOrdersInAllThreeHostsRespectUnopenedSharesAndSurviveReload(){
        for(String[] sample:List.of(
                new String[]{OVER,"village_plains","village/village_plains_house","village/village_armorer"},
                new String[]{"minecraft:the_nether","bastion_remnant","bastion_other","bastion_treasure"},
                new String[]{"minecraft:the_end","end_city","end_city_treasure","end_city_treasure"})){
            for(var mode:Mode.values())for(boolean reverse:List.of(false,true)){
                var l=new ExteriorLedger();var d=new BuildingDiscovery(sample[0],mode);
                var members=new ArrayList<Member>();
                for(int i=0;i<2;i++){
                    var site=new Site(d.host,"b:"+(21+i),"chest","minecraft:chests/"+sample[i+2],59+i);
                    members.add(new Member(site,0));
                }
                var id="vanilla/minecraft:"+sample[1]+"/-2/3";
                var pool=l.enroll(id,members,mode,d.id);
                int remaining=pool.limits.cap36();
                for(int i=0;i<2;i++){
                    var e=pool.entries.get(reverse?1-i:i);
                    var budget=pool.available(e);
                    assertTrue(budget.total()<=remaining);
                    if(i==0)assertEquals(e.share.base36(),budget.total());
                    var rows=List.of(new ExteriorStructure.Row("minecraft:iron_ingot",63,144,ExteriorStructure.Source.BASE,-1,0),
                            new ExteriorStructure.Row("minecraft:shield",1,0,ExteriorStructure.Source.EXTRA,0,270));
                    var plan=ExteriorStructure.decide(e.risk,budget.total(),budget.dynamic(),rows);
                    assertTrue(l.hold(e.site,e.ticket,budget,plan,0,i==0));
                    remaining-=plan.plan().kept36();
                    int paid=mode==Mode.SETTLE?plan.plan().kept36():plan.plan().raw36();
                    l.finish(e,paid,mode==Mode.SETTLE?plan.granted36():plan.asked36());
                    assertFalse(l.hold(e.site,e.ticket,budget,plan,0,true));
                    l=ExteriorLedger.load(l.save(new CompoundTag()));pool=l.pools.get(id);
                    assertEquals(d.id,pool.entries.get(0).discovery);pool.validate();
                }
                assertTrue(remaining>=0);
            }
        }
    }
    @Test void partialOrForgedAutomaticEvidenceIsNotTreatedAsManual(){
        var l=new ExteriorLedger();var d=run();
        var sites=List.of(new Member(house(1).site(),0),new Member(house(2).site(),0));
        assertThrows(IllegalArgumentException.class,()->l.enroll(VILLAGE,sites,d.mode,"bad"));
        assertTrue(l.entries().isEmpty());
        l.enroll(VILLAGE,sites,d.mode,d.id);
        var saved=l.save(new CompoundTag());
        var row=saved.getList("Entries",Tag.TAG_COMPOUND).getCompound(0);
        row.remove("Discovery");assertThrows(IllegalArgumentException.class,()->ExteriorLedger.load(saved));
        row.putString("Discovery",run().id);assertThrows(IllegalArgumentException.class,()->ExteriorLedger.load(saved));
        row.remove("Group");assertThrows(IllegalArgumentException.class,()->ExteriorLedger.load(saved));
    }
}
