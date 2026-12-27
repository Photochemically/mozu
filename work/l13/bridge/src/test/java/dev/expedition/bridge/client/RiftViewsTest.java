package dev.expedition.bridge.client;

import dev.expedition.bridge.domain.NaturalEntryPlan.Type;
import dev.expedition.bridge.portal.RiftFaceSync.*;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RiftViewsTest {
    @Test void checkpointAndUnloadOnlyProtectTheConfirmedEntity(){
        var cache=new RiftViews<Face>();
        var src=ResourceLocation.parse("dimdoors:dungeon_pockets");
        var dst=ResourceLocation.parse("minecraft:overworld");
        var pos=new BlockPos(859,32,262);
        var exit=new Face(pos,Type.CRIMSON,false,123);
        var entity=new Object();
        cache.remember(src,pos,entity,exit);
        assertFalse(cache.stale(entity));
        cache.accept(new View(src,List.of(exit)),(f,last)->f);
        cache.remember(src,pos,entity,exit);
        for(int i=0;i<41;i++)cache.tick();
        assertNull(cache.get(src,pos));
        assertSame(exit,cache.crossing(src,pos,entity));
        assertNull(cache.crossing(dst,pos,entity));
        assertNull(cache.crossing(src,pos,new Object()));
        assertNull(cache.crossing(src,pos.above(),entity));
        cache.accept(new View(dst,List.of(new Face(pos,Type.CHERRY,false))),(f,last)->f);
        cache.remove(src);
        assertNull(cache.crossing(src,pos,entity));
        assertTrue(cache.stale(entity));assertTrue(cache.departed(entity));assertFalse(cache.stale(new Object()));
        assertEquals(Type.CHERRY,cache.get(dst,pos).door());
        for(int i=0;i<4;i++)cache.tick();
        assertFalse(cache.stale(entity));
    }
    @Test void noCacheExtensionByDrawingAndNoGraceAfterWithdrawalOrLogout(){
        var cache=new RiftViews<Face>();
        var key=ResourceLocation.parse("minecraft:overworld");
        var pos=BlockPos.ZERO;
        var f=new Face(pos,Type.CHERRY,false);
        var entity=new Object();
        for(int mode=0;mode<4;mode++){
            cache.accept(new View(key,List.of(f)),(face,last)->face);
            cache.remember(key,pos,entity,f);
            switch(mode){
                case 0 -> cache.accept(new View(key,List.of()),(face,last)->face);
                case 1 -> cache.accept(new View(key,List.of(new Face(pos,Type.GOLD,false))),(face,last)->face);
                case 2 -> {cache.remove(key);cache.clear();}
                default -> {for(int i=0;i<101;i++){cache.remember(key,pos,entity,f);cache.tick();}}
            }
            assertNull(cache.crossing(key,pos,entity));
            assertFalse(cache.stale(entity));
        }
    }
    @Test void preflightSurvivesSourceUnloadButDoesNotBleedOrOutliveWithdrawal(){
        var cache=new RiftViews<Face>();
        var src=ResourceLocation.parse("minecraft:overworld");
        var dst=ResourceLocation.parse("dimdoors:dungeon");
        var pos=new BlockPos(-26,50,70);
        var entrance=new Face(pos,Type.CHERRY,false);
        var exit=new Face(pos,Type.GOLD,false,1049);
        cache.accept(new View(src,List.of(entrance)),(f,last)->f);
        cache.accept(new View(dst,List.of(exit)),(f,last)->f);
        assertSame(entrance,cache.get(src,pos));
        cache.remove(src);
        assertNull(cache.get(src,pos));
        assertSame(exit,cache.get(dst,pos));
        cache.accept(new View(dst,List.of()),(f,last)->f);
        assertNull(cache.get(dst,pos));
        cache.accept(new View(dst,List.of(exit)),(f,last)->f);
        for(int i=0;i<41;i++)cache.tick();
        assertNull(cache.get(dst,pos));
        cache.accept(new View(src,List.of(entrance)),(f,last)->f);
        cache.clear();
        assertNull(cache.get(src,pos));
    }
}
