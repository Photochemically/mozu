package dev.expedition.exchange;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import static dev.expedition.exchange.EchoThread.*;

class EchoThreadTest {
    private static final UUID A=new UUID(4,5),B=new UUID(5,4);
    private final EchoThread thread=new EchoThread(A,new BlockPos(2048,62,-1),new BlockPos(520,72,-58));

    @Test void reloadOwnerAndExactRelease(){
        CompoundTag data=new CompoundTag();
        data.putString("other","unchanged");
        assertTrue(thread.store(data));
        var reload=data.copy();
        assertEquals(thread,EchoThread.read(reload,A));
        assertNull(EchoThread.read(reload,B));
        assertFalse(thread.store(reload));
        assertFalse(new EchoThread(A,thread.island().east(),thread.shore()).release(reload));
        assertTrue(thread.release(reload));
        assertFalse(thread.release(reload));
        assertEquals(Set.of("other"),reload.getAllKeys());
    }
    @Test void unknownFieldsBadVersionTypeAndPayloadArePreserved(){
        for(int i=0;i<6;i++){
            var raw=new CompoundTag();thread.store(raw);
            var tag=raw.getCompound(TRIP);
            switch(i){
                case 0 -> tag.putInt("future",1);
                case 1 -> tag.putString("v","1");
                case 2 -> tag.putInt("v",2);
                case 3 -> tag.putString("owner",A.toString());
                case 4 -> tag.putDouble("end",thread.island().asLong());
                case 5 -> raw.putByte(TRIP,(byte)1);
            }
            var before=raw.copy();
            assertNull(read(raw,A));assertFalse(thread.release(raw));assertFalse(thread.store(raw));
            assertEquals(before,raw);
        }
    }
    @Test void portalCannotDesignateMainIslandVoidOrArbitraryRemoteDestination(){
        assertFalse(outer(new BlockPos(1023,70,0)));
        assertFalse(outer(new BlockPos(-1024,70,0)));
        assertTrue(outer(new BlockPos(-1025,70,0)));
        assertFalse(outer(new BlockPos(1024,0,0)));
        assertFalse(outer(new BlockPos(Integer.MIN_VALUE,50,0)));
        assertTrue(thread.valid());
        for(var bad:List.of(new BlockPos(520,19,-58),new BlockPos(520,254,-58),
                new BlockPos(673,80,0),new BlockPos(520,60,-162))){
            var t=new EchoThread(A,thread.island(),bad);
            assertFalse(t.valid());assertFalse(t.store(new CompoundTag()));
        }
    }
    @Test void onlyPracticeThenPersonalWinAndReturnCanYieldOneEnding(){
        var book=new CompoundTag();
        assertFalse(finish(book,true));assertFalse(learn(book,0));assertFalse(learn(book,-1));
        assertFalse(learn(book,8));assertFalse(learn(book,16));
        assertTrue(learn(book,1));assertFalse(learn(book,7));
        assertEquals(Chapter.REPLIED,chapter(book));
        assertFalse(finish(book,false));assertEquals(10,falling(chapter(book),true));
        assertTrue(finish(book,true));
        assertEquals(Chapter.HOME,chapter(book.copy()));assertFalse(finish(book,true));
        assertEquals(15,falling(chapter(book),true));assertEquals(10,falling(chapter(book),false));
        assertNull(read(book,A));
        assertFalse(book.contains(LimboRecord.KEY));assertFalse(book.contains(LimboSurvey.KEY));
        for(int mask:new int[]{1,2,3,4,5,6,7,15})assertTrue(learn(new CompoundTag(),mask));
    }
    @Test void unknownChapterIsNeitherRewardNorPermissionToOverwrite(){
        for(int i:new int[]{-1,0,3,64}){
            var book=new CompoundTag();book.putByte(MEMORY,(byte)i);
            assertEquals(Chapter.INVALID,chapter(book));
            assertFalse(learn(book,7));assertFalse(finish(book,true));assertEquals(i,book.getByte(MEMORY));
        }
        var other=new CompoundTag();other.putInt(MEMORY,2);
        assertEquals(Chapter.INVALID,chapter(other));assertEquals(Chapter.INVALID,chapter(null));
        assertFalse(learn(null,3));assertFalse(finish(null,true));
    }
    @Test void sharingTheWorldMarkDoesNotCompleteTheOtherPlayersStory(){
        var world=new WorldChapter();world.win(WorldChapter.Mark.END);world.win(WorldChapter.Mark.NAME);
        var ledgerA=new CompoundTag();var ledgerB=new CompoundTag();
        assertTrue(learn(ledgerA,2));assertTrue(learn(ledgerB,4));
        long receipt=LimboRecord.begin(ledgerA,100L);
        assertTrue(LimboRecord.win(ledgerA,receipt));
        var old=ledgerA.copy();
        assertTrue(finish(ledgerA,LimboRecord.state(ledgerA,200L)==LimboRecord.State.WON));
        assertFalse(finish(ledgerB,LimboRecord.state(ledgerB,200L)==LimboRecord.State.WON));
        assertEquals(Chapter.REPLIED,chapter(ledgerB));assertEquals(Chapter.HOME,chapter(ledgerA));
        ledgerA.remove(MEMORY);old.remove(MEMORY);assertEquals(old,ledgerA);
    }
}
