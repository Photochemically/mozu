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
    @Test void actualPadSpacingForBothDirectionsAndNegativeChunks(){
        int winners=0,extra=0;
        for(int distance:new int[]{16,48,64,83,128}){
            var p=new NaturalEntryPlan.Policy(4,1,2,distance,policy.weights(),true);
            var plan=new NaturalEntryPlan(-9723L,p);
            var groups=new ArrayList<List<NaturalEntryPlan.Candidate>>();
            for(int x=-8;x<=8;x++)for(int z=-8;z<=8;z++)for(var c:plan.region(x,z)){
                var pads=plan.settlementPads(c);
                if(!plan.survivesSpacing(c)){assertTrue(pads.isEmpty());continue;}
                winners++;extra+=pads.size();
                var options=new ArrayList<>(plan.surfaceOptions(c));
                var slots=new HashSet<Integer>();
                options.forEach(a->slots.add(NaturalEntryPlan.padCode(a)));
                var axis=Set.of(2,3,5,7,9,11,12,13);
                int prev=0,extraCount=0,pass=0;
                for(var a:pads){
                    boolean dense=NaturalEntryPlan.infill(c,a);
                    int next=!dense?0:axis.contains(a.x()&15)&&axis.contains(a.z()&15)?1:2;
                    assertTrue(next>=pass);
                    if(next!=pass)prev=0;
                    pass=next;
                    if(dense)extraCount++;
                    if(!dense)assertEquals(0,extraCount);
                    assertTrue(extraCount<=NaturalEntryPlan.INFILL_LIMIT);
                    int r=(a.x()-c.x())*(a.x()-c.x())+(a.z()-c.z())*(a.z()-c.z());
                    assertTrue(r>=prev&&r>0&&r<=(dense?242:64)&&r!=9);
                    prev=r;
                    assertEquals(c.id(),a.id());assertEquals(c.facing(),a.facing());
                    assertEquals(c.contentSeed(),a.contentSeed());assertEquals(c.door(),a.door());
                    assertEquals(c.type(),a.type());assertEquals(c.priority(),a.priority());
                    assertEquals(c.chunkX(),a.chunkX());assertEquals(c.chunkZ(),a.chunkZ());
                    assertTrue(slots.add(NaturalEntryPlan.padCode(a)));
                    assertTrue((a.x()&15)>=2&&(a.x()&15)<=13&&(a.z()&15)>=2&&(a.z()&15)<=13);
                }
                options.addAll(pads);
                for(var other:groups){
                    var base=other.get(0);
                    if(!NaturalEntryPlan.tooClose(base.x(),base.z(),c.x(),c.z(),distance+16))continue;
                    for(var a:other)for(var b:options)
                        assertFalse(NaturalEntryPlan.tooClose(a.x(),a.z(),b.x(),b.z(),distance));
                }
                groups.add(options);
            }
            // Results survive LRU eviction. A changed source cannot substitute a stored UUID.
            var fresh=new NaturalEntryPlan(-9723L,p);
            for(var bucket:groups){
                var c=bucket.get(0);
                assertEquals(fresh.settlementPads(c),plan.settlementPads(c));
            }
        }
        assertTrue(winners>500&&extra>5000);
    }
    @Test void onlyTicketedWildernessHasShortPrefixAndTheLegacyPlanHasNone(){
        var before=new NaturalEntryPlan(712,old);
        var plan=new NaturalEntryPlan(712,policy);
        assertThrows(IllegalArgumentException.class,()->before.settlementPads(before.region(0,0).get(0)));
        for(int i=-2000;i<2000;i++)for(var c:plan.region(i,-1)){
            if(plan.wildernessPads(c).isEmpty())continue;
            var pad=plan.settlementPads(c).get(0);
            for(var land:Land.values()){
                var survey=new Survey(land,null,List.of(),null);
                assertEquals(land==Land.CITY||land==Land.VILLAGE||land==Land.WILD,belongs(plan,survey,c,pad));
            }
            assertThrows(IllegalArgumentException.class,()->plan.settlementPads(pad));
            assertTrue(belongs(plan,new Survey(Land.WILD,null,List.of(),null),c,c));
            return;
        }
        fail("missing wilderness ticket");
    }
    @Test void rejectCliffsBlockedExitsProtectedEquipmentAndPavedVillageInteriors(){
        var open=new Tile(true,true,false,true,true);
        var gap=new Tile(false,true,false,true,true);
        var blocked=new Tile(true,true,false,false,false);
        var grass=new Tile(true,true,false,false,true);
        assertEquals(Rejection.OK,inspect(open,Land.CITY,0,0,0));
        assertEquals(Rejection.FLOOR,inspect(gap,Land.VILLAGE,0,1,2));
        assertEquals(Rejection.RIM,inspect(gap,Land.CITY,2,2,3));
        assertEquals(Rejection.UTILITY,inspect(new Tile(true,true,true,true,true),Land.CITY,-2,-2,0));
        assertEquals(Rejection.VILLAGE_FLOOR,inspect(new Tile(true,false,false,true,true),Land.VILLAGE,1,1,0));
        assertEquals(Rejection.LANE,inspect(blocked,Land.CITY,-2,0,3));
        assertEquals(Rejection.OK,inspect(blocked,Land.CITY,-2,0,2));
        assertEquals(Rejection.OK,inspect(grass,Land.VILLAGE,1,-1,2));
        assertEquals(Rejection.SPACE,inspect(grass,Land.VILLAGE,0,0,2));
        assertEquals(Rejection.OK,inspect(grass,Land.WILD,0,1,2));
        assertEquals(Rejection.SPACE,inspect(grass,Land.WILD,0,0,2));
        assertEquals(Rejection.LANE,inspect(blocked,Land.VILLAGE,1,-2,1));
        assertEquals(Rejection.OK,inspect(blocked,Land.VILLAGE,2,-2,1));
    }
    @Test void wildPrefixNeverRerollsAndRequiresTicketAtWrite(){
        var plan=new NaturalEntryPlan(19081,policy);
        var wild=new Survey(Land.WILD,null,List.of(),null);
        int hits=0,full=0;
        for(int i=-4000;i<4000;i++)for(var c:plan.region(i,i/7)){
            var shortList=plan.wildernessPads(c);
            if(!NaturalEntryPlan.wildernessTicket(c)){
                assertTrue(shortList.isEmpty());
                assertFalse(belongs(plan,wild,c,c));
                continue;
            }
            var pads=plan.settlementPads(c);
            var near=pads.stream().filter(a->{
                int x=c.x()-a.x(),z=c.z()-a.z();
                return x*x+z*z<=64&&!NaturalEntryPlan.infill(c,a);
            }).limit(32).toList();
            assertEquals(near,shortList);
            for(var p:pads)assertEquals(near.contains(p),belongs(plan,wild,c,p));
            if(!shortList.isEmpty())hits++;
            if(shortList.size()==32)full++;
        }
        assertTrue(hits>5&&full>0);
    }
    @Test void noEntranceBetweenHousesOrAcrossAVillagePinchPoint(){
        var pos=new BlockPos(-16,64,0);
        var left=new BoundingBox(-28,61,-6,-21,65,6);
        var right=new BoundingBox(-12,63,1,-7,65,6);
        assertFalse(villageEdge(List.of(right,left),pos));
        assertFalse(villageEdge(List.of(left,right),pos));
        assertTrue(villageEdge(List.of(left,new BoundingBox(-9,61,0,-1,65,3)),pos));
        assertTrue(villageEdge(List.of(left,new BoundingBox(-12,80,1,-8,81,6)),pos));
        assertFalse(villageEdge(List.of(new BoundingBox(-17,64,-9,-15,66,-4),
                new BoundingBox(-16,65,6,-15,67,7)),pos));
    }
    @Test void projectedRoadStillProtectsFarmAtDifferentPlanHeight(){
        var farm=new BoundingBox(80,104,-10,97,113,2);
        var road=new BoundingBox(82,58,-5,83,60,15);
        assertFalse(FarmSeparation.conflict(farm,List.of(FarmSeparation.projection(road,false))));
        assertTrue(FarmSeparation.conflict(farm,List.of(FarmSeparation.projection(road,true))));
        assertEquals(58,road.minY());
    }
    @Test void anchorIndexMatchesEveryOriginalIntersectionAtSignedBoundaries(){
        var random=new Random(256L);
        for(int i=0;i<120;i++){
            var home=new ChunkPos(i-61,12-i);
            var pieces=new ArrayList<BoundingBox>();
            for(int p=0;p<i%39;p++){
                int x=home.getMinBlockX()+random.nextInt(200)-100,z=home.getMinBlockZ()+random.nextInt(200)-100;
                pieces.add(new BoundingBox(x,42,z,x+random.nextInt(28),56,z+random.nextInt(27)));
            }
            var mask=new FarmSeparation.Anchors(home,pieces);
            for(var alt:FarmSeparation.alternatives(home)){
                int x=alt.getMinBlockX(),z=alt.getMinBlockZ();
                assertEquals(pieces.stream().anyMatch(p->p.intersects(x-1,z-1,x+1,z+1)),mask.occupied(alt));
            }
        }
    }
    @Test void structureLabelReuseIncludesNegativesAndIsLocalToOneCheck(){
        var seen=new int[1];
        var labels=new SettlementReserve.Labels<String>(id->{seen[0]++;return id.equals("ok")?id:null;});
        for(int i=0;i<9;i++){assertNull(labels.get("other"));assertEquals("ok",labels.get("ok"));}
        assertEquals(2,seen[0]);
        assertNull(labels.get(new String("other")));assertEquals(3,seen[0]);
        assertEquals("changed",new SettlementReserve.Labels<String>(s->"changed").get("other"));
    }
    @Test void lanesBothWaysAndGrassNeverInsideDoor(){
        for(int facing=0;facing<4;facing++){
            assertEquals(facing%2==0,lane(0,2,facing));assertEquals(facing%2==0,lane(0,-2,facing));
            assertEquals(facing%2==1,lane(-2,0,facing));assertEquals(facing%2==1,lane(2,0,facing));
        }
        assertTrue(clear(false,true,false,true));
        assertFalse(clear(true,true,false,true));
        assertFalse(clear(false,false,false,true));
        assertFalse(clear(false,true,false,false));
        assertTrue(clear(true,true,true,false));
    }
    @Test void previewCacheNeverSharesMutablePieceOrLeaksAcrossSessions(){
        var cache=new VillagePreviews();
        var original=new BoundingBox(1,2,3,4,5,6);
        cache.nearby(-1,()->List.of(original));
        original.move(10,0,0);
        var hit=cache.nearby(-1,()->fail("planned twice"));
        assertEquals(1,hit.get(0).minX());
        hit.get(0).move(10,0,0);
        assertEquals(1,cache.nearby(-1,()->fail("planned twice")).get(0).minX());
        assertEquals(new VillagePreviews.Stats(2,1,1),cache.stats());
        assertTrue(new VillagePreviews().nearby(-1,List::of).isEmpty());
        for(int i=0;i<200;i++)cache.nearby(i,List::of);
        assertEquals(64,cache.stats().entries());
        assertTrue(cache.nearby(-1,List::of).isEmpty());
    }
    @Test void previewExceptionOrOversizeDoesNotPoisonLaterWork(){
        var cache=new VillagePreviews();
        assertThrows(IllegalStateException.class,()->cache.nearby(0,()->{throw new IllegalStateException();}));
        var large=Collections.nCopies(513,new BoundingBox(1,2,3,4,5,6));
        assertSame(large,cache.nearby(0,()->large));
        assertEquals(0,cache.stats().entries());
        assertTrue(cache.nearby(0,List::of).isEmpty());
        assertTrue(cache.nearby(0,()->fail("empty plan lost")).isEmpty());
    }
    @Test void waitAndRetryKeepOnlyTheFinalSiteEvidence(){
        var audit=new SettlementAudit();
        var c=new NaturalEntryPlan(7,policy).region(0,0).get(0);
        audit.observe(c,Land.VILLAGE);
        audit.probes(c,new Evidence(Map.of(Rejection.WAIT,1),25,0));
        audit.observe(c,Land.VILLAGE);
        var a=new JsonObject();audit.annotate(a,c);assertFalse(a.has("probes"));
        audit.probes(c,new Evidence(Map.of(Rejection.RIM,2,Rejection.OK,1),40,12));
        var b=new JsonObject();audit.annotate(b,c);
        var evidence=b.getAsJsonObject("probes");
        assertEquals(12,evidence.get("hits").getAsInt());
        assertEquals(2,evidence.getAsJsonObject("attempts").get("RIM").getAsInt());
        assertFalse(evidence.getAsJsonObject("attempts").has("WAIT"));
    }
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

    @Test void b2CherryCandidatesKeepTheirOriginalDrawAndCanReachTheSafePads(){
        var plan=new NaturalEntryPlan(-9303127,policy);
        for(int[] row:List.of(new int[]{4364,4954,29,4357,4953},new int[]{5050,4072,24,5047,4076})){
            var c=plan.chunk(row[0]>>4,row[1]>>4).stream().filter(v->v.x()==row[0]&&v.z()==row[1]).findFirst().orElseThrow();
            assertEquals(NaturalEntryPlan.Type.CHERRY,c.type());
            var pads=plan.wildernessPads(c);
            assertEquals(32,pads.size());
            var p=pads.get(row[2]-1);
            assertEquals(row[3],p.x());assertEquals(row[4],p.z());
            assertEquals(c.id(),p.id());assertEquals(c.contentSeed(),p.contentSeed());
            assertEquals(c.facing(),p.facing());assertEquals(c.type(),p.type());
            assertEquals(c.chunkX(),p.chunkX());assertEquals(c.chunkZ(),p.chunkZ());
        }
    }

    @Test void townInfillComesLastAndCanNeverBeBorrowedByTicketedWilderness(){
        var plan=new NaturalEntryPlan(712,policy);
        var sparse=Set.of(2,3,5,7,9,11,12,13);
        int hits=0;
        for(int i=-1200;i<1200;i++)for(var c:plan.region(i,2)){
            if(!plan.survivesSpacing(c)||!NaturalEntryPlan.wildernessTicket(c))continue;
            var pads=plan.settlementPads(c);
            var original=pads.stream().filter(p->sparse.contains(p.x()&15)&&sparse.contains(p.z()&15)
                    &&(p.x()-c.x())*(p.x()-c.x())+(p.z()-c.z())*(p.z()-c.z())<=64).toList();
            assertEquals(original,pads.subList(0,original.size()));
            assertEquals(original.stream().limit(32).toList(),plan.wildernessPads(c));
            if(original.size()==pads.size())continue;
            var extra=pads.get(original.size());
            for(var land:Land.values())
                assertEquals(land==Land.CITY||land==Land.VILLAGE,belongs(plan,new Survey(land,null,List.of(),null),c,extra));
            hits++;
        }
        assertTrue(hits>1);
    }

    @Test void pruningBoxesNeverChangesVillageProtectionAtAChunkBoundary(){
        var at=new ChunkPos(-5,3);
        int x=at.getMinBlockX(),z=at.getMinBlockZ();
        var random=new Random(12);
        for(int i=0;i<128;i++){
            var pieces=new ArrayList<BoundingBox>();
            for(int j=0;j<5;j++){
                int a=x-25+random.nextInt(70),b=z-25+random.nextInt(70);
                pieces.add(new BoundingBox(a,64,b,a+random.nextInt(7),68,b+random.nextInt(8)));
            }
            var kept=pieces.stream().filter(box->inRange(at,box)).toList();
            for(int a=2;a<=13;a++)for(int b=2;b<=13;b++){
                var p=new BlockPos(x+a,64,z+b);
                assertEquals(villageEdge(pieces,p),villageEdge(kept,p));
            }
        }
    }

    @Test void masksAreAnExactHorizontalPrefilterIncludingNegativeChunkEdges(){
        var random=new Random(7732);
        for(int i=0;i<128;i++){
            var at=new ChunkPos(i-94,51-i);
            int x=at.getMinBlockX(),z=at.getMinBlockZ();
            var pieces=new ArrayList<BoundingBox>();
            for(int j=0;j<i%15;j++){
                int a=x-19+random.nextInt(49),b=z-19+random.nextInt(49);
                pieces.add(new BoundingBox(a,64,b,a+random.nextInt(11),70,b+random.nextInt(10)));
            }
            var mask=new VillageMask(at,pieces);
            boolean any=false;
            for(int a=0;a<16;a++)for(int b=0;b<16;b++){
                int px=x+a,pz=z+b;
                boolean allowed=a>=2&&a<=13&&b>=2&&b<=13
                        &&pieces.stream().anyMatch(box->box.intersects(px-12,pz-12,px+12,pz+12))
                        &&pieces.stream().noneMatch(box->box.intersects(px-3,pz-3,px+3,pz+3));
                assertEquals(allowed,mask.possible(px,pz));
                any|=allowed;
                if(a>=2&&a<=13&&b>=2&&b<=13)for(int y:new int[]{55,58,65,76,78})
                    if(villageEdge(pieces,new BlockPos(px,y,pz)))assertTrue(allowed);
            }
            assertEquals(!any,mask.empty());
            assertFalse(mask.possible(x-1,z+2));
        }
    }

    @Test void onlyUnmaskedInfillConsumesExtraChecks(){
        var b=new SettlementSite.Infill();
        for(int i=0;i<48;i++)assertEquals(SettlementSite.Step.SKIP,b.next(true,false));
        for(int i=0;i<28;i++)assertEquals(SettlementSite.Step.CHECK,b.next(true,true));
        assertEquals(48,b.clipped);
        assertEquals(28,b.tried);
        assertFalse(b.capped);
        assertEquals(SettlementSite.Step.STOP,b.next(true,false));
        assertTrue(b.capped);
        assertEquals(SettlementSite.Step.CHECK,b.next(false,true));
        assertEquals(28,b.tried);
    }

    @Test void cityPrefixHasSameRankAndDoesNotSpendExtraOnAxialShifts(){
        var plan=new NaturalEntryPlan(-9723L,policy);
        int checked=0;
        for(int i=-4;i<=4;i++)for(var c:plan.region(i,0)){
            var all=plan.settlementPads(c);
            var city=plan.cityPads(c);
            assertEquals(all.subList(0,city.size()),city);
            for(var axial:plan.surfaceOptions(c))assertFalse(NaturalEntryPlan.infill(c,axial));
            long n=all.stream().filter(p->NaturalEntryPlan.infill(c,p)).count();
            assertEquals(Math.min(29,n),city.stream().filter(p->NaturalEntryPlan.infill(c,p)).count());
            if(n>29)checked++;
        }
        assertTrue(checked>0);
    }

    @Test void cohortTracksFirstWriteOnlyAndDoesNotLoseAnUnloadedSite(){
        var book=new SettlementCensus();
        var c=new NaturalEntryPlan(11,policy).region(0,0).get(0);
        book.accept(0,List.of(c));book.accept(0,List.of(c));
        book.note(c.id(),"WAIT_CITY",null);
        assertEquals(1,book.snapshot().getAsJsonObject("byLand").getAsJsonObject("UNKNOWN").get("WAIT").getAsInt());
        book.note(c.id(),"WRITING",Land.CITY);
        book.note(c.id(),"WAIT_ROOF",null);
        assertEquals(1,book.snapshot().getAsJsonObject("byLand").getAsJsonObject("CITY").get("WRITING").getAsInt());
        for(int i=1;i<=8192;i++)book.accept(i,List.of());
        book.note(c.id(),"SHIFTED",Land.CITY);
        var before=book.snapshot();
        book.note(c.id(),"PLACED",Land.VILLAGE);
        book.note(UUID.randomUUID(),"PLACED",Land.CITY);
        assertEquals(before,book.snapshot());
        assertEquals(8192,before.get("chunks").getAsInt());
        assertTrue(before.get("capped").getAsBoolean());
        assertEquals(1,before.get("candidates").getAsInt());
        assertEquals(1,before.getAsJsonObject("byLand").getAsJsonObject("CITY").get("SHIFTED").getAsInt());
    }
}
