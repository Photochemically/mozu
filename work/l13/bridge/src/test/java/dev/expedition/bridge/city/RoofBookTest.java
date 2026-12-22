package dev.expedition.bridge.city;

import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.ExteriorStructure.Footprint;
import dev.expedition.bridge.storage.ExpeditionSavedData;
import net.minecraft.nbt.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RoofBookTest {
    private static RoofBook.Section part(int x,int z) {
        return new RoofBook.Section(Footprint.city("test:tower",x,z,x+1,z+2,2,2),x,z,71,8,-1);
    }
    private static ExpeditionSavedData reload(ExpeditionSavedData data) {
        return ExpeditionSavedData.load(data.save(new CompoundTag()));
    }
    @Test void duplicateOrReorderedPartsSurviveUnloadAndClearTogether() {
        var d=new ExpeditionSavedData();
        var a=part(-1,-2);var b=part(0,-1);var r=d.roofs();
        r.add(b);r.add(a);r.add(b);
        assertEquals(2,r.size());assertEquals(2,r.ready());assertEquals(a.id(7),b.id(7));
        assertEquals(b,r.poll());assertTrue(r.blocked(b,RoofBook.State.NO_SITE));
        assertFalse(r.blocked(b,RoofBook.State.NO_SITE));
        var saved=reload(reload(d)).roofs();
        assertEquals(2,saved.size());assertEquals(0,saved.ready());
        assertEquals(RoofBook.State.NO_SITE,saved.get(b.chunk()).state());
        saved.wake(a.chunk());saved.wake(b.chunk());assertEquals(a,saved.poll());
        saved.finish(a);assertEquals(0,saved.size());assertNull(saved.poll());
    }
    @Test void placementCheckpointRetainsIdentityAndSpacingEvenBeforeRoofCleanup() {
        var data=new ExpeditionSavedData();
        var s=part(0,-1);data.roofs().add(s);
        data.initializeNaturalPolicy(NaturalEntryPlan.Policy.defaults());
        var p=Skyline.candidate(7,-1,-2,6,-9);
        data.recordNaturalAttempt(p.id());
        data.add(new PortalRecord(p.id(),p.type(),p.type().naturalTier(p.contentSeed()),
                new PortalRecord.Site(p.dimension(),p.x(),119,p.z()),p.contentSeed()));
        var saved=reload(data);
        assertTrue(saved.naturalAttempted(s.id(7)));
        assertEquals(p.type(),saved.get(s.id(7)).door());
        assertTrue(saved.nearby(p.dimension(),53,-9,48));
        assertFalse(saved.nearby(p.dimension(),54,-9,48));
        assertFalse(saved.nearby(SourceDimensions.END,6,-9,48));
        saved.roofs().finish(s);
        assertTrue(reload(saved).naturalAttempted(s.id(7)));
    }
    @Test void malformedAndConflictingGeometryFailClosedButOldWorldsWork() {
        var data=new ExpeditionSavedData();
        var legacy=data.save(new CompoundTag());
        assertFalse(legacy.contains("CityRoofs"));assertEquals(0,ExpeditionSavedData.load(legacy).roofs().size());
        legacy.putInt("CityRoofs",1);
        assertThrows(IllegalArgumentException.class,()->ExpeditionSavedData.load(legacy));
        var a=part(-1,-2);data.roofs().add(a);
        assertThrows(IllegalStateException.class,()->data.roofs().add(new RoofBook.Section(a.root(),a.x(),a.z(),72,8,-1)));
        assertThrows(IllegalArgumentException.class,()->new RoofBook.Section(a.root(),1,-2,71,8,-1));
        assertThrows(IllegalArgumentException.class,()->new RoofBook.Section(a.root(),-1,-2,71,5,-1));
        var tag=data.save(new CompoundTag());var list=tag.getList("CityRoofs",Tag.TAG_COMPOUND);
        list.add(list.getCompound(0).copy());assertThrows(IllegalArgumentException.class,()->ExpeditionSavedData.load(tag));
        list.remove(1);list.getCompound(0).putIntArray("V1",new int[2]);
        assertThrows(IllegalArgumentException.class,()->ExpeditionSavedData.load(tag));
    }
    @Test void ordinarySlotWaitsForGenerationAndCannotPreemptReservedSegment() {
        var r=new RoofPriority();var book=new RoofBook(()->{});
        var part=part(-1,-2);var revisit=new ArrayList<Long>();
        assertEquals(RoofPriority.Result.WAIT,r.check(7,-20,48,book,(x,z)->x!=-1||z!=-2));
        r.loaded(part.chunk(),revisit::add);
        assertEquals(List.of(RoofBook.pack(0,-2)),revisit);
        assertEquals(RoofPriority.Result.CLEAR,r.check(7,-20,48,book,(x,z)->true));
        book.add(part);
        assertEquals(RoofPriority.Result.RESERVED,r.check(7,-20,48,book,(x,z)->true));
        assertEquals(RoofPriority.Result.CLEAR,r.check(45,-20,48,book,(x,z)->true));
        assertEquals(RoofPriority.Result.RESERVED,r.check(44,-20,48,book,(x,z)->true));
        r.check(7,-20,48,new RoofBook(()->{}),(x,z)->x!=-1||z!=-2);
        r.forget(RoofBook.pack(0,-2));r.loaded(part.chunk(),revisit::add);
        assertEquals(1,revisit.size());
    }
    @Test void onlyExactlyEightAboveGroundFloorsAndNoRuinQualify() {
        var section=part(-1,-2);
        assertFalse(section.atRoof(section.roof()-1));
        assertTrue(section.atRoof(section.roof()));
        assertTrue(section.atRoof(section.roof()+6));
        assertFalse(section.atRoof(section.roof()+7));
        for(int f=0;f<=256;f++){
            int floors=f;
            assertEquals(f==8,Skyline.rooftop(f,-1));
            if(f!=8)assertThrows(IllegalArgumentException.class,()->new RoofBook.Section(section.root(),-1,-2,71,floors,-1));
        }
        assertThrows(IllegalArgumentException.class,()->new RoofBook.Section(section.root(),-1,-2,71,8,118));
        var book=new RoofBook(()->{});book.add(section);var nbt=new CompoundTag();book.write(nbt);
        var t=nbt.getList("CityRoofs",Tag.TAG_COMPOUND).getCompound(0);
        var v=t.getIntArray("V1");v[7]=7;t.putIntArray("V1",v);
        assertThrows(IllegalArgumentException.class,()->new RoofBook(()->{}).read(nbt));
    }
    @Test void ordinarySurfaceRollsNeverCreateRooftopRewards() {
        for(int f:List.of(1,5,6,7,8)){
            var root=part(-1,-2).root();
            var column=new CityPlan.Column(-1,-2,true,71,f,5,root.id(),root,CityPlan.Ground.UNKNOWN,null,null,null,null,null);
            assertFalse(Skyline.ordinarySite(new CityPlan.Sample(CityPlan.Status.OK,column)));
        }
        assertFalse(Skyline.ordinarySite(CityPlan.Sample.miss(CityPlan.Status.NO_API)));
        for(boolean city:List.of(true,false)) {
            var street=new CityPlan.Column(-1,-2,city,71,0,0,null,null,CityPlan.Ground.STREET,null,null,null,null,null);
            assertTrue(Skyline.ordinarySite(new CityPlan.Sample(CityPlan.Status.OK,street)));
        }
    }
    @Test void highestSafeWalkableLaneWinsAndOneBlockBelowTheRoofNeverQualifies() {
        var part=part(-1,-2);
        assertEquals(119,part.roof());
        var high=RoofSite.find(part,0,(x,z)->x<-10?121:119,p->true).orElseThrow();
        assertEquals(121,high.y());assertTrue(high.x()<-10);
        assertEquals(119,RoofSite.find(part,0,(x,z)->x<-10?121:119,p->p.y()!=121).orElseThrow().y());
        assertTrue(RoofSite.find(part,0,(x,z)->119,p->false).isEmpty());
        assertTrue(RoofSite.find(part,0,(x,z)->x>=-8&&x<=-6&&z>=-24&&z<=-22?119:70,p->true).isEmpty());
        for(int y:List.of(72,113,118,126))assertTrue(RoofSite.find(part,2,(x,z)->y,p->true).isEmpty());
        assertTrue(RoofSite.find(part,0,(x,z)->x<-10?119:118,p->p.y()<119).isEmpty());
    }
    @Test void indexMatchesExhaustiveDuplicateCheck() {
        var rng=new Random(720);var index=new EntranceIndex();var sites=new ArrayList<PortalRecord.Site>();
        for(int i=0;i<1000;i++) {
            var site=new PortalRecord.Site(i%3==0?"a":"b",rng.nextInt(4000)-2000,115,rng.nextInt(4000)-2000);
            sites.add(site);index.add(site);
        }
        for(int i=0;i<2000;i++){
            int x=rng.nextInt(4200)-2100,z=rng.nextInt(4200)-2100,d=16+rng.nextInt(241);
            assertEquals(sites.stream().anyMatch(p->p.dimension().equals("a")&&NaturalEntryPlan.tooClose(x,z,p.x(),p.z(),d)),
                    index.nearby("a",x,z,d));
        }
    }
    @Test void cachedRegionsEvictWithoutChangingLayout() {
        var plan=new NaturalEntryPlan(-777,NaturalEntryPlan.Policy.defaults());
        var first=plan.region(-2,4);assertSame(first,plan.region(-2,4));
        for(int i=0;i<64;i++)plan.region(i,0);
        assertNotSame(first,plan.region(-2,4));assertEquals(first,plan.region(-2,4));
    }
}
