package dev.expedition.bridge.portal;

import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.NaturalEntryPlan.Type;
import dev.expedition.bridge.portal.RiftFaceSync.*;
import io.netty.buffer.Unpooled;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RiftFaceSyncTest {
    @Test void boundedSnapshotAndEmptyWithdrawal(){
        var faces=new ArrayList<Face>();
        var dim=ResourceLocation.parse("minecraft:overworld");
        for(int i=0;i<=32;i++){
            var msg=new View(dim,faces);
            var buf=new FriendlyByteBuf(Unpooled.buffer());
            try{
                msg.encode(buf);
                assertTrue(buf.readableBytes()<360);
                assertEquals(msg,View.decode(buf));
                assertFalse(buf.isReadable());
            }finally{buf.release();}
            faces.add(new Face(new BlockPos(i-65,214,-77),Type.values()[i%9],i%2==1));
            assertEquals(i,msg.faces().size());
        }
        assertThrows(IllegalArgumentException.class,()->new View(dim,faces));
        var buf=new FriendlyByteBuf(Unpooled.buffer());
        try{
            buf.writeResourceLocation(dim);buf.writeByte(33);
            assertThrows(IllegalArgumentException.class,()->View.decode(buf));
        }finally{buf.release();}
    }

    @Test void adjacentCellsAndDimensionsAreIndependentAndVisitorCanStop(){
        var index=new EntranceIndex();
        for(String d:List.of("a","b"))for(int i:new int[]{-114,-113,-65,-64,-63,-16,-15,600})
            index.add(new PortalRecord.Site(d,i,67,0));
        var selected=new ArrayList<Integer>();
        assertFalse(index.anyNearby("a",-64,0,49,site->{selected.add(site.x());return false;}));
        assertEquals(List.of(-65,-64,-63,-16),selected);
        selected.clear();
        assertTrue(index.anyNearby("a",-64,0,49,site->{selected.add(site.x());return selected.size()>=2;}));
        assertEquals(List.of(-65,-64),selected);
        assertFalse(index.nearby("c",-64,0,49));
    }

    @Test void exitNeedsExactPhysicalBlockAndKeepsSourceArtwork(){
        var pos=new BlockPos(1,70,-2);
        var exit=new Face(pos,Type.UNSTABLE,false,1573);
        assertTrue(exit.matches(Type.CHERRY.block,1573));
        assertFalse(exit.matches(Type.UNSTABLE.block,1572));
        assertFalse(new Face(pos,Type.UNSTABLE,false).matches(Type.CHERRY.block,1573));
        var view=new View(ResourceLocation.parse("dimdoors:dungeon"),List.of(exit,new Face(pos.above(),Type.GOLD,false,0)));
        var buf=new FriendlyByteBuf(Unpooled.buffer());
        try{
            view.encode(buf);
            assertEquals(view,View.decode(buf));
            assertFalse(buf.isReadable());
        }finally{buf.release();}
        assertThrows(IllegalArgumentException.class,()->new Face(pos,Type.GOLD,true,10));
    }
}
