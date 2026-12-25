package dev.expedition.bridge.client;

import dev.expedition.bridge.domain.NaturalEntryPlan.Type;
import dev.expedition.bridge.portal.RiftFaceSync.*;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RiftViewsTest {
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
