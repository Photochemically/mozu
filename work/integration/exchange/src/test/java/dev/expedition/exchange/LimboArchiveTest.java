package dev.expedition.exchange;

import com.mojang.math.Transformation;
import java.util.HashSet;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.LimboArchive.*;
import static dev.expedition.exchange.LimboTide.*;

class LimboArchiveTest {
    @Test void exactlyThreePermanentCornersNoDangerousOverlapAtAnyBoundary(){
        for(long seed:new long[]{Long.MIN_VALUE,-313,0,1,79,Long.MAX_VALUE}){
            for(int x:new int[]{-10001,-161,-1,0,321,4386}){
                var r=zone(seed,x,-x,0).region();
                var points=new HashSet<SitePoint>();
                for(int i=0;i<4;i++){
                    var pt=point(seed,r,i);
                    assertTrue(points.add(pt));
                    for(int a:new int[]{-16,0,15})for(int b:new int[]{-16,0,15}){
                        int bx=pt.x()+a,bz=pt.z()+b;
                        var area=zone(seed,bx,bz,0);
                        assertEquals(r,area.region());assertEquals(4,area.distance());assertFalse(area.dangerous());
                        assertTrue(pt.contains(bx,bz));
                        var s=here(seed,bx,bz,0);
                        if(i==3)assertNull(s);
                        else{
                            assertEquals(1<<i,s.site().bit);
                            assertEquals(s,here(seed,bx,bz,Long.MAX_VALUE));
                        }
                    }
                    assertFalse(pt.contains(pt.x()-17,pt.z()));assertFalse(pt.contains(pt.x(),pt.z()+16));
                }
                for(int a=-2;a<=2;a++)for(int b=-2;b<=2;b++)if(Math.abs(a)+Math.abs(b)<4)
                    assertNull(here(seed,r.x()+a*32,r.z()+b*32,HIGH));
            }
        }
    }
    @Test void oneOfEachRareShowEveryNineTidesAndNoTimeReroll(){
        for(int i=-3;i<3;i++){
            long seed=1234567L*i;
            var r=zone(seed,i*160,37,0).region();
            var pt=point(seed,r,3);
            var seen=new HashSet<Site>();
            for(int tide=-4;tide<=4;tide++){
                long base=tide*PERIOD;
                assertNull(here(seed,pt.x(),pt.z(),base+HIGH-1));
                assertNull(here(seed,pt.x(),pt.z(),base+CLOSE));
                var s=here(seed,pt.x(),pt.z(),base+HIGH);
                if(s==null)continue;
                assertTrue(seen.add(s.site()));
                assertEquals(CLOSE-HIGH,s.remaining());
                assertEquals(s,here(seed,pt.x(),pt.z(),base+HIGH));
                var last=here(seed,pt.x(),pt.z(),base+CLOSE-1);
                assertEquals(s.site(),last.site());assertEquals(1,last.remaining());
                assertEquals(9*PERIOD-CLOSE+HIGH,schedule(seed,r,s.site(),base+CLOSE).waitTicks());
            }
            assertEquals(java.util.Set.of(Site.TRAIN,Site.BORROWER),seen);
        }
    }
    @Test void bothForecastsLeadToLiveEventsEvenAcrossZeroAndAtWorldTimeWrap(){
        for(long seed:new long[]{-2,178,4001,Long.MAX_VALUE})
            for(int x=-512;x<512;x+=61)for(long now:new long[]{-1,0,HIGH-1,HIGH,CLOSE-1,CLOSE,2399,123456789123L}){
                var forecast=guide(seed,x,x-67,now);
                assertEquals(5,forecast.size());
                for(var s:forecast){
                    assertTrue(s.waitTicks()>=0 && s.waitTicks()<=PERIOD-CLOSE+HIGH);
                    var pt=s.point();
                    var at=here(seed,pt.x(),pt.z(),now+s.waitTicks());
                    assertNotNull(at);assertEquals(s.site(),at.site());
                    assertTrue(at.here(pt.x(),pt.z()));
                    assertFalse(at.here(pt.x()+16,pt.z()));
                    if(!s.open())assertNull(here(seed,pt.x(),pt.z(),now+s.waitTicks()-1));
                    var again=guide(seed,pt.x(),pt.z(),now+s.waitTicks());
                    assertEquals(at,again.get(s.site().ordinal()));
                }
            }
    }
    @Test void whispersAreBoundedAndSilentDuringHuntsLateArrivalsAndRepeatVisits(){
        for(int tide=0;tide<9;tide++){
            long t=tide*PERIOD+HIGH;
            for(var event:guide(0,0,0,t))if(event.site().rare()){
                var pt=event.point();
                var r=zone(0,pt.x(),pt.z(),t).region();
                int dx=Integer.signum(pt.x()-r.x()),dz=Integer.signum(pt.z()-r.z());
                int x=pt.x()-dx*32,z=pt.z();
                var s=nearby(0,x,z,t,0);
                assertEquals(event,s);
                assertNull(nearby(0,x,z,t,event.site().bit));
                assertNull(nearby(0,x,z,t,-1));
                assertNull(nearby(0,x,z,t-1,0));
                assertNull(nearby(0,x,z,t+CLOSE-HIGH-200,0));
                assertNull(nearby(0,pt.x(),pt.z(),t,0));
                assertNull(nearby(0,r.x(),r.z()+dz*32,t,0));
                assertNull(nearby(0,r.x(),r.z(),t,0));
            }
        }
    }
    @Test void lastTwentySecondsPreviewAlwaysPointsToTheNextOpening(){
        for(int n=0;n<9;n++){
            long now=n*PERIOD+CLOSE-50;
            for(var r:guide(-19,121,-320,now))if(r.site().rare()){
                assertEquals(50,r.remaining());
                var after=guide(-19,121,-320,now+r.remaining()).get(r.site().ordinal());
                assertEquals(PERIOD-CLOSE+HIGH,after.waitTicks());assertNotEquals(after.point(),r.point());
                assertEquals(r.site(),here(-19,after.point().x(),after.point().z(),now+50+after.waitTicks()).site());
            }
        }
    }
    @Test void journalRejectsCorruptionNeverTouchesPrizeOrSharesProgress(){
        var tag=new CompoundTag();
        assertFalse(record(null,Site.PLATFORM));
        tag.putString(LimboArchive.KEY,"7");
        assertFalse(record(tag,Site.BELFRY));assertEquals("7",tag.getString(LimboArchive.KEY));
        for(int bad:new int[]{-1,32,63,Integer.MAX_VALUE}){
            tag.putInt(LimboArchive.KEY,bad);assertFalse(record(tag,Site.TRAIN));assertFalse(bound(bad));
        }
        tag.remove(LimboArchive.KEY);tag.putLong(LimboRecord.KEY,-1);
        var peer=tag.copy();
        for(var site:Site.values()){
            assertTrue(record(tag,site));assertFalse(record(tag,site));
            tag=tag.copy();
            assertEquals(site.ordinal()>=2,bound(LimboArchive.read(tag)));
            assertEquals(0,LimboArchive.read(peer));assertEquals(-1,tag.getLong(LimboRecord.KEY));
        }
        assertEquals(ALL,LimboArchive.read(tag));assertEquals(0,LimboSurvey.read(tag));
    }
    @Test void fiveBoundedDioramasHaveCorrectVanillaMatrixRotationAndNoFloor(){
        var unique=new HashSet<java.util.List<LimboBackdrop.Piece>>();
        for(var s:Site.values()){
            var pieces=LimboBackdrop.build(s);
            assertTrue(pieces.size()<=18 && pieces.size()>=10);
            assertTrue(unique.add(pieces));
            for(var part:pieces)for(float yaw:new float[]{0,45,-90,181,287.5f}){
                var tag=part.metadata(yaw);
                assertTrue(tag.getCompound("block_state").getString("Name").startsWith("minecraft:"));
                assertTrue(part.z()-part.d()/2>=5);
                var matrix=Transformation.EXTENDED_CODEC.parse(NbtOps.INSTANCE,tag.get("transformation")).result().orElseThrow().getMatrix();
                var bottom=matrix.transformPosition(new Vector3f(0.5f,0,0.5f));
                assertEquals(0,bottom.length(),0.001);
                var right=matrix.transformDirection(new Vector3f(1,0,0));
                assertEquals(Math.cos(Math.toRadians(yaw))*part.w(),right.x(),0.001);
                assertEquals(Math.sin(Math.toRadians(yaw))*part.w(),right.z(),0.001);
                assertEquals(Math.hypot(part.x(),part.z()),Math.hypot(part.worldX(yaw),part.worldZ(yaw)),0.001);
            }
        }
    }
}
