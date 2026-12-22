package dev.expedition.bridge.portal;

import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.storage.ExpeditionSavedData;
import net.minecraft.nbt.CompoundTag;
import java.util.*;
import org.junit.jupiter.api.Test;
import static dev.expedition.bridge.portal.EntranceInspection.State.*;
import static dev.expedition.bridge.portal.EntranceInspection.Action.*;
import static dev.expedition.bridge.portal.EntranceInspection.classify;
import static org.junit.jupiter.api.Assertions.*;

class EntranceInspectionTest {
    private final UUID a=UUID.randomUUID(),b=UUID.randomUUID();
    private final PortalRecord.Site site=new PortalRecord.Site("minecraft:overworld",21,80,-17);
    private PortalRecord ready(PortalKind kind){
        var p=new PortalRecord(UUID.randomUUID(),kind,kind==PortalKind.EXPLORATION?2:0,site,52);
        p.reserve("test:room",new PortalRecord.Destination("dimdoors:dungeon_pockets",12,
                new BlockBounds(0,0,0,32,32,32),new PortalRecord.Site("dimdoors:dungeon_pockets",8,4,8)));
        p.generationStarted();p.generationComplete();
        p.bindReturnAnchor(a,site);p.entered(a);p.visits().confirmedSafeExit(a);
        return p;
    }
    private EntranceInspection view(EntranceInspection.State state){
        return new EntranceInspection(state,state!=UNLOADED&&state!=CLEAR,state==INTACT||state==LOWER_ONLY);
    }
    private PortalRecord reload(PortalRecord p){
        var data=new ExpeditionSavedData();data.add(p);
        return ExpeditionSavedData.load(data.save(new CompoundTag())).get(p.id());
    }
    @Test void missingLowerForeignBlockOrUnrelatedRiftNeverProveOwnership(){
        assertEquals(CLEAR,classify(true,false,false,true,false,false));
        assertEquals(MISMATCH,classify(false,false,false,false,true,true));
        assertEquals(MISMATCH,classify(false,true,false,false,true,true));
        for(boolean pair:List.of(true,false)){
            assertEquals(NO_RIFT,classify(false,true,pair,!pair,false,false));
            assertEquals(WRONG_TARGET,classify(false,true,pair,!pair,true,false));
            assertEquals(pair?INTACT:LOWER_ONLY,classify(false,true,pair,!pair,true,true));
        }
    }
    @Test void bothSpecialDoorsCanResumeBetweenWritesAndAfterRemoval(){
        for(var kind:List.of(PortalKind.GOLD,PortalKind.UNSTABLE)){
            var p=ready(kind);
            assertEquals(WAIT,view(INTACT).retirement(p));
            assertTrue(p.beginClosingIfEmpty());
            assertEquals(REMOVE_PAIR,view(INTACT).retirement(reload(p)));
            assertEquals(REMOVE_LOWER,view(LOWER_ONLY).retirement(reload(p)));
            var resumed=reload(p);
            assertEquals(FINISH,view(CLEAR).retirement(resumed));
            resumed.entranceRemoved();
            for(var state:EntranceInspection.State.values())assertEquals(WAIT,view(state).retirement(reload(resumed)));
        }
    }
    @Test void unloadedOrConflictingEvidenceLeavesTheDoorAndLedgerUntouched(){
        var p=ready(PortalKind.GOLD);assertTrue(p.beginClosingIfEmpty());
        for(var state:List.of(UNLOADED,MISMATCH,NO_RIFT,WRONG_TARGET))
            assertEquals(WAIT,view(state).retirement(p));
        assertEquals(PortalRecord.Phase.CLOSING,p.phase());
        var regular=ready(PortalKind.EXPLORATION);
        assertFalse(regular.beginClosingIfEmpty());
        for(var state:EntranceInspection.State.values())assertEquals(WAIT,view(state).retirement(regular));
    }
    @Test void offlineDeadAndLivingVisitorsDoNotCloseTheEntrance(){
        var p=ready(PortalKind.UNSTABLE);
        p.bindReturnAnchor(b,site);p.visits().entryIntent(b);
        assertFalse(p.beginClosingIfEmpty());
        p.entered(b);p.visits().disconnected(b);p=reload(p);
        assertFalse(p.beginClosingIfEmpty());
        p.visits().died(b);p=reload(p);
        assertFalse(p.beginClosingIfEmpty());
        p.livingVisit(b,true);p.visits().confirmedSafeExit(b);
        assertFalse(reload(p).beginClosingIfEmpty());
        p.livingVisit(b,false);
        assertTrue(p.beginClosingIfEmpty());
        p.visits().entryIntent(a);
        assertEquals(WAIT,view(INTACT).retirement(p));
        assertEquals(WAIT,view(CLEAR).retirement(p));
    }
    @Test void livingSpaceDepartureNeverTagsEveryIncompleteGate(){
        var room=ready(PortalKind.GOLD);room.entered(a);
        var second=new PortalRecord(UUID.randomUUID(),PortalKind.EXPLORATION,3,site,72);
        second.reserve("test:other",new PortalRecord.Destination("dimdoors:dungeon_pockets",13,
                new BlockBounds(90,0,90,128,32,128),new PortalRecord.Site("dimdoors:dungeon_pockets",99,5,99)));
        second.generationStarted();second.generationComplete();
        second.bindReturnAnchor(a,site);second.visits().entryIntent(a);
        var both=List.of(room,second);
        assertSame(room,TravelEvents.livingOrigin(both,a,null));
        assertNull(TravelEvents.livingOrigin(both,a,second.destination().arrival()));
        second.entered(a);
        assertNull(TravelEvents.livingOrigin(both,a,null));
        assertSame(second,TravelEvents.livingOrigin(both,a,second.destination().arrival()));
        assertSame(room,TravelEvents.livingOrigin(both,a,room.destination().arrival()));
        assertNull(TravelEvents.livingOrigin(both,b,room.destination().arrival()));
        assertNull(TravelEvents.livingOrigin(both,a,site));
        room.visits().confirmedSafeExit(a);
        assertNull(TravelEvents.livingOrigin(both,a,room.destination().arrival()));
    }
    @Test void diversionBeforeGenerationOnlyClosesAnUnstableDoorAfterSafeReturn(){
        var p=new PortalRecord(UUID.randomUUID(),PortalKind.UNSTABLE,0,site,7);
        p.visits().entryIntent(a);p.visits().confirmedSafeExit(a);
        assertFalse(p.beginClosingIfEmpty());
        p.visits().entered(a);assertFalse(p.beginClosingIfEmpty());
        p.visits().confirmedSafeExit(a);assertTrue(p.beginClosingIfEmpty());
        assertEquals(REMOVE_LOWER,view(LOWER_ONLY).retirement(reload(p)));
    }
}
