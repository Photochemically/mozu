package dev.expedition.bridge.portal;

import java.util.UUID;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;
import static dev.expedition.bridge.portal.PursuitSample.Decision.*;
import static org.junit.jupiter.api.Assertions.*;

class PursuitSampleTest {
    final PursuitSample sample=new PursuitSample();
    final UUID player=new UUID(1,2);
    final BlockPos feet=new BlockPos(193,63,229),goal=new BlockPos(214,72,229);
    final Object path=new Object();
    private PursuitSample.Decision step(int t,Object route,int node,double x){
        return sample.observe(t,player,goal,feet,x,63,229.5,route,node);
    }
    @Test void idleRequiresConsecutiveStableSamplesAndFreshTicket(){
        assertEquals(IDLE,step(0,null,-1,193.5));
        assertEquals(IDLE,step(20,null,-1,193.5));
        assertEquals(IDLE_REQUEST,step(30,null,-1,193.5));
        assertTrue(sample.current(player,goal,feet,193.5,63,229.5,null,-1));
        assertFalse(sample.current(player,goal,feet,193.5,63,229.5,path,0));
        assertFalse(sample.current(player,goal.above(2),feet,193.5,63,229.5,null,-1));
        assertFalse(sample.current(player,goal,feet,193.76,63,229.5,null,-1));
        sample.clear();
        assertEquals(IDLE,step(40,null,-1,193.5));
    }
    @Test void activeNavigationNeedsFourFullIntervalsEvenWhenReplanning(){
        for(int time=0;time<40;time+=10)assertEquals(VANILLA,step(time,new Object(),0,193.5));
        assertEquals(STUCK_REQUEST,step(40,path,0,193.5));
        assertTrue(sample.current(player,goal,feet,193.5,63,229.5,path,0));
        assertFalse(sample.current(player,goal,feet,193.5,63,229.5,path,1));
        assertFalse(sample.current(player,goal,feet,193.5,63,229.5,new Object(),0));
        assertFalse(sample.current(new UUID(1,3),goal,feet,193.5,63,229.5,path,0));
        assertEquals(VANILLA,step(50,path,1,193.5));
        assertEquals(IDLE,step(60,null,-1,193.5));
    }
    @Test void intermittentIdleAndReplanningAtTheSameObstructionEventuallyRequestHelp(){
        for(int t=0;t<=30;t+=10){
            boolean idle=t%20==0;
            assertEquals(idle?IDLE:VANILLA,step(t,idle?null:new Object(),idle?-1:0,193.5));
        }
        assertEquals(STUCK_REQUEST,step(40,null,-1,193.5));
        assertEquals(40,sample.stationaryTicks());
        assertFalse(sample.current(player,goal,feet,193.5,63,229.5,path,0));
        assertEquals(VANILLA,step(50,path,0,193.8));
        assertEquals(0,sample.stationaryTicks());
        assertEquals(IDLE,step(60,null,-1,193.8));
        assertEquals(IDLE_REQUEST,step(70,null,-1,193.8));
        sample.clear();
        assertEquals(0,sample.stationaryTicks());
    }
    @Test void alternatingPathsDoNotCarryEvidenceAcrossTargetChangesOrMissingSamples(){
        for(int i=0;i<4;i++)step(i*10,new Object(),0,193.5);
        assertEquals(IDLE,step(50,null,-1,193.5));
        assertEquals(VANILLA,step(60,path,0,193.5));
        assertEquals(IDLE,sample.observe(70,player,goal.above(2),feet,193.5,63,229.5,null,-1));
        assertEquals(0,sample.stationaryTicks());
    }
    @Test void advancingNodesSlowWalkingAndRetargetNeverCountAsStalls(){
        for(int j=0;j<8;j++)assertEquals(VANILLA,step(j*10,path,j,193.5));
        for(int j=0;j<7;j++)assertEquals(VANILLA,step(80+j*10,path,7,193.1+j*.1));
        assertEquals(VANILLA,sample.observe(150,new UUID(1,3),goal,feet,193.7,63,229.5,path,7));
        assertEquals(VANILLA,step(160,path,7,193.7));
    }
}
