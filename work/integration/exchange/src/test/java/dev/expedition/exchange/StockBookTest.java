package dev.expedition.exchange;

import java.util.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StockBookTest {
    private static StockBook plant(String site,long stored){
        var book=new StockBook();
        book.capture(site,Map.of("FE",stored,"prepaid",4L,"queue",1L));
        return book;
    }
    @Test void compressedSaveSurvivesASecondWriteAndPointOrderDoesNotMatter()throws Exception{
        var book=plant("A",600);
        book.capture("B",Map.of("slot 1",3L,"wear",100L,"step",0L));
        var ps=new CompoundTag();
        ps.put(StockBook.KEY,book.write());
        for(int i=0;i<2;i++){
            var out=new java.io.ByteArrayOutputStream();
            NbtIo.writeCompressed(ps,out);
            ps=NbtIo.readCompressed(new java.io.ByteArrayInputStream(out.toByteArray()));
        }
        var copy=StockBook.read(ps.getCompound(StockBook.KEY));
        var current=new StockBook();
        current.capture("B",Map.of("slot 1",3L,"wear",100L,"step",0L));
        current.capture("A",Map.of("FE",600L,"prepaid",4L,"queue",1L));
        assertEquals(2,copy.size());
        assertTrue(copy.compare(current).isEmpty());
    }
    @Test void aMissingMachineOrWrongDimensionCannotBecomeAWithdrawal(){
        var book=plant("dim_a @1",0);
        var smaller=plant("dim_a @1",0);
        assertFalse(book.matches(plant("dim_b @1",0)));
        book.capture("B",Map.of("FE",15L));
        assertThrows(IllegalArgumentException.class,()->book.compare(smaller));
        assertThrows(IllegalArgumentException.class,()->book.capture("B",Map.of("FE",0L)));
        assertEquals(15,book.write().getCompound("B").getLong("FE"));
    }
    @Test void identicalTotalsDoNotHideFluidChangesOrLostJobs(){
        var before=new StockBook();
        var now=new StockBook();
        before.capture("A",Map.of("oil",50L,"step",0L,"wear",17L));
        now.capture("A",Map.of("ethanol",50L,"wear",20L));
        var diff=before.compare(now);
        assertEquals(4,diff.size());
        assertNull(diff.get(0).before());
        assertNull(diff.get(2).after());
        assertEquals(0L,diff.get(2).before());
        assertTrue(diff.get(3).describe().contains("17 → 20"));
        assertEquals(diff,before.compare(now));
    }
    @Test void observersHaveIndependentImmutableBaselines(){
        var data=new HashMap<String,Long>();
        data.put("FE",12L);
        var first=new StockBook();
        first.capture("A",data);
        var a=new CompoundTag();
        a.put(StockBook.KEY,first.write());
        data.put("FE",0L);
        var b=new CompoundTag();
        b.put(StockBook.KEY,plant("A",99).write());
        assertEquals(12,a.getCompound(StockBook.KEY).getCompound("A").getLong("FE"));
        a.remove(StockBook.KEY);
        assertEquals(99,b.getCompound(StockBook.KEY).getCompound("A").getLong("FE"));
    }
    @Test void corruptOrOversizedCheckpointsFailClosed(){
        var tag=plant("A",13).write();
        tag.getCompound("A").putString("FE","13");
        assertThrows(IllegalArgumentException.class,()->StockBook.read(tag));
        assertThrows(IllegalArgumentException.class,()->StockBook.read(new CompoundTag()));
        assertThrows(IllegalArgumentException.class,()->plant("A",-1));
        assertThrows(IllegalArgumentException.class,()->plant("A".repeat(257),0));
        var book=new StockBook();
        for(int i=0;i<8;i++)book.capture("machine"+i,Map.of("mB",25L));
        assertThrows(IllegalArgumentException.class,()->book.capture("extra",Map.of("FE",1L)));
        assertEquals(8,book.size());
    }
}
