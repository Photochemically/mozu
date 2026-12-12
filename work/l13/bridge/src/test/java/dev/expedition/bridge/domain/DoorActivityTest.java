package dev.expedition.bridge.domain;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DoorActivityTest {
    @Test void visibleStagesAdvanceAndRetreatOneAtATime() {
        int stage=0;
        for(int i=1;i<=3;i++)assertEquals(i,stage=DoorActivity.next(stage,false,1));
        for(int i=2;i>=0;i--)assertEquals(i,stage=DoorActivity.next(stage,false,Double.POSITIVE_INFINITY));
        for(int i=1;i<=3;i++)assertEquals(i,stage=DoorActivity.next(stage,true,400));
        assertEquals(3,DoorActivity.next(stage,true,400));
        assertEquals(0,DoorActivity.next(0,false,400));
    }
    @Test void hoveringAtThresholdDoesNotFlicker() {
        assertEquals(0,DoorActivity.next(0,false,105));assertEquals(1,DoorActivity.next(1,false,105));
        assertEquals(1,DoorActivity.next(1,false,40));assertEquals(2,DoorActivity.next(2,false,40));
        assertEquals(2,DoorActivity.next(2,false,12));assertEquals(3,DoorActivity.next(3,false,12));
    }
    private final CrimsonOpening cue=new CrimsonOpening();
    private final PortalRecord.Site door=new PortalRecord.Site(SourceDimensions.OVERWORLD,17,72,91);
    private final PortalRecord p=new PortalRecord(UUID.randomUUID(),PortalKind.EXPLORATION,5,door,7);
    @Test void duplicateHalvesAreSilentButRealReopenWorksInSameTick() {
        assertTrue(cue.notify(8,p,door,p.id(),true,true,true));
        assertFalse(cue.notify(8,p,door,p.id(),true,true,true));
        assertFalse(cue.notify(8,p,door,p.id(),false,false,true));
        assertTrue(cue.notify(8,p,door,p.id(),true,true,true));
        assertTrue(cue.notify(10,p,door,p.id(),true,true,true));
    }
    @Test void noCueForOtherSourcesTiersOrUnsuccessfulOpen() {
        for(String source:new String[]{SourceDimensions.NETHER,SourceDimensions.END,"dimdoors:dungeon_pockets"}) {
            var pos=new PortalRecord.Site(source,17,72,91);
            var foreign=new PortalRecord(p.id(),PortalKind.EXPLORATION,5,pos,7);
            assertFalse(cue.notify(1,foreign,pos,p.id(),true,true,true));
        }
        assertFalse(cue.notify(1,new PortalRecord(p.id(),PortalKind.EXPLORATION,4,door,7),door,p.id(),true,true,true));
        assertFalse(cue.notify(1,p,door,p.id(),true,false,true));
        assertFalse(cue.notify(1,p,door,p.id(),true,true,false));
        assertFalse(cue.notify(1,p,door,UUID.randomUUID(),true,true,true));
        assertFalse(cue.notify(1,null,door,p.id(),true,true,true));
        assertTrue(cue.notify(1,p,door,p.id(),true,true,true));
    }
}
