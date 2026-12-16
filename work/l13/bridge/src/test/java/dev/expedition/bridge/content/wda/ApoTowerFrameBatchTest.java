package dev.expedition.bridge.content.wda;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ApoTowerFrameBatchTest {
    private record Frame(int slot) {}
    private final List<Frame> frames=List.of(new Frame(0),new Frame(1),new Frame(2),new Frame(3));
    private final Map<Integer,Frame> live=new HashMap<>();

    private boolean add(Frame f) { return live.putIfAbsent(f.slot(),f)==null; }
    private boolean valid(int i,Frame f) { return live.get(i)==f; }
    private void discard(Frame f) { if(live.get(f.slot())==f)live.remove(f.slot()); }

    @Test void attachesExactlyOnceAndChecksAllFour() {
        var checks=new int[4];
        ApoTowerFrames.attachBatch(frames,this::add,(i,f)->{ checks[i]++; return valid(i,f); },this::discard);
        assertArrayEquals(new int[]{2,2,2,2},checks);
        for(int i=0;i<4;i++)assertSame(frames.get(i),live.get(i));
    }

    @Test void rejectsIncompleteBatchBeforeAnyWorldChange() {
        assertThrows(IllegalArgumentException.class,()->ApoTowerFrames.attachBatch(
                frames.subList(0,3),this::add,this::valid,this::discard));
        assertTrue(live.isEmpty());
    }

    @Test void reportedSuccessWithoutRegistrationStopsImmediately() {
        var calls=new ArrayList<Integer>();
        assertThrows(IllegalStateException.class,()->ApoTowerFrames.attachBatch(frames,f->{
            calls.add(f.slot());
            return f.slot()==1 || add(f);
        },this::valid,this::discard));
        assertEquals(List.of(0,1),calls);
        assertTrue(live.isEmpty());
    }

    @Test void rejectionAfterPartialRegistrationIncludesCurrentFrameInCleanup() {
        assertThrows(IllegalStateException.class,()->ApoTowerFrames.attachBatch(frames,
                f->add(f) && f.slot()!=2,this::valid,this::discard));
        assertTrue(live.isEmpty());
    }

    @Test void laterCallbackCanInvalidateAnEarlierFrame() {
        var changed=new HashSet<Integer>();
        assertThrows(IllegalStateException.class,()->ApoTowerFrames.attachBatch(frames,f->{
            if(f.slot()==3)changed.add(0);
            return add(f);
        },(i,f)->valid(i,f) && !changed.contains(i),this::discard));
        assertTrue(live.isEmpty());
    }

    @Test void identityCollisionDoesNotRemoveForeignFrame() {
        Frame foreign=new Frame(1);
        live.put(1,foreign);
        assertThrows(IllegalStateException.class,()->ApoTowerFrames.attachBatch(frames,
                this::add,this::valid,this::discard));
        assertEquals(1,live.size());
        assertSame(foreign,live.get(1));
    }

    @Test void cleanupFailuresDoNotMaskTheCauseOrSkipRemainingFrames() {
        var cause=new IllegalStateException("join");
        var secondary=new IllegalStateException("discard");
        assertSame(cause,assertThrows(IllegalStateException.class,()->ApoTowerFrames.attachBatch(frames,f->{
            add(f);
            if(f.slot()==2)throw cause;
            return true;
        },this::valid,f->{
            if(f.slot()==1)throw secondary;
            discard(f);
        })));
        assertArrayEquals(new Throwable[]{secondary},cause.getSuppressed());
        assertEquals(Set.of(1),live.keySet());
    }
}
