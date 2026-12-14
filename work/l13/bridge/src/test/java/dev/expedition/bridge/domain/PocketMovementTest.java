package dev.expedition.bridge.domain;

import dev.expedition.bridge.diagnostics.StateAuditSnapshot;
import dev.expedition.bridge.storage.PortalNbt;
import org.junit.jupiter.api.Test;
import java.util.*;
import static dev.expedition.bridge.domain.PocketMovement.Signal.*;
import static dev.expedition.bridge.domain.SpecialFamilyLedger.*;
import static dev.expedition.bridge.domain.SpecialFamilyLedger.Result.*;
import static dev.expedition.bridge.domain.SpecialMobCompat.*;
import static org.junit.jupiter.api.Assertions.*;

class PocketMovementTest {
    private static final BlockBounds B=new BlockBounds(-30,-5,-8,20,27,28);
    private static PortalRecord instance(int pocket) {
        var p=new PortalRecord(UUID.randomUUID(),PortalKind.EXPLORATION,4,
                new PortalRecord.Site("minecraft:overworld",1,70,2),42);
        p.reserve("camp",new PortalRecord.Destination("dimdoors:dungeon",pocket,B,
                new PortalRecord.Site("dimdoors:dungeon",1,2,3)));
        p.generationStarted();
        return p;
    }

    @Test void sameCoordinatesDoNotProveOwnership() {
        var p=instance(4);
        assertFalse(PocketMovement.matches(p,p.id(),4,"dimdoors:dungeon"));
        p.generationComplete();
        assertTrue(PocketMovement.matches(p,p.id(),4,"dimdoors:dungeon"));
        assertFalse(PocketMovement.matches(p,p.id(),5,"dimdoors:dungeon"));
        assertFalse(PocketMovement.matches(p,instance(4).id(),4,"dimdoors:dungeon"));
        assertFalse(PocketMovement.matches(p,p.id(),4,"minecraft:overworld"));
        assertFalse(PocketMovement.matches(null,p.id(),4,"dimdoors:dungeon"));
    }

    @Test void smashRequiresAnActiveParticipantAndDoesNotRebindThem() {
        var p=instance(7);
        p.generationComplete();
        var a=UUID.randomUUID();
        var b=UUID.randomUUID();
        p.entered(a);
        assertFalse(PocketMovement.active(p,a));
        p.bindReturnAnchor(a,p.entrance());
        assertTrue(PocketMovement.active(p,a));
        assertFalse(PocketMovement.active(p,b));
        p.livingVisit(a,true);
        assertFalse(PocketMovement.active(p,a));
        p.livingVisit(a,false);
        p.visits().disconnected(a);
        assertFalse(PocketMovement.active(p,a));
        assertEquals(p.entrance(),p.returnAnchor(a));
    }

    @Test void inclusiveCellsContainExclusiveBoxesButNeverOverhangsOrInvalidNumbers() {
        assertTrue(PocketMovement.contains(B,-30,-5,-8,21,28,29));
        assertFalse(PocketMovement.contains(B,-30.01,1,0,-29,3,1));
        assertFalse(PocketMovement.contains(B,0,27,0,1,28.01,1));
        assertFalse(PocketMovement.contains(B,0,0,28.9,1,1,29.1));
        assertFalse(PocketMovement.contains(B,0,2,0,1,1,1));
        assertFalse(PocketMovement.contains(B,Double.NaN,0,0,1,2,1));
        assertFalse(PocketMovement.request(B,21,1,0));
        assertFalse(PocketMovement.request(B,0,-5,0));
        assertFalse(PocketMovement.request(B,0,1,Double.POSITIVE_INFINITY));
        assertTrue(PocketMovement.request(B,-29.9,-4,28.99));
    }

    @Test void entireFootprintNeedsSupportAndFullHeadroomAfterMorph() {
        var cells=PocketMovement.corridor(B,-1.25,5,0.15,0.25,9.2,0.85);
        assertEquals(new BlockBounds(-2,4,0,0,9,0),cells);
        assertTrue(PocketMovement.clear(cells,(x,y,z,floor)->floor==(y==4)));
        assertFalse(PocketMovement.clear(cells,(x,y,z,floor)->!floor || x!=-2),"void under left edge");
        assertFalse(PocketMovement.clear(cells,(x,y,z,floor)->y<8),"low ceiling after morph");
        assertNull(PocketMovement.corridor(B,0,-5,0,1,-2,1),"support outside the pocket");
        assertNull(PocketMovement.corridor(B,0,24,0,1,28.1,1),"full height exceeds roof");
    }

