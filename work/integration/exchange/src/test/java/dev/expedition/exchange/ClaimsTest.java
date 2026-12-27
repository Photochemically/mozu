package dev.expedition.exchange;

import java.io.*;
import java.util.Arrays;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.Claims.Status.*;
import static dev.expedition.exchange.CatalogTest.node;

class ClaimsTest {
    // Numbers denote sizes of matching stacks. A negative cell has another identity or NBT.
    static final class Bag implements Claims.Inventory<Integer> {
        final Integer[] values;
        int writes;
        int failOn;
        Bag(Integer... values){ this.values=values; }
        public int size(){ return values.length; }
        public Integer get(int i){ return values[i]; }
        public boolean empty(Integer value){ return value==0; }
        public int capacity(Integer value){ return value<0?0:64-value; }
        public Integer fill(Integer before,int added){ return before+added; }
        public void set(int i,Integer value){
            values[i]=value;
            if (++writes==failOn) throw new IllegalStateException("simulated adapter interruption");
        }
    }
    private static CompoundTag roundTrip(CompoundTag data) throws IOException {
        var bytes=new ByteArrayOutputStream();
        NbtIo.writeCompressed(data,bytes);
        return NbtIo.readCompressed(new ByteArrayInputStream(bytes.toByteArray()));
    }
    @Test void fullBagNeverDebitsOrPartiallySpillsThenCanChooseEither() throws Exception {
        var data=new CompoundTag();
        var bag=new Bag(61,64,-1);
        assertEquals(FULL,Claims.deliver(data,node("works"),"materials",k->true,bag));
        assertTrue(data.isEmpty());
        assertEquals(0,bag.writes);
        bag.values[2]=0;
        assertEquals(PAID,Claims.deliver(data,node("works"),"gear",k->true,new Bag(-1,-1,0)));
        assertEquals(CLAIMED,Claims.deliver(data,node("works"),"materials",k->true,bag));
    }
    @Test void exactlyFitsMultiplePartialStacksWithoutEmptySlot() throws Exception {
        var data=new CompoundTag(); var bag=new Bag(-1,63,61,64);
        assertEquals(PAID,Claims.deliver(data,node("works"),"materials",k->true,bag));
        assertArrayEquals(new Integer[]{-1,64,64,64},bag.values);
    }
    @Test void mergesBeforeEmptyAndPreservesUnrelatedData() throws Exception {
        var data=new CompoundTag(); data.putInt("other",43);
        var bag=new Bag(0,-1,63);
        assertEquals(PAID,Claims.deliver(data,node("field"),"materials",k->true,bag));
        assertArrayEquals(new Integer[]{1,-1,64},bag.values);
        assertEquals(43,data.getInt("other"));
    }
    @Test void noChoiceCanBeReopenedByReloadRevocationOrAnotherLatePath() throws Exception {
        var data=new CompoundTag(); var a=node("master"); var bag=new Bag(0);
        assertEquals(PAID,Claims.deliver(data,a,"gear",k->k.endsWith("late_tech"),bag));
        var reload=roundTrip(data);
        assertEquals(CLAIMED,Claims.status(reload,a,k->false));
        assertEquals(CLAIMED,Claims.deliver(reload,a,"materials",k->k.endsWith("resonance"),bag));
        assertEquals(1,bag.writes);
        assertEquals("gear",reload.getCompound(Claims.KEY).getString("master"));
    }
    @Test void separatePlayersAndSeparateNodesCanChooseIndependently() throws Exception {
        var a=new CompoundTag(); var b=new CompoundTag(); var bag1=new Bag(0); var bag2=new Bag(0);
        var craft=node("craft");
        assertEquals(PAID,Claims.deliver(a,craft,"gear",k->true,bag1));
        assertEquals(LOCKED,Claims.deliver(b,craft,"materials",k->false,bag2));
        assertEquals(PAID,Claims.deliver(b,craft,"materials",k->true,bag2));
        assertEquals(PAID,Claims.deliver(a,node("field"),"gear",k->true,new Bag(0)));
        assertEquals("materials",roundTrip(b).getCompound(Claims.KEY).getString("craft"));
        assertEquals(2,roundTrip(a).getCompound(Claims.KEY).size());
        assertEquals(1,bag1.writes); assertEquals(1,bag2.writes);
    }
    @Test void unavailableOrInvalidDoesNotIssue() throws Exception {
        var data=new CompoundTag(); var bag=new Bag(0); var craft=node("craft");
        assertThrows(IllegalArgumentException.class,()->Claims.deliver(data,craft,"all",k->true,bag));
        data.putInt(Claims.KEY,0);
        assertEquals(INVALID,Claims.deliver(data,craft,"materials",k->true,bag));
        var history=new CompoundTag();
        history.putString("craft","unknown");
        data.put(Claims.KEY,history);
        assertEquals(INVALID,Claims.deliver(data,craft,"gear",k->true,bag));
        assertEquals(0,bag.writes);
    }
    @Test void interruptionDuringCommitRollsBackBothStacksAndOnlyThisMark() throws Exception {
        var data=new CompoundTag();
        assertEquals(PAID,Claims.deliver(data,node("craft"),"gear",k->true,new Bag(0)));
        var saved=data.copy();
        var bag=new Bag(63,0);
        bag.failOn=2;
        assertThrows(IllegalStateException.class,()->Claims.deliver(data,node("works"),"materials",k->true,bag));
        assertArrayEquals(new Integer[]{63,0},bag.values);
        assertEquals(saved,data);
        assertEquals(PAID,Claims.deliver(data,node("works"),"materials",k->true,bag));
    }
    @Test void conservationForEveryTwoSlotCapacityPair() throws Exception {
        var works=node("works");
        for(int a=-1;a<=64;a++)for(int b=-1;b<=64;b++){
            var bag=new Bag(a,b);
            var record=new CompoundTag();
            int capacity=(a<0?0:64-a)+(b<0?0:64-b);
            var result=Claims.deliver(record,works,"materials",k->true,bag);
            assertEquals(capacity<4?FULL:PAID,result);
            assertEquals((capacity<4?0:4)+a+b,Arrays.stream(bag.values).mapToInt(Integer::intValue).sum());
            assertTrue(Arrays.stream(bag.values).allMatch(v->v<=64));
            assertEquals(capacity<4,record.isEmpty());
        }
    }
}
