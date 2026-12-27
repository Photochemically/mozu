package dev.expedition.bridge.content.wda;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NativeChunkTest {
    @Test void partialRootNeverReplaysOtherPiecesOrFinish(){
        var seen=new ArrayList<Integer>();
        var cursor=new NativeChunk.Cursor(4);
        for(int i=0;i<6;i++){
            boolean done=cursor.run(piece->{seen.add(piece);return seen.size()>2;},()->false,()->seen.add(-1));
            assertEquals(i==5,done);
        }
        assertEquals(List.of(0,0,0,1,2,3,-1),seen);
        assertThrows(IllegalStateException.class,()->cursor.run(i->true,()->true,()->fail()));
    }
    @Test void preserveRandomSequenceEvenWithForcedPauses(){
        var cursor=new NativeChunk.Cursor(169);
        var expected=new Random(20261104);
        var stream=new Random(20261104);
        var seen=new ArrayList<Integer>();
        int batches=1;
        while(!cursor.run(i->{assertEquals(i,seen.size());seen.add(stream.nextInt());return true;},
                ()->true,()->seen.add(stream.nextInt())))batches++;
        assertEquals(22,batches);
        assertEquals(expected.ints(170).boxed().toList(),seen);
    }
    @Test void emptyClipStillFinalizesAndFailureCannotResume(){
        assertTrue(new NativeChunk.Cursor(0).run(i->{fail();return false;},()->true,()->{}));
        var cursor=new NativeChunk.Cursor(1);
        assertThrows(ArithmeticException.class,()->cursor.run(i->{throw new ArithmeticException();},()->false,()->fail()));
        assertThrows(IllegalStateException.class,()->cursor.run(i->true,()->true,()->fail()));
    }
    @Test void stopBeforeTheFirstWetOrStatefulBlock(){
        assertEquals(0,KayraSlices.dryRun(4096,i->true));
        assertEquals(0,KayraSlices.dryRun(5000,i->i!=1023));
        assertEquals(1024,KayraSlices.dryRun(5000,i->i!=1024));
        assertEquals(3072,KayraSlices.dryRun(24367,i->true));
        int original=24367,remaining=original,done=0;
        while(remaining>4096){
            int start=done;
            int prefix=KayraSlices.dryRun(remaining,i->start+i<16003);
            if(prefix==0)break;
            remaining-=prefix;done+=prefix;
        }
        assertEquals(original,done+remaining);
        assertTrue(done<=16003&&16003-done<1024);
    }
}
