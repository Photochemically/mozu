package dev.expedition.bridge.content.wda;

import net.minecraft.nbt.*;
import java.util.*;
import java.util.function.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.bridge.content.wda.ParcelTransfer.*;
import static dev.expedition.bridge.content.wda.ParcelTransfer.Outcome.*;
import static dev.expedition.bridge.content.wda.PersonalParcelTest.*;
import static dev.expedition.bridge.content.wda.BuildingPoolTest.restart;
import static dev.expedition.bridge.content.wda.ExteriorRecovery.*;

class ParcelTransferTest {
    static final UUID OTHER=UUID.randomUUID();
    static class Actor {
        final UUID id;
        final CompoundTag data=new CompoundTag();
        final List<CompoundTag> inventory=new ArrayList<>(Collections.nCopies(36,null));
        boolean online=true;
        BiConsumer<Integer,CompoundTag> write=inventory::set;
        Function<CompoundTag,CompoundTag> restore=CompoundTag::copy;
        Actor(UUID id){this.id=id;}
        Bag<CompoundTag> bag(){
            return new Bag<>(id,data,inventory,Objects::isNull,restore,CompoundTag::copy,write,()->online);
        }
    }
    static ExteriorLedger.Entry make(ExteriorLedger l,UUID owner){
        var e=held(l,ExteriorLedger.Mode.SETTLE);
        var content=new ListTag();
        for(int i=0;i<2;i++){
            var tag=payload().getCompound(0);tag.putByte("Count",(byte)1);
            tag.getCompound("tag").putInt("part",i);content.add(tag);
        }
        e.sources.delivered(e.mode,1,0);
        l.finish(e,36,0,PersonalParcel.reserve(owner,ROOT,content,2,72));
        return e;
    }
    @Test void twoOwnersCannotRedirectAwardsEvenIfBothKnowLabels(){
        var a=new Actor(OWNER);var b=new Actor(OTHER);
        var left=new ExteriorLedger();var right=new ExteriorLedger();
        var x=make(left,a.id);var y=make(right,b.id);
        assertEquals(DENIED,collect(left,x,b.bag()));assertEquals(DENIED,collect(right,y,a.bag()));
        assertEquals(DENIED,collect(right,x,a.bag()));
        assertTrue(a.data.isEmpty() && b.data.isEmpty());
        assertEquals(PAID,collect(left,x,a.bag()));
        assertEquals(0,stamp(b.data,x.ticket));assertEquals(2,stamp(a.data,x.ticket));
        assertEquals(PAID,collect(right,y,b.bag()));
        assertEquals(0,stamp(a.data,y.ticket));assertEquals(2,stamp(b.data,y.ticket));
        assertEquals(CLOSED,collect(left,x,a.bag()));assertEquals(DENIED,collect(right,y,a.bag()));
        assertEquals(a.inventory,b.inventory);
        assertEquals(34,Collections.frequency(a.inventory,null));
    }
    @Test void fullAndOneFreeDoNotWriteAnythingAndSuccessfulReceiptSurvivesReload(){
        var a=new Actor(OWNER);var l=new ExteriorLedger();var e=make(l,a.id);
        var filler=new CompoundTag();filler.putString("existing","owned");
        Collections.fill(a.inventory,filler);
        assertEquals(FULL,collect(l,e,a.bag()));
        a.inventory.set(35,null);assertEquals(FULL,collect(l,e,a.bag()));
        assertTrue(a.data.isEmpty());assertNull(a.inventory.get(35));
        a.inventory.set(3,null);
        var expected=e.parcel.contents(a.id);var old=restart(l);
        assertEquals(PAID,collect(l,e,a.bag()));
        assertEquals(expected.get(0),a.inventory.get(3));assertEquals(expected.get(1),a.inventory.get(35));
        assertEquals(34,Collections.frequency(a.inventory,filler));
        var saved=restart(l);
        assertEquals(CLOSED,collect(saved,saved.get(e.site.key()),a.bag()));
        var stale=old.get(e.site.key());
        assertEquals(STAMPED,collect(old,stale,a.bag()));
        assertTrue(reconcile(a.data,stale,a.id));
        assertEquals(CLOSED,collect(old,stale,a.bag()));
        assertEquals(34,Collections.frequency(a.inventory,filler));
    }
    @Test void preflightFailuresAreNotCharges(){
        var a=new Actor(OWNER);var l=new ExteriorLedger();var e=make(l,a.id);
        a.online=false;assertEquals(OFFLINE,collect(l,e,a.bag()));
        a.online=true;a.restore=tag->new CompoundTag();
        assertEquals(INVALID,collect(l,e,a.bag()));
        a.restore=tag->{throw new IllegalArgumentException();};
        assertEquals(INVALID,collect(l,e,a.bag()));
        assertEquals(PersonalParcel.Status.READY,e.parcel.status());
        assertTrue(a.data.isEmpty());
        a.restore=CompoundTag::copy;assertEquals(PAID,collect(l,e,a.bag()));
    }
    @Test void disconnectAndLostWritesKeepTheFullReservationAndNeverReplay(){
        for(int step=0;step<3;step++){
            var a=new Actor(OWNER);var l=new ExteriorLedger();var e=make(l,a.id);int initial=e.headroom();
            final int mode=step;
            a.write=(index,tag)->{
                if(mode!=2)a.inventory.set(index,tag);
                if(mode==0)a.online=false;
                if(mode==1)throw new IllegalStateException();
            };
            assertEquals(UNCERTAIN,collect(l,e,a.bag()));
            assertEquals(1,stamp(a.data,e.ticket));assertEquals(initial,e.headroom());
            a.online=true;var later=restart(l);
            assertEquals(CLOSED,collect(later,later.get(e.site.key()),a.bag()));
            assertFalse(reconcile(a.data,e,a.id));assertNull(a.inventory.get(1));
        }
    }
    @Test void nestedCallbacksCannotConsumeAnotherTicketForSameOwner(){
        var a=new Actor(OWNER);var l=new ExteriorLedger();var e=make(l,a.id);
        var other=new ExteriorLedger();var second=make(other,a.id);
        a.write=(i,tag)->{
            assertEquals(BUSY,collect(other,second,a.bag()));
            assertEquals(CLOSED,collect(l,e,a.bag()));
            a.inventory.set(i,tag);
        };
        assertEquals(PAID,collect(l,e,a.bag()));
        a.write=a.inventory::set;assertEquals(PAID,collect(other,second,a.bag()));
        assertEquals(32,Collections.frequency(a.inventory,null));
    }
    @Test void changedSlotDuringClaimIsNotOverwritten(){
        var a=new Actor(OWNER);var l=new ExteriorLedger();var e=make(l,a.id);
        var added=new CompoundTag();added.putInt("keep",1);
        a.write=(i,tag)->{a.inventory.set(i,tag);a.inventory.set(1,added);};
        assertEquals(UNCERTAIN,collect(l,e,a.bag()));assertSame(added,a.inventory.get(1));
    }
}
