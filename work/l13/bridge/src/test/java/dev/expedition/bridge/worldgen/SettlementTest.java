package dev.expedition.bridge.worldgen;

import com.google.gson.JsonObject;
import dev.expedition.bridge.city.*;
import dev.expedition.bridge.domain.ExteriorStructure.Footprint;
import dev.expedition.bridge.domain.NaturalEntryPlan;
import dev.expedition.bridge.storage.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.bridge.worldgen.SettlementSite.*;

class SettlementTest {
    final NaturalEntryPlan.Policy old=NaturalEntryPlan.Policy.defaults(), policy=old.forSettlements();
    @Test void oldWorldAndNewWorldKeepTheirOwnPlans(){
        assertFalse(NaturalEntryNbt.write(old).contains("SettlementLayout"));
        assertEquals(4,policy.regionChunks());
        assertEquals(48,policy.minDistance());
        assertEquals(old.weights(),policy.weights());
        assertSame(policy,policy.forSettlements());
        for(var p:List.of(old,policy)){
            var data=new ExpeditionSavedData();
            data.initializeNaturalPolicy(p);
            var plan=new NaturalEntryPlan(-12345,p);
            var candidate=plan.region(-3,7).get(0);
            data.recordNaturalAttempt(candidate.id());
            var saved=ExpeditionSavedData.load(data.save(new CompoundTag()));
            assertEquals(p,saved.initializeNaturalPolicy(p==old?policy:old));
            assertTrue(saved.naturalAttempted(candidate.id()));
            assertEquals(plan.region(-3,7),new NaturalEntryPlan(-12345,saved.naturalPolicy()).region(-3,7));
        }
    }
    @Test void malformedAndWrongDimensionAreNotDowngraded(){
        var data=new ExpeditionSavedData();
        assertThrows(IllegalArgumentException.class,()->data.initializeNaturalPolicy("minecraft:the_end",policy));
        assertThrows(IllegalArgumentException.class,()->new NaturalEntryPlan(4,policy,"minecraft:the_nether"));
        var layout=NaturalEntryNbt.write(policy);
        layout.putInt("SettlementLayout",1);
        assertThrows(IllegalArgumentException.class,()->NaturalEntryNbt.read(layout));
        layout.putString("SettlementLayout","2");
        assertThrows(IllegalArgumentException.class,()->NaturalEntryNbt.read(layout));
        data.initializeNaturalPolicy(policy);
        var save=data.save(new CompoundTag());
        save.getList("NaturalPolicies",10).getCompound(0).putString("Dimension","minecraft:the_nether");
        assertThrows(IllegalArgumentException.class,()->ExpeditionSavedData.load(save));
    }
    @Test void oneChunkBufferIncludesDiagonalsNotTheWholeNeighborhood(){
        assertTrue(SettlementReserve.protects("minecraft:village_savanna",true));
        assertTrue(SettlementReserve.protects("born_in_chaos_v1:farm",false));
        assertFalse(SettlementReserve.protects("other:farm",false));
        var seen=new HashSet<ChunkPos>();
        assertFalse(SettlementReserve.near(-1,-1,(x,z)->{seen.add(new ChunkPos(x,z));return false;}));
        assertEquals(8,seen.size());
        assertFalse(seen.contains(new ChunkPos(-1,-1)));
        assertTrue(seen.contains(new ChunkPos(0,-2)));
        assertFalse(SettlementReserve.near(-1,-1,(x,z)->x==1));
    }
    @Test void farmAvoidsActualRoadsAndHomesAcrossChunkEdges(){
        var farm=new BoundingBox(-17,64,0,0,73,12);
        assertTrue(FarmSeparation.conflict(farm,List.of(new BoundingBox(-19,58,3,-19,58,30))));
        assertTrue(FarmSeparation.conflict(farm,List.of(new BoundingBox(1,65,13,3,71,20))));
        assertFalse(FarmSeparation.conflict(farm,List.of(new BoundingBox(3,65,13,3,71,20))));
        assertFalse(FarmSeparation.conflict(farm,List.of(new BoundingBox(-1,80,3,3,81,20))));
        assertFalse(FarmSeparation.conflict(farm,List.of()));
    }
    @Test void abandonedSavannaFarmReplaysBothRoadsRelativeToTheOriginalStart(){
        var farm=new BoundingBox(0,0,0,17,9,12);
        var straight8=new BoundingBox(-1,0,6,14,1,15);
        var straight9=new BoundingBox(15,-2,1,30,-1,23);
        for(var road:List.of(straight8,straight9))
            assertTrue(FarmSeparation.conflict(farm,List.of(road)));
        assertFalse(FarmSeparation.conflict(new BoundingBox(-32,0,0,-15,9,12),List.of(straight8,straight9)));
    }
    @Test void twoIndependentMovesCannotMeetInTheMiddle(){
        var a=new ChunkPos(-7,-7);
        for(var b:List.of(new ChunkPos(0,0),new ChunkPos(-7,0),new ChunkPos(-1,2))){
            var bs=FarmSeparation.alternatives(b);
            var nearby=List.of(a);
            for(var x:FarmSeparation.alternatives(a))if(FarmSeparation.owns(a,x,List.of(b))){
                assertTrue(FarmSeparation.range(x,b)>=3);
                for(var y:bs)if(FarmSeparation.owns(b,y,nearby))assertTrue(FarmSeparation.range(x,y)>=3);
            }
        }
    }
    @Test void replacementIsBoundedAndReferencesRemainInRange(){
        var home=new ChunkPos(-9,17);
        var sites=FarmSeparation.alternatives(home);
        assertEquals(120,new HashSet<>(sites).size());
        assertEquals(sites,FarmSeparation.alternatives(home));
        assertFalse(sites.contains(home));
        int dist=0;
        for(var site:sites){
            int d=(site.x-home.x)*(site.x-home.x)+(site.z-home.z)*(site.z-home.z);
            assertTrue(d>=dist);dist=d;
            int x=site.getMinBlockX(),z=site.getMinBlockZ();
            assertTrue(FarmSeparation.fits(home,new BoundingBox(x-17,65,z-17,x+17,74,z+17)));
        }
        assertFalse(FarmSeparation.fits(home,new BoundingBox(0,0,0,1,1,1)));
    }
    @Test void realPieceRequiredAndOneNearbyRoadCanVetoAnotherPiece(){
        var house=new BoundingBox(-20,64,2,-8,70,6);
        assertTrue(villageEdge(List.of(house),new BlockPos(-4,64,2)));
        assertFalse(villageEdge(List.of(house),new BlockPos(-5,64,2)));
        assertFalse(villageEdge(List.of(house),new BlockPos(5,64,2)));
        assertFalse(villageEdge(List.of(house),new BlockPos(-3,77,2)));
        assertFalse(villageEdge(List.of(house,new BoundingBox(-4,64,5,20,65,7)),new BlockPos(-4,64,2)));
        assertFalse(villageEdge(List.of(),new BlockPos(-4,64,2)));
    }
    static CityPlan.Column col(CityPlan.Ground ground,boolean city,Integer rail,Integer road){
        return new CityPlan.Column(-1,0,city,64,0,0,null,null,ground,null,
                rail==null?null:"STATION",rail,road,null);
    }
    static boolean city(CityPlan.Column col,int x,int y){
        return geometry(new Survey(classify(col,false),col,List.of(),null),new BlockPos(x,y,7));
    }
    @Test void streetSidesOpenSpaceAndTransport(){
        var street=col(CityPlan.Ground.STREET,true,null,null);
        assertTrue(city(street,-13,65));
        assertFalse(city(street,-12,65));
        assertFalse(city(street,-15,65));
        assertFalse(city(street,-13,67));
        assertFalse(city(street,3,65));
        assertTrue(city(col(CityPlan.Ground.PARK,true,null,null),-7,65));
        assertFalse(city(col(CityPlan.Ground.UNKNOWN,true,null,null),-7,65));
        assertFalse(city(col(CityPlan.Ground.OPEN,true,64,null),-7,65));
        assertFalse(city(col(CityPlan.Ground.OPEN,true,null,80),-7,65));
    }
    @Test void villageNeverOverridesBuildingsAndUnknownPlans(){
        var b=new CityPlan.Column(-1,0,true,64,8,0,"tower",new Footprint("tower",-2,0,2,1),
                CityPlan.Ground.OPEN,null,null,null,null,null);
        assertEquals(Land.BUILDING,classify(b,true));
        assertFalse(city(b,-10,64));
        assertEquals(Land.UNRESOLVED,classify(null,true));
        var rural=col(CityPlan.Ground.UNKNOWN,false,null,null);
        assertEquals(Land.WILD,classify(rural,false));
        assertEquals(Land.VILLAGE,classify(rural,true));
        assertFalse(geometry(new Survey(Land.OTHER_STRUCTURE,rural,List.of(),null),new BlockPos(-7,64,7)));
    }
    @Test void waitingForVillageHomeIsDeduplicatedAndUnloadCancels(){
        var q=new RoofPriority();
        var ready=new ArrayList<Long>();
        q.await(13,11);q.await(13,11);q.await(15,11);
        q.forget(15);q.loaded(9,ready::add);
        assertTrue(ready.isEmpty());
        q.loaded(11,ready::add);q.loaded(11,ready::add);
        assertEquals(List.of(13L),ready);
    }
    @Test void exportDoesNotHoldTheEntireWorldOrInventPlacement(){
        var audit=new SettlementAudit();
        for(int i=0;i<300;i++){
            audit.farm(new ChunkPos(i,-i),i==299?null:new ChunkPos(i+1,-i),2);
            audit.preserved(ChunkPos.asLong(i,-i),SettlementReserve.FARM);
            audit.buffer(ChunkPos.asLong(i+1,-i),i,-i,SettlementReserve.FARM);
        }
        var json=audit.snapshot();
        assertEquals(256,json.getAsJsonArray("preserved").size());
        assertEquals(256,json.getAsJsonArray("buffers").size());
        var shifts=json.getAsJsonArray("farmConflicts");
        assertEquals(64,shifts.size());
        assertFalse(shifts.get(63).getAsJsonObject().has("targetX"));
        var c=new NaturalEntryPlan(7,policy).region(0,0).get(0);
        var row=new JsonObject();
        audit.annotate(row,c);
        assertFalse(row.has("land"));
        audit.observe(c,Land.CITY);audit.annotate(row,c);
        assertEquals("CITY",row.get("land").getAsString());
    }
    @Test void simulatedOpportunitiesKeepRareWildernessAndAllDoorWeights(){
        int raw=0,spaced=0,wild=0,towns=0,city=0;
        var terrain=new Random(68538);
        var types=EnumSet.noneOf(NaturalEntryPlan.Type.class);
        for(int seed=-4;seed<4;seed++){
            var plan=new NaturalEntryPlan(seed,policy);
            for(int x=-32;x<32;x++)for(int z=-32;z<32;z++)for(var c:plan.region(x,z)){
                raw++;
                if(!plan.survivesSpacing(c))continue;
                spaced++;
                for(var alt:plan.surfaceOptions(c)){
                    assertEquals(c.id(),alt.id());
                    assertEquals(NaturalEntryPlan.wildernessTicket(c),NaturalEntryPlan.wildernessTicket(alt));
                }
                int t=terrain.nextInt(100);
                if(t<6)city++;
                else if(t<10)towns++;
                else if(NaturalEntryPlan.wildernessTicket(c)){wild++;types.add(c.type());}
            }
        }
        System.out.println("Settlement model raw="+raw+" spaced="+spaced+" cities="+city+" villages="+towns+" wilderness="+wild);
        assertTrue(wild>0&&wild*9<towns+city);
        assertTrue(types.size()>=3);
    }
}
