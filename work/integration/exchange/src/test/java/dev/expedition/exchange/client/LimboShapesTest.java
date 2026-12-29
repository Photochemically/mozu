package dev.expedition.exchange.client;

import dev.expedition.exchange.LimboRole;
import org.junit.jupiter.api.Test;
import static dev.expedition.exchange.LimboRole.*;
import static dev.expedition.exchange.client.LimboShapes.*;
import static org.junit.jupiter.api.Assertions.*;

class LimboShapesTest {
    @Test void everyFrameUsesBoundedRightHandedVolumesWithOutwardNormals(){
        for(var role:LimboRole.values())for(int cue=0;cue<4;cue++)for(int step=0;step<STEPS;step++){
            var mesh=model(role,cue,step);
            assertFalse(mesh.isEmpty());
            assertTrue(mesh.size()<=128,role::name);
            double near=-100,far=100;
            for(var p:mesh){
                double x=p.ay()*p.bz()-p.az()*p.by(),y=p.az()*p.bx()-p.ax()*p.bz(),z=p.ax()*p.by()-p.ay()*p.bx();
                assertTrue(x*p.cx()+y*p.cy()+z*p.cz()>0,role::name);
                assertEquals(0,p.ax()*p.bx()+p.ay()*p.by()+p.az()*p.bz(),1e-6);
                assertEquals(0,p.cx()*p.bx()+p.cy()*p.by()+p.cz()*p.bz(),1e-6);
                assertEquals(0,p.ax()*p.cx()+p.ay()*p.cy()+p.az()*p.cz(),1e-6);
                double depth=Math.abs(p.az())+Math.abs(p.bz())+Math.abs(p.cz());
                assertTrue(Math.abs(p.x())+Math.abs(p.ax())+Math.abs(p.bx())+Math.abs(p.cx())<48);
                assertTrue(Math.abs(p.y())+Math.abs(p.ay())+Math.abs(p.by())+Math.abs(p.cy())<48);
                assertTrue(Math.abs(p.z())+depth<48);
                near=Math.max(near,p.z()+depth);far=Math.min(far,p.z()-depth);
            }
            assertTrue(near-far>2,role::name);
        }
    }
    @Test void charactersHaveAnimatedDepthAndLoopWithoutChangingTheirMeaning(){
        for(var role:new LimboRole[]{MOTH,HART,GUEST,KNOCK,MIRROR,BORROWER,TRAIN,READER,ECHO,SEAL}){
            var mesh=model(role,0,0);
            assertEquals(mesh,model(role,0,STEPS));
            assertNotEquals(mesh,model(role,0,STEPS/4),role::name);
        }
        assertThrows(IllegalArgumentException.class,()->model(HART,4,1));
    }
    @Test void theTwoHalvesOfTheCrownMeetAtTheLoopSeam(){
        // Check geometry, not part order. Each arc has a partner half a turn away.
        var next=model(SEAL,2,0);
        for(var p:model(SEAL,2,STEPS-1)){
            assertTrue(next.stream().anyMatch(q->p.color()==q.color()
                && Math.hypot(p.x()-q.x(),p.y()-q.y())<1.65 && Math.abs(p.z()-q.z())<.5));
        }
    }
    @Test void warningSignalsAndFinaleAreNotIdleAnimations(){
        for(int step=0;step<STEPS;step++){
            assertNotEquals(model(KNOCK,0,step),model(KNOCK,1,step));
            for(int i=1;i<=3;i++){
                assertNotEquals(model(MIRROR,i-1,step),model(MIRROR,i,step));
                assertNotEquals(model(STRIKE,i-1,step),model(STRIKE,i,step));
                assertNotEquals(model(STRIKE,i,step).size(),model(REFLECTION,i,step).size());
                assertEquals(model(REFLECTION,0,step),model(REFLECTION,i,step));
                assertEquals(model(LANE,0,step),model(LANE,i,step));
            }
            for(var role:new LimboRole[]{READER,ECHO,SEAL,BORROWER})
                for(int i=1;i<3;i++)assertNotEquals(model(role,i-1,step),model(role,i,step));
        }
    }
}
