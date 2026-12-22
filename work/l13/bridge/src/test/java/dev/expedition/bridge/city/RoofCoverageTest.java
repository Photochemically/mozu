package dev.expedition.bridge.city;

import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.storage.ExpeditionSavedData;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

class RoofCoverageTest {
    private static final String KEY="CityRoofCoverageV1";
    private static long key(int x,int z){return RoofBook.pack(x,z);}
    private static RoofBook.Section part(int x,int z,int offset){
        return new RoofBook.Section(ExteriorStructure.Footprint.city("test:paired",x,z,offset,0,2,1),x,z,71,8,-1);
    }
    private static ExpeditionSavedData world(int d) {
        var data=new ExpeditionSavedData();
        data.initializeNaturalPolicy(new NaturalEntryPlan.Policy(12,1,2,d,NaturalEntryPlan.Policy.defaults().weights()));
        return data;
    }
    private static void watch(ExpeditionSavedData d,long source) {
        d.naturalPending(source,true);d.roofCoverage().watch(source,d.naturalPolicy().minDistance());
    }
    private static ExpeditionSavedData reload(ExpeditionSavedData d){
        return ExpeditionSavedData.load(d.save(new CompoundTag()));
    }
    @Test void farSpacingSurvivesDisjointVisitsUnloadsAndMultipleRestarts(){
        int d=256;
        var data=world(d);long source=key(-1,0);
        var queue=new RoofPriority();
        for(int x=-17;x<=-1;x++)for(int z=-16;z<=16;z++)data.roofCoverage().observe(key(x,z));
        watch(data,source);watch(data,source);
        assertEquals(RoofPriority.Result.WAIT,queue.check(-8,8,d,data.roofs(),data.roofCoverage()::seen));
        data=reload(reload(data));
        assertEquals(1,data.roofCoverage().stats().watchingChunks());
        assertTrue(data.roofCoverage().seen(-16,-1));
        for(int x=0;x<=15;x++)for(int z=-16;z<=16;z++)data.roofCoverage().observe(key(x,z));
        data=reload(data);
        assertEquals(RoofPriority.Result.CLEAR,new RoofPriority().check(-8,8,d,data.roofs(),data.roofCoverage()::seen));
        var s=part(12,0,0);data.roofs().add(s);
        data=reload(data);
        assertEquals(RoofPriority.Result.RESERVED,new RoofPriority().check(-8,8,d,data.roofs(),data.roofCoverage()::seen));
        data.naturalPending(source,false);
        assertFalse(data.save(new CompoundTag()).contains(KEY));
        assertFalse(reload(data).roofCoverage().seen(-1,0));
    }
    @Test void missingObservationDefersAndOnlyTheCorrectChunkWakesSource(){
        var data=world(48);var seen=data.roofCoverage();
        long source=key(31,-32);watch(data,source);
        for(int x=28;x<=34;x++)for(int z=-35;z<=-29;z++)
            if(x!=32||z!=-33)seen.observe(key(x,z));
        var queue=new RoofPriority();var wake=new ArrayList<Long>();
        assertEquals(RoofPriority.Result.WAIT,queue.check(504,-504,48,data.roofs(),seen::seen));
        queue.loaded(key(32,-32),wake::add);assertTrue(wake.isEmpty());
        seen.observe(key(32,-33));queue.loaded(key(32,-33),wake::add);
        assertEquals(List.of(source),wake);
        assertEquals(RoofPriority.Result.CLEAR,queue.check(504,-504,48,data.roofs(),seen::seen));
    }
    @Test void sharedRegionsRetainEvidenceUntilLastOverworldOwnerFinishes(){
        var data=world(48);var seen=data.roofCoverage();
        watch(data,key(0,0));watch(data,key(-1,-1));
        data.initializeNaturalPolicy(SourceDimensions.NETHER,NaturalEntryPlan.Policy.defaults());
        data.naturalPending(SourceDimensions.NETHER,key(0,0),true);
        for(int x=-32;x<32;x++)for(int z=-32;z<32;z++)seen.observe(key(x,z));
        data.setDirty(false);seen.observe(key(-1,0));assertFalse(data.isDirty());
        for(int i=0;i<200;i++)seen.observe(key(32*(i+3),-32));
        assertEquals(new RoofCoverage.Stats(2,4,64),seen.stats());
        data.naturalPending(SourceDimensions.NETHER,key(0,0),false);
        assertEquals(2,seen.stats().watchingChunks());
        data.naturalPending(key(0,0),false);data=reload(data);
        assertEquals(new RoofCoverage.Stats(1,4,0),data.roofCoverage().stats());
        for(int x=-32;x<32;x++)for(int z=-32;z<32;z++)assertTrue(data.roofCoverage().seen(x,z));
        data.naturalPending(key(-1,-1),false);assertFalse(data.save(new CompoundTag()).contains(KEY));
    }
    @Test void orderedIncrementalLoadChecksEachNeighbourAtMostThreeTimes(){
        for(int distance:List.of(16,48,256)){
            var queue=new RoofPriority();var book=new RoofBook(()->{});
            int[] checks={0};int n=0;var verified=new HashSet<Long>();long source=key(-1,0);
            var wake=new ArrayList<Long>();
            for(int x=-17;x<=15;x++)for(int z=-16;z<=16;z++){
                if(!RoofSite.conflicts(-8,8,distance,x,z))continue;
                queue.detach(source);
                assertEquals(RoofPriority.Result.WAIT,queue.check(-8,8,distance,book,(a,b)->{
                    checks[0]++;return verified.contains(key(a,b));
                }));
                assertTrue(verified.add(key(x,z)));n++;
                queue.loaded(key(x,z),wake::add);
                assertEquals(n,wake.size());assertEquals(source,wake.get(n-1));
                assertEquals(1,queue.cursors());
            }
            assertEquals(RoofPriority.Result.CLEAR,queue.check(-8,8,distance,book,(a,b)->{
                checks[0]++;return verified.contains(key(a,b));
            }));
            assertEquals(Map.of(16,9,48,37,256,853).get(distance).intValue(),n);
            assertEquals(3*n-1,checks[0]);
            assertEquals(0,queue.cursors());
        }
    }
    @Test void shuffledVisitsAndLostCursorsAgreeWithFullScanIncludingNewPriorityRoofs(){
        var rng=new Random(1222);
        for(int trial=0;trial<120;trial++){
            int x=rng.nextInt(128)-64,z=rng.nextInt(128)-64,distance=rng.nextInt(113)+16;
            int reach=(distance+15)/16;
            var neighbors=new ArrayList<Long>();
            for(int i=(x>>4)-reach;i<=(x>>4)+reach;i++)for(int k=(z>>4)-reach;k<=(z>>4)+reach;k++)
                if(RoofSite.conflicts(x,z,distance,i,k))neighbors.add(key(i,k));
            var order=new ArrayList<>(neighbors);
            Collections.shuffle(order,rng);
            var observed=new HashSet<Long>();var book=new RoofBook(()->{});
            var queue=new RoofPriority();
            long source=key(x>>4,z>>4);
            for(int step=0;step<=order.size();step++){
                if(step>0)observed.add(order.get(step-1));
                if(step==order.size()/2&&trial%2==0){
                    long k=order.get(0);
                    book.add(part((int)k,(int)(k>>32),0));
                }
                if(rng.nextInt(7)==0)queue.forget(source);
                else queue.detach(source);
                var expected=RoofPriority.Result.CLEAR;
                for(long k:neighbors){
                    if(book.get(k)!=null){expected=RoofPriority.Result.RESERVED;break;}
                    if(!observed.contains(k)){expected=RoofPriority.Result.WAIT;break;}
                }
                assertEquals(expected,queue.check(x,z,distance,book,(a,b)->observed.contains(key(a,b))));
            }
        }
    }
    @Test void newReservationOrMissingEarlyEvidenceCannotBeHiddenByProgress(){
        var queue=new RoofPriority();var book=new RoofBook(()->{});
        var source=key(0,0);
        assertEquals(RoofPriority.Result.WAIT,queue.check(8,8,48,book,(x,z)->x!=1||z!=0));
        queue.detach(source);
        assertEquals(RoofPriority.Result.WAIT,queue.check(8,8,48,book,(x,z)->x!=-1||z!=0));
        queue.detach(source);
        assertEquals(RoofPriority.Result.WAIT,queue.check(8,8,48,book,(x,z)->x!=1));
        book.add(part(-2,0,0));queue.detach(source);
        assertEquals(RoofPriority.Result.RESERVED,queue.check(8,8,48,book,(x,z)->x!=1));
        assertEquals(0,queue.cursors());
    }
    @Test void cursorsAreBoundedDisposableAndNeverReusedForAnotherDoor(){
        var queue=new RoofPriority();var book=new RoofBook(()->{});
        for(int i=0;i<1100;i++)queue.check(i*16,8,48,book,(x,z)->false);
        assertEquals(1024,queue.cursors());
        queue.forget(key(1099,0));assertEquals(1023,queue.cursors());
        var order=new ArrayList<Long>();
        queue.check(-8,8,48,book,(x,z)->x!=1);
        queue.detach(key(-1,0));
        queue.check(-7,8,48,book,(x,z)->{order.add(key(x,z));return false;});
        assertEquals(1,order.size());assertTrue((int)(long)order.get(0)<-1);
    }
    @Test void noHistoryForIdleWorldOrUnrelatedRegions(){
        var data=world(48);data.setDirty(false);
        for(int i=0;i<1500;i++)data.roofCoverage().observe(key(i*32,0));
        assertFalse(data.isDirty());assertFalse(data.save(new CompoundTag()).contains(KEY));
        assertFalse(data.roofCoverage().seen(0,0));
        watch(data,key(-1,-1));data.roofCoverage().observe(key(-1,-1));
        assertEquals(1,data.save(new CompoundTag()).getList(KEY,Tag.TAG_LONG_ARRAY).size());
        assertFalse(reload(data).roofCoverage().seen(1499*32,0));
    }
    @Test void invalidOrOrphanedMasksNeverBecomeClearance(){
        var d=world(48);watch(d,key(0,0));d.roofCoverage().observe(key(0,0));
        var tag=d.save(new CompoundTag());var rows=tag.getList(KEY,Tag.TAG_LONG_ARRAY);
        assertEquals(1,rows.size());
        rows.add(rows.get(0).copy());assertThrows(IllegalArgumentException.class,()->ExpeditionSavedData.load(tag));
        rows.remove(1);rows.set(0,new LongArrayTag(new long[17]));
        assertThrows(IllegalArgumentException.class,()->ExpeditionSavedData.load(tag));
        rows.set(0,new LongArrayTag(new long[]{1,2,3}));
        assertThrows(IllegalArgumentException.class,()->ExpeditionSavedData.load(tag));
        var other=d.save(new CompoundTag());other.remove("PendingChunks");
        assertThrows(IllegalArgumentException.class,()->ExpeditionSavedData.load(other));
        tag.putString(KEY,"bad");assertThrows(IllegalArgumentException.class,()->ExpeditionSavedData.load(tag));
    }
    @Test void generationHandsOffBeforeEitherServerCallbackAndRetainsAllBuildingSegments() throws Exception {
        var queue=new CityRoofs.Inbox();var recent=new CityRoofs.Recent();
        var left=part(-1,-1,0);var right=part(0,-1,1);
        for(var s:List.of(right,left)){
            assertTrue(CompletableFuture.supplyAsync(()->queue.offer(s)).get(5,TimeUnit.SECONDS));
            assertFalse(queue.offer(s));assertEquals(s,queue.take(s.chunk()));assertNull(queue.take(s.chunk()));
            recent.add(33,s);
        }
        assertEquals(List.of(right),recent.representatives());
        assertEquals(left,recent.at(left.chunk()));assertEquals(right,recent.at(right.chunk()));
        for(int i=0;i<32;i++)recent.add(33,part(4+i*4,-1,0));
        assertEquals(32,recent.representatives().size());assertNull(recent.at(left.chunk()));assertNull(recent.at(right.chunk()));
    }
}
