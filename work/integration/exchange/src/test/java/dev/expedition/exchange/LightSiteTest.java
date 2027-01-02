package dev.expedition.exchange;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.LightSite.*;
import static dev.expedition.exchange.LightScene.*;

class LightSiteTest {
    private static class Field implements View {
        int blocked=8,wall=8,guard=8;
        public boolean clear(int x,int z){return !(x==blocked && z==0 || x==0 && z==wall);}
        public boolean protectedAt(int x,int z){return x==guard && z==-6;}
    }
    @Test void onlySelectedSurfaceRuinsAndNoActiveTransitLayer(){
        assertTrue(ruin("minecraft","trail_ruins"));
        assertTrue(ruin("minecraft","ruined_portal_jungle"));
        assertFalse(ruin("minecraft","ruined_portal_nether"));
        assertFalse(ruin("minecraft","village_desert"));
        assertFalse(ruin("other","desert_pyramid"));
        assertTrue(transit(71,1,1,75));
        assertFalse(transit(71,1,1,76));
        assertFalse(transit(71,1,-1,59));
        assertTrue(transit(71,1,2,77));
    }
    @Test void protectionIncludesTheOuterRingAndEveryFloorTile(){
        var f=new Field();assertTrue(space(f,true));
        f.guard=-6;assertFalse(space(f,true));assertTrue(space(f,false));
        f.guard=6;assertFalse(space(f,true));
        f.guard=7;assertTrue(space(f,true));
        for(int x=-3;x<=3;x++)for(int z=-3;z<=3;z++){
            int bx=x,bz=z;
            assertFalse(space(new Field(){public boolean clear(int a,int b){return a!=bx || b!=bz;}},false));
        }
    }
    @Test void losingOneOfEachOppositeExitCancelsTheArena(){
        var f=new Field();
        assertEquals(1,exit(f));
        for(int a:new int[]{-5,-4,4,5}){
            f.blocked=a;f.wall=8;assertEquals(2,exit(f));assertTrue(space(f,true));
            for(int b:new int[]{-5,-4,4,5}){
                f.wall=b;assertEquals(0,exit(f));assertFalse(space(f,false));
            }
        }
    }
    @Test void relightingReversesTheDarkeningAndShowsOnlyTraversableExit(){
        for(int t=0;t<320;t++)assertEquals(2,window(t,false)+window(t,true));
        assertEquals(0,window(0,false));assertEquals(1,window(20,false));assertEquals(2,window(40,false));
        assertEquals(1,panes(2,false).stream().filter(p->GLOW.equals(p.block())).count());
        assertEquals(15,panes(0,true).stream().filter(p->GLOW.equals(p.block())).count());
        assertEquals(24,street(0,0).size());
        for(int axis:new int[]{1,2}){
            var marks=street(0,axis);assertEquals(28,marks.size());
            var end=marks.get(27);
            assertEquals("pearlescent_froglight",end.block());
            assertEquals(step(axis,5).x(),end.x());assertEquals(step(axis,5).z(),end.z());
            assertEquals(25,step(axis,5).d2());
        }
    }
    private static class Path implements LightPath.Probe{
        public boolean open(int x,int y,int z){return x<8;}
        public boolean fits(int x,int y,int z){return y==(x<2?0:x<4?-1:-4);}
    }
    @Test void wickStopsAtFirstDropAndAdaptsToSingleSteps(){
        var path=LightPath.trace(new Path(),1,0,16);
        assertEquals(4,path.size());
        assertEquals(GLOW,path.get(0).block());assertEquals(.045,path.get(0).y(),.001);
        assertEquals(-.955,path.get(1).y(),.001);assertEquals(-.955,path.get(2).y(),.001);
        assertEquals(FIRE,path.get(3).block());assertEquals(-.945,path.get(3).y(),.001);
    }
    @Test void noXrayAtCornersWallsAndInvalidDirections(){
        var field=new Path(){public boolean fits(int x,int y,int z){return true;}};
        assertEquals(7,LightPath.trace(field,1,0,200).size());
        assertEquals(12,LightPath.trace(field,0,-1,200).size());
        assertTrue(LightPath.trace(field,0,0,10).isEmpty());
        assertTrue(LightPath.trace(field,Double.NaN,0,12).isEmpty());
        assertTrue(LightPath.trace(field,0,1,-1).isEmpty());
        for(int sign:new int[]{1,-1}){
            var wall=new Path(){public boolean open(int x,int y,int z){return x!=0 || z!=sign;}};
            assertTrue(LightPath.trace(wall,1,sign,8).isEmpty());
        }
    }
}