    @Test void smashChecksEveryBlockAlongTheFallIncludingDevicesAndRoof() {
        var cells=PocketMovement.corridor(B,1.7,4,0.2,2.3,19.7,0.8);
        assertEquals(new BlockBounds(1,3,0,2,19,0),cells);
        for(int blocked=3;blocked<=19;blocked++) {
            int y=blocked;
            assertFalse(PocketMovement.clear(cells,(x,h,z,floor)->x!=2 || h!=y));
        }
        assertTrue(PocketMovement.clear(cells,(x,y,z,floor)->true));
    }

    @Test void normalSmashStaysPossibleButExtraDropAndInvalidOffsetsFail() {
        assertTrue(PocketMovement.smash(-7,13.9,7));
        assertTrue(PocketMovement.smash(0,7.1,2));
        assertFalse(PocketMovement.smash(7.1,13,0));
        assertFalse(PocketMovement.smash(1,14.5,1));
        assertFalse(PocketMovement.smash(0,-4,0));
        assertFalse(PocketMovement.smash(Double.NaN,10,1));
    }

    @Test void eightAttemptsPerParentAdmitAtMostFourAndNeverShareSlots() {
        var p=instance(9);
        var a=p.specialFamilies().forRoot(UUID.randomUUID(),MUTANT_ENDERMAN);
        var b=p.specialFamilies().forRoot(UUID.randomUUID(),MUTANT_ENDERMAN);
        for(var f:List.of(a,b)) {
            for(int i=0;i<8;i++)assertEquals(i<4?ADMITTED:CAP,f.attempt(()->Addition.accepted(UUID.randomUUID())));
            assertEquals(4,f.members().size());
            assertEquals(4,f.outcomes().get(CAP));
        }
        var first=a.members().get(0);
        assertTrue(a.ownsClone(first));
        assertFalse(b.ownsClone(first));
        assertFalse(b.release(first));
        assertTrue(a.release(first));
        assertFalse(a.release(first));
        for(var cause:List.of(REJECTED,UNSAFE))assertEquals(cause,a.attempt(()->Addition.failed(cause)));
        assertEquals(ADMITTED,a.attempt(()->Addition.accepted(UUID.randomUUID())));
        assertEquals(CAP,b.attempt(()->fail("must not touch native list")));
    }

    @Test void boundClonesAreNotDurableButAuditHistorySurvives() {
        var p=instance(3);
        p.generationComplete();
        var id=UUID.randomUUID();
        var f=p.specialFamilies().forRoot(id,MUTANT_ENDERMAN);
        var clone=UUID.randomUUID();
        f.attempt(()->Addition.accepted(clone));
        var tag=PortalNbt.write(p);
        assertTrue(f.ownsClone(clone),"taking a save must not release a live slot");
        assertTrue(f.savedMembers().isEmpty());
        var restored=PortalNbt.read(tag).specialFamilies().all().get(id);
        assertTrue(restored.members().isEmpty());
        assertEquals(1,restored.outcomes().get(ADMITTED));
        var legacy=new SpecialFamilyLedger();
        legacy.restore(id,MUTANT_ENDERMAN,List.of(clone),Map.of(ADMITTED,1));
        assertTrue(legacy.all().get(id).members().isEmpty());
        assertThrows(IllegalArgumentException.class,()->new SpecialFamilyLedger().restore(
                id,MUTANT_ENDERMAN,List.of(clone,clone),Map.of(ADMITTED,2)));
    }

    @Test void spiritAndMovementCountersBelongToTheExportedPortalOnly() {
        var p=instance(3);
        var other=instance(4);
        p.movement().record(VANISH_KEPT);
        p.movement().record(BURN_KEPT);
        other.movement().record(ROOT_DENIED);
        other.movement().record(SMASH_MOVED);
        var rows=StateAuditSnapshot.capture(List.of(p,other),List.of()).getAsJsonArray("portals");
        for(var element:rows) {
            var row=element.getAsJsonObject();
            var window=row.getAsJsonObject("specialMobWindow");
            boolean spirit=p.id().toString().equals(row.get("id").getAsString());
            assertEquals(spirit?1:0,window.get("BURN_KEPT").getAsLong());
            assertEquals(spirit?1:0,window.get("VANISH_KEPT").getAsLong());
            assertEquals(spirit?0:1,window.get("ROOT_DENIED").getAsLong());
            assertEquals(spirit?0:1,window.get("SMASH_MOVED").getAsLong());
            assertEquals(0,window.get("CLONE_MOVED").getAsLong());
        }
    }
}
