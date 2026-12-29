package dev.expedition.exchange;

import java.io.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.Test;
import static dev.expedition.exchange.LimboTide.*;
import static dev.expedition.exchange.LimboTide.Result.*;
import static org.junit.jupiter.api.Assertions.*;

class LimboTideTest {
    static final Zone CORE=zone(0,80,80,700),RAIN=zone(0,-80,80,700);
    static final LimboSurvey.Input UP=sample(false,0,0,true),DOWN=sample(true,0,0,true);
    static LimboSurvey.Input sample(boolean crouch,float yaw,float pitch,boolean empty){
        return new LimboSurvey.Input(0,64,0,yaw,pitch,true,crouch,false,empty);
    }
    static Hunt warm(Zone area,int beats){
        var hunt=new Hunt(area.region(),359,beats);
        int heard=0;
        for(int i=0;i<Hunt.WARNING;i++){
            assertEquals(ACTIVE,hunt.step(area,DOWN));assertTrue(hunt.warning());
            if(hunt.beat())heard++;
        }
        assertEquals(beats,heard);assertEquals(0,hunt.answers());
        return hunt;
    }
    @Test void movementMatchesEveryKnockAndUnmaskingOnlyStartsAfterTheWarning(){
        for(int n=1;n<=3;n++){
            var door=new Hunt(CORE.region(),359,n);
            var face=new Hunt(RAIN.region(),359,n);
            for(int t=1;t<=Hunt.WARNING+4;t++){
                assertEquals(ACTIVE,door.step(CORE,UP));
                assertEquals(ACTIVE,face.step(RAIN,UP));
                assertEquals(t>=5 && t<=5+4*(n-1) && (t-5)%4==0?1:0,door.visualCue());
                assertEquals(Math.max(0,Math.min(3,t-Hunt.WARNING)),face.visualCue());
            }
        }
    }
    @Test void everyCompleteDistrictHasOneCoreAndFourTemporaryArms(){
        for(long seed:new long[]{Long.MIN_VALUE,0,-1,1,Long.MAX_VALUE}){
            for(int t:new int[]{0,HIGH-1,HIGH,PERIOD-1,PERIOD}){
                int dangerous=0;
                for(int x=-2;x<3;x++)for(int z=-4;z<1;z++){
                    var a=zone(seed,x*32,z*32,t);
                    assertEquals(a,zone(seed,x*32+31,z*32+31,t));
                    assertTrue(a.ticksToChange()>0);
                    if(a.dangerous())dangerous++;
                }
                assertEquals(t%PERIOD<HIGH?5:1,dangerous);
            }
        }
    }
    @Test void directionsFindBothCoresForNegativeAndPositiveCoordinates(){
        for(long seed:new long[]{-1,0,21,12345678901234L})
            for(int x=-550;x<550;x+=17)for(int z=-660;z<660;z+=29){
                var r=zone(seed,x,z,0).region();
                var other=other(r,x,z);
                assertEquals(r,zone(seed,r.x(),r.z(),999).region());
                assertEquals(other,zone(seed,other.x(),other.z(),999).region());
                assertNotEquals(r.kind(),other.kind());
                assertTrue(zone(seed,other.x(),other.z(),999).dangerous());
            }
    }
    @Test void knockingCountsEdgesNotSustainedCrouchOrEarlierInput(){
        assertEquals(Kind.KNOCK,CORE.region().kind());
        for(int n=1;n<=3;n++){
            var h=warm(CORE,n);
            for(int i=0;i<5;i++)assertEquals(ACTIVE,h.step(CORE,DOWN));
            assertEquals(0,h.answers());
            for(int i=0;i<n;i++){
                h.step(CORE,UP);h.step(CORE,DOWN);h.step(CORE,DOWN);
                assertEquals(i+1,h.answers());
            }
            for(int i=0;i<3;i++)assertEquals(ACTIVE,h.step(CORE,UP));
            assertEquals(CLEARED,h.step(CORE,UP));
            assertEquals(CLEARED,h.step(RAIN,DOWN));
        }
    }
    @Test void overAnswerAndTimeoutCannotYieldARelic(){
        var h=warm(CORE,1);
        for(int i=1;i<Hunt.REPLY;i++)assertEquals(ACTIVE,h.step(CORE,i%2==0?DOWN:UP));
        assertEquals(HIT,h.step(CORE,UP));
        assertEquals(HIT,h.step(CORE,DOWN));
        assertThrows(IllegalArgumentException.class,()->warm(CORE,0));
    }
    @Test void mirrorWantsContinuousCoverThenTheOriginalBearingAndAnEmptyHand(){
        assertEquals(Kind.MIRROR,RAIN.region().kind());
        var h=warm(RAIN,2);
        var lookDown=sample(false,20,68,false);
        for(int i=0;i<4;i++)h.step(RAIN,lookDown);
        for(int i=0;i<4;i++)assertEquals(ACTIVE,h.step(RAIN,UP));
        for(int i=0;i<5;i++)h.step(RAIN,lookDown);
        for(int i=0;i<5;i++)assertEquals(ACTIVE,h.step(RAIN,sample(false,1,0,false)));
        for(int i=0;i<5;i++)assertEquals(ACTIVE,h.step(RAIN,sample(false,180,0,true)));
        for(int i=0;i<4;i++)assertEquals(ACTIVE,h.step(RAIN,UP));
        assertEquals(CLEARED,h.step(RAIN,UP));
    }
    @Test void mirrorNeedsItsFifthFacingSampleNoLaterThanTheDeadline(){
        var h=warm(RAIN,1);
        var cover=sample(false,0,70,true);
        for(int i=0;i<Hunt.REPLY-4;i++)assertEquals(ACTIVE,h.step(RAIN,cover));
        for(int i=0;i<3;i++)assertEquals(ACTIVE,h.step(RAIN,UP));
        assertEquals(HIT,h.step(RAIN,UP));
        assertEquals(HIT,h.step(RAIN,UP));
    }
    @Test void retreatEvenOnTheFinalSampleCancelsHarmAndReward(){
        Zone flood=zone(0,112,80,599);
        assertTrue(flood.dangerous());
        var h=warm(flood,1);
        for(int i=0;i<Hunt.REPLY-1;i++)assertEquals(ACTIVE,h.step(flood,UP));
        assertEquals(ESCAPED,h.step(zone(0,112,80,600),UP));
        assertEquals(ESCAPED,h.step(flood,UP));
        assertEquals(ESCAPED,warm(CORE,2).step(RAIN,UP));
    }
    @Test void requestedDamageHasAFloorAndNoCompoundingBetweenEncounters(){
        for(float hp:new float[]{-1,0,1,5,6,6.5f,8,10,20,40,127}){
            float total=harm(hp,false)+harm(hp-harm(hp,false),true);
            assertTrue(total>=0 && total<=6 && hp-total>=Math.min(hp,6));
        }
        assertEquals(2f,harm(20,true));
        assertEquals(4f,harm(20,false));
        assertEquals(0f,harm(Float.NaN,false));
    }
    @Test void independentPlayerSaveRoundTripAndInvalidBits()throws Exception{
        var a=new CompoundTag();var b=new CompoundTag();
        a.putInt(LimboSurvey.KEY,15);a.putLong(LimboRecord.KEY,-1);
        assertTrue(collect(a,Kind.MIRROR));assertFalse(collect(a,Kind.MIRROR));
        var bytes=new ByteArrayOutputStream();
        NbtIo.writeCompressed(a,bytes);
        var loaded=NbtIo.readCompressed(new ByteArrayInputStream(bytes.toByteArray()));
        assertEquals(2,read(loaded));assertTrue(collect(loaded,Kind.KNOCK));
        assertEquals(3,read(loaded));assertEquals(0,read(b));
        assertEquals(15,LimboSurvey.read(loaded));assertEquals(-1,loaded.getLong(LimboRecord.KEY));
        b.putString(KEY,"3");assertEquals(-1,read(b));assertFalse(collect(b,Kind.MIRROR));
        b.putInt(KEY,7);assertEquals(-1,read(b));assertFalse(collect(b,Kind.KNOCK));
        assertEquals(-1,read(null));
    }
    @Test void repairCatalogAndGradeLimitsSurviveAttunement()throws Exception{
        var docs=ArmorWorkshopTest.files();
        docs.put("relics",CatalogTest.read("relic_workshop","relics"));
        docs.put("materials",CatalogTest.read("master_materials","materials"));
        var loaded=Catalog.load(docs::get,docs::containsKey,(name,e)->fail(name,e));
        int tech=0,mystic=0,other=0;
        for(var row:loaded.service().targets().entrySet()){
            var id=row.getKey();
            var r=row.getValue();
            for(int bad:new int[]{-1,0,4})assertSame(r,mend(bad,id,r));
            var bonus=mend(3,id,r);
            if(bonus==r){other++;continue;}
            if(affinity(id)==Kind.KNOCK)tech++;else mystic++;
            assertEquals(bonus,mend(affinity(id).bit,id,r));
            assertSame(r,mend(3-affinity(id).bit,id,r));
            assertEquals(r.material(),bonus.material());
            assertEquals(r.levels(),bonus.levels());
            assertEquals(r.limit(),bonus.limit());
            assertTrue(bonus.cap()>r.cap() && bonus.cap()*10<=11*r.cap());
            assertTrue(bonus.percent()>r.percent() && bonus.percent()*10<=11*r.percent());
            assertNull(bonus.quote(1000,900,2,39));
            for(int max:new int[]{64,256,1000,3000}){
                var a=r.quote(max,max-1,1,7);
                var b=bonus.quote(max,max-1,1,7);
                assertTrue(b.restored()>=a.restored());
                assertEquals(a.cost(),b.cost());
                assertEquals(b,Maintenance.plan(bonus,max,max-1,7,1,20,false).affordable());
            }
            if(affinity(id)==Kind.KNOCK){
                var high=GradedCare.match(loaded.catalog(),bonus,id,GradedCare.finish(id),Weaves.Quality.S);
                assertNotNull(high);assertTrue(high.percent()<=60);
                assertEquals(r.levels(),high.levels());assertEquals(r.limit(),high.limit());
            }
        }
        assertEquals(12,tech);assertEquals(12,mystic);assertEquals(2,other);
        assertNull(mend(3,"dimdoors:world_thread_helmet",null));
        assertNull(affinity("enigmaticlegacy:etherium_fake"));
    }
}
