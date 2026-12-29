package dev.expedition.exchange;

import java.util.ArrayList;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.LimboEffect.*;
import static dev.expedition.exchange.LimboHorizon.*;
import static dev.expedition.exchange.LimboLights.Slot.*;
import static dev.expedition.exchange.LimboTide.*;

class LimboHorizonTest {
    private static final long SEED=-6132799L;
    private static Region centre(){return zone(SEED,-200,-300,0).region();}
    @Test void everyCellUsesTheLiveDangerAndDiscoveryClocks(){
        for(long seed:new long[]{0,-1,SEED,24569}){
            for(int i=-1;i<=1;i++)for(int j=-1;j<=1;j++){
                var r=zone(seed,160*i,160*j,0).region();
                var air=r.kind()==Kind.KNOCK?HUSH:CINDER;
                for(int dx=-2;dx<=2;dx++)for(int dz=-2;dz<=2;dz++){
                    int x=r.x()+32*dx,z=r.z()+32*dz;
                    for(int now=0;now<PERIOD*9;now+=100){
                        var v=readAt(seed,x,z,now);
                        var zone=LimboDrift.at(seed,x,z,now);
                        var stop=LimboArchive.here(seed,x,z,now);
                        var pair=LimboShore.available(zone,x,z);
                        assertNull(v.edge());
                        assertEquals(water(LimboDrift.eye(seed,r,now),x,z),v.water());
                        if(stop!=null){
                            assertEquals(stop.site().rare()?PORTENT:LANDMARK,v.air());
                            if(stop.site().rare()){
                                assertEquals(stop.site()==LimboArchive.Site.TRAIN?0:1,v.cue()%2);
                                assertEquals(stop.remaining()<=200,v.cue()>=2);
                            }else assertEquals(stop.site().ordinal(),v.cue());
                        }else if(pair!=null){
                            assertSame(SHORE,v.air());assertEquals(pair.ordinal(),v.cue());
                        }else{
                            assertEquals(air,v.air());
                            assertEquals(zone.dangerous(),v.cue()==1 || v.cue()==2);
                            assertEquals(zone.distance()==0,v.cue()==1);
                            assertEquals(LimboShore.warning(zone)||v.water()==1,v.cue()==3);
                        }
                    }
                }
            }
        }
    }
    private static View readAt(long seed,double x,double z,long now){
        return LimboHorizon.read(seed,x,z,now);
    }
    @Test void crossingAnEdgeNeverFlipsTheMarkedSide(){
        int count=0;
        for(long seed:new long[]{0,SEED})for(int x=-240;x<=240;x+=32)for(int z=-240;z<=240;z+=32)
            for(int now:new int[]{0,399,400,599,600,1199,1200,1799,1800,2199,2200,2399,2400,3000})
                for(int axis=0;axis<2;axis++){
                    int dx=axis==0?1:0,dz=1-dx;
                    double fx=x+16*dx,fz=z+16*dz;
                    var left=readAt(seed,fx-.01*dx,fz-.01*dz,now);
                    var right=readAt(seed,fx+.01*dx,fz+.01*dz,now);
                    boolean a=LimboDrift.at(seed,x,z,now).dangerous();
                    boolean b=LimboDrift.at(seed,x+32*dx,z+32*dz,now).dangerous();
                    boolean warnLeft=left.cue()==3 && left.air()!=PORTENT;
                    boolean warnRight=right.cue()==3 && right.air()!=PORTENT;
                    assertEquals(a!=b || (!a && warnLeft!=warnRight),left.edge()!=null);
                    if(left.edge()==null){assertNull(right.edge());continue;}
                    var e=left.edge();
                    assertEquals(e.x(),right.edge().x());assertEquals(e.z(),right.edge().z());
                    assertEquals(fx,e.x());assertEquals(fz,e.z());
                    assertEquals(e.yaw(),right.edge().yaw());assertEquals(e.cue(),right.edge().cue());
                    assertEquals(a==b,e.cue()>=2);
                    assertEquals(e.dx(),-Math.sin(Math.toRadians(e.yaw())),1e-6);
                    assertEquals(e.dz(),Math.cos(Math.toRadians(e.yaw())),1e-6);
                    var hot=LimboDrift.at(seed,(int)fx+e.dx(),(int)fz+e.dz(),now);
                    if(a!=b)assertTrue(hot.dangerous());
                    assertEquals(hot.region().kind()==Kind.KNOCK?0:1,e.cue()%2);
                    count++;
                }
        assertTrue(count>100);
    }
    @Test void atCornerRealDangerBeatsWarningAndStaysInItsCell(){
        var r=centre();
        // On the north arm during the final forming ticks, stand beside the forming diagonal.
        for(int now=400;now<PERIOD*4;now+=PERIOD){
            var eye=LimboDrift.eye(SEED,r,now);
            int dx=Integer.signum(eye.x()-r.x()),dz=Integer.signum(eye.z()-r.z());
            double x=r.x()+dx*15.8,z=r.z()+dz*19;
            var edge=readAt(SEED,x,z,now).edge();
            // This is a flooded arm beside a warning. Its normal points at the flooded arm.
            assertNotNull(edge);assertTrue(edge.cue()<2);
            assertEquals(-dx,edge.dx());assertEquals(0,edge.dz());
            assertTrue(Math.abs(z-edge.z())<=3);
            assertNull(readAt(SEED,r.x()+dx*7,r.z()+dz*32,now).edge());
        }
    }
    @Test void aWeatherReportNamesOnlyTheCurrentPublicSign(){
        var r=centre();
        for(int i=0;i<9;i++)for(int x=-2;x<=2;x++)for(int z=-2;z<=2;z++){
            int bx=r.x()+x*32,bz=r.z()+z*32;
            for(int t:new int[]{100,599,600,1200,2050,2300}){
                long now=(long)i*PERIOD+t;
                var v=readAt(SEED,bx,bz,now);
                String text=legend(v);
                assertFalse(text.isBlank());
                var stop=LimboArchive.here(SEED,bx,bz,now);
                var pair=LimboShore.available(zone(SEED,bx,bz,now),bx,bz);
                if(stop!=null)assertTrue(text.contains(stop.site().title));
                else if(pair!=null)assertTrue(text.contains(pair.title));
                else assertTrue(text.contains(r.kind().weather));
                for(var s:LimboArchive.Site.values())
                    if(stop==null || s!=stop.site())assertFalse(text.contains(s.title));
            }
        }
    }
    @Test void soundCannotBeFarmedByStrafing(){
        var a=new Accent();var b=new Accent();
        var quiet=new View(HUSH,0,-1,null);var ash=new View(CINDER,2,-1,null);
        assertFalse(a.changed(quiet,10));assertTrue(a.changed(ash,15));
        for(int i=20;i<130;i+=10){
            assertFalse(a.changed(quiet,i));assertFalse(a.changed(ash,i+5));
        }
        assertTrue(b.changed(ash,100));
        assertFalse(a.changed(ash,140));assertFalse(a.changed(quiet,145));assertTrue(a.changed(ash,150));
    }
    @Test void areaWeatherBoundariesAndWaterExpireIndependently(){
        var gone=new ArrayList<String>();
        var l=new LimboLights<String>(gone::add);
        var id=new UUID(1,3);var other=new UUID(2,4);
        l.light(id,AIR,"air",HUSH,1);l.light(id,EDGE,"edge",RIM,0);
        l.light(id,WATER,"water",TIDE,3);l.light(id,REPLY,"page",FOLIO,1);
        l.light(other,AIR,"other",CINDER,0);
        assertNull(l.renew(id,AIR,CINDER,1));
        assertNull(l.renew(id,EDGE,RIM,1));
        assertNull(l.renew(id,REPLY,FOLIO,1));
        for(int i=0;i<3;i++){
            l.sample();
            assertEquals("air",l.renew(id,AIR,HUSH,1));
            assertEquals("other",l.renew(other,AIR,CINDER,0));
        }
        assertEquals(2,gone.size());assertTrue(gone.containsAll(java.util.List.of("water","edge")));
        l.light(id,AIR,"ruin",CANOPY,0);assertTrue(gone.contains("air"));
        l.hide(id);assertEquals(5,gone.size());assertFalse(gone.contains("other"));
        l.clear();assertEquals(6,gone.size());
    }
    @Test void onlyNewEntriesMarkTheArchiveAndMilestonesDoNotRepeat(){
        for(int before=0;before<=31;before++){
            assertEquals(-1,receipt(before,before));
            for(var site:LimboArchive.Site.values()){
                int after=before|site.bit;
                int expected=after==before?-1:site.rare()?(after&24)==24?2:0:(after&7)==7?1:0;
                assertEquals(expected,receipt(before,after));
                assertTrue(arch(site).looping);
            }
        }
        assertEquals(-1,receipt(7,3));assertEquals(-1,receipt(0,7));
        assertEquals(-1,receipt(-1,2));assertEquals(-1,receipt(3,32));
    }
}
