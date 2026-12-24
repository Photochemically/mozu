package dev.expedition.bridge.client;

import dev.expedition.bridge.domain.NaturalEntryPlan.Type;
import java.util.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RiftMotionTest {
    @Test void openedOnArrivalShowsFullFaceAndAdjacentDoorsReverseIndependently(){
        var a=new RiftMotion();var b=new RiftMotion();
        assertEquals(1,b.aperture(true,100));
        assertEquals(0,a.aperture(false,100));
        assertEquals(0,a.aperture(true,105));
        assertEquals(.5,a.aperture(false,109));
        assertEquals(.25,a.aperture(false,113));
        assertEquals(0,a.aperture(false,117));
        assertEquals(1,b.aperture(true,117));
        assertEquals(0,b.aperture(false,1));
    }
    @Test void particlesRespectMinimumDistanceFailureAndProgress(){
        assertEquals(0,RiftMotion.count(false,0,0,true));
        assertEquals(0,RiftMotion.count(false,2,401,true));
        assertEquals(0,RiftMotion.count(true,2,1,true));
        assertEquals(10,RiftMotion.count(false,2,1,true));
        assertEquals(2,RiftMotion.count(false,1,1,false));
        assertEquals(0,RiftMotion.frame(33,true,0));
        assertEquals(0,RiftMotion.frame(33,false,1025));
        assertEquals(0,RiftMotion.frame(48,false,0));
        for(var door:Type.values())for(int i=0;i<10;i++){
            var early=RiftMotion.mote(door,i,133.5,0);
            var late=RiftMotion.mote(door,i,133.5,.99);
            assertTrue(Math.hypot(late.x()-.5,late.y()-1)<=Math.hypot(early.x()-.5,early.y()-1)+1e-6);
            assertTrue(early.y()>=0 && early.y()<=2 && early.size()>=0 && early.size()<.15);
        }
    }
    @Test void everyDoorHasDistinctFramesIntactWindowsAndItsOwnMote()throws Exception{
        var first=new HashSet<Integer>();
        for(var door:Type.values()){
            String id=door.name().toLowerCase(Locale.ROOT);
            try(var in=getClass().getResourceAsStream("/assets/expedition_bridge/textures/rift/"+id+".png")){
                assertNotNull(in);
                var image=ImageIO.read(in);
                assertEquals(256,image.getWidth());assertEquals(128,image.getHeight());
                var hashes=new HashSet<Integer>();
                for(int row=0;row<3;row++)for(int n=0;n<16;n++){
                    var grid=image.getRGB(16*n,32*row,16,32,null,0,16);
                    assertTrue(Arrays.stream(grid).allMatch(argb->(argb>>>24)==255));
                    int hash=Arrays.hashCode(grid);
                    if(n==0)assertTrue(first.add(hash));
                    hashes.add(hash);
                }
                assertTrue(hashes.size()>=16);
                int[] sprite=image.getRGB(0,96,7,7,null,0,7);
                assertTrue(Arrays.stream(sprite).anyMatch(argb->argb==0));
                assertTrue(Arrays.stream(sprite).anyMatch(argb->argb!=0));
            }
        }
    }
}
