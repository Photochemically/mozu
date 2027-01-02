package dev.expedition.exchange;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import java.io.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.Vacancy.*;
import static dev.expedition.exchange.WorldChapter.Mark.*;

class VacancyTest {
    static CompoundTag reload(CompoundTag data) throws IOException {
        var out=new ByteArrayOutputStream();
        NbtIo.writeCompressed(data,out);
        return NbtIo.readCompressed(new ByteArrayInputStream(out.toByteArray()));
    }
    @Test void rollCallOpensTheShoreIndependentlyButDoesNotReplaceTheDragon() throws Exception {
        var state=new WorldChapter();
        assertFalse(open(state,true,false));
        state.win(SEA);state.win(ASH);
        assertFalse(open(state,true,false));
        state.win(NAME);
        assertTrue(open(state,true,false));
        assertFalse(open(state,true,true));
        state.win(END);
        var copy=WorldChapter.read(reload(state.save(new CompoundTag())));
        for(boolean island:new boolean[]{true,false}){
            assertTrue(open(copy,true,island));
            assertFalse(open(copy,false,island));
        }
        var bad=copy.save(new CompoundTag());bad.putInt("victories",31);
        assertFalse(open(WorldChapter.read(bad),true,true));
    }
    @Test void dragonAloneDoesNotRevealSeats(){
        var state=new WorldChapter();state.win(END);
        assertFalse(open(state,true,true));assertFalse(open(state,true,false));
    }
    @Test void aSingleFindAndAReturnAreEnoughInEveryOrder() throws Exception {
        for(var first:Seat.values()){
            var a=new CompoundTag();var b=new CompoundTag();
            a.putInt("other",42);
            assertTrue(find(a,first));
            assertFalse(find(a,first));assertFalse(find(a,null));
            assertEquals(0,read(b));
            a=reload(a);
            assertEquals(first.bit(),pending(read(a)));
            assertEquals(first.bit(),settle(a));
            assertEquals(0,settle(a));
            assertTrue(counter(read(a),EchoThread.Chapter.HOME,true));
            assertEquals(42,a.getInt("other"));
            var single=read(a);
            for(var rest:Seat.values())if(rest!=first)assertTrue(find(a,rest));
            a=reload(a);
            assertEquals(first.bit(),answered(read(a)));
            assertEquals(ALL^first.bit(),settle(a));
            assertEquals(63,read(reload(a)));
            assertEquals(0,settle(a));assertEquals(0,settle(b));
            assertFalse(counter(read(b),EchoThread.Chapter.HOME,true));
            assertNotEquals(single,read(a));
        }
    }
    @Test void noSyntheticWinOrAutomaticEnrollment(){
        var data=new CompoundTag();
        for(var s:Seat.values())assertTrue(find(data,s));
        assertFalse(counter(read(data),EchoThread.Chapter.HOME,true));
        assertEquals(ALL,settle(data));
        assertEquals(java.util.Set.of(KEY),data.getAllKeys());
        for(var chapter:EchoThread.Chapter.values()){
            assertFalse(counter(read(data),chapter,false));
            assertEquals(chapter==EchoThread.Chapter.HOME,counter(read(data),chapter,true));
        }
    }
    @Test void corruptAndFutureValuesAreNotReplaced(){
        assertEquals(-1,read(null));
        for(int b=-128;b<128;b++){
            var book=new CompoundTag();book.putByte(KEY,(byte)b);
            var old=book.copy();
            boolean accepted=b>0 && b<64 && ((b>>3)&~b)==0;
            assertEquals(accepted?b:-1,read(book));
            if(accepted)continue;
            assertFalse(known(read(book),Seat.LETTER));
            assertFalse(find(book,Seat.PLATFORM));assertEquals(0,settle(book));
            assertFalse(counter(read(book),EchoThread.Chapter.HOME,true));
            assertEquals(old,book);
        }
        var n=new CompoundTag();n.putInt(KEY,63);
        assertEquals(-1,read(n));assertFalse(find(n,Seat.BELL));assertEquals(0,settle(n));
        assertTrue(n.contains(KEY,3));
    }
    @Test void everyRegionOffersThreeDifferentSeatsWithoutWaitingForTheTide(){
        for(long seed:new long[]{0,25,-23,Long.MAX_VALUE})for(int x:new int[]{-338,0,99,831}){
            var region=LimboTide.zone(seed,x,-x,0).region();
            for(long now:new long[]{0,601,2020,2399,90023}){
                var all=new CompoundTag();
                for(int i=0;i<4;i++){
                    var point=LimboArchive.point(seed,region,i);
                    var stop=LimboArchive.here(seed,point.x(),point.z(),now);
                    var seat=Seat.at(stop==null?null:stop.site());
                    if(i==3)assertNull(seat);
                    else assertTrue(find(all,seat));
                }
                assertEquals(ALL,read(all));
            }
        }
    }
    @Test void cluesDoNotExposeLaterChaptersBeforeTheirTrigger(){
        assertTrue(clue(0,false,false).contains("屠龙"));
        assertTrue(clue(0,true,false).contains("遗书库"));
        assertTrue(clue(1,true,false).contains("紫颂"));
        assertFalse(clue(1,true,true).contains("红框"));
        assertTrue(clue(9,true,true).contains("红框"));
        assertFalse(clue(9,true,false).contains("红框"));
        assertTrue(clue(-1,true,true).contains("保留"));
    }
}
