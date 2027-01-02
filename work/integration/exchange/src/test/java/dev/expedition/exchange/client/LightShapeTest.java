package dev.expedition.exchange.client;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import java.util.Arrays;
import java.util.HashSet;
class LightShapeTest {
    @Test void allFramesHaveFiniteThreeDimensionalGeometryAndGlowingWindows(){
        var unique=new HashSet<Integer>();
        for(int pose=0;pose<10;pose++)for(int tick=0;tick<32;tick++){
            var parts=LightShape.body(pose,tick);
            assertSame(parts,LightShape.body(pose,tick+32));
            unique.add(Arrays.hashCode(parts));
            assertTrue(parts.length>40 && parts.length<90);
            int glow=0;
            for(var p:parts){
                double det=p.ax()*(p.by()*p.cz()-p.bz()*p.cy())-p.ay()*(p.bx()*p.cz()-p.bz()*p.cx())
                    +p.az()*(p.bx()*p.cy()-p.by()*p.cx());
                assertTrue(Double.isFinite(det) && Math.abs(det)>1e-8);
                assertTrue(Math.abs(p.x())<2 && Math.abs(p.y())<3 && Math.abs(p.z())<2);
                if(p.color()==(pose>=5?0xff4236:0xffb34c))glow++;
            }
            assertTrue(glow>=4);
        }
        assertEquals(320,unique.size());
    }
    @Test void signalBoundsAndNegativeTime(){
        assertSame(LightShape.body(9,31),LightShape.body(500,-1));
        assertSame(LightShape.body(0,0),LightShape.body(-1,0));
    }
}
