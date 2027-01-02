package dev.expedition.exchange;

import java.util.*;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.JourneyBook.*;
import static dev.expedition.exchange.TravelRecord.Focus;

class JourneySlipTest {
    final UUID owner=UUID.randomUUID();
    final Stock shown=new Stock(4,1,2);
    final CompoundTag root=new CompoundTag();
    final TravelFrame frame=new TravelFrame.Reader().frame();
    JourneyBook begin(){
        var book=JourneyBook.start(owner,Mode.DIVE,true,HaulPlanTest.snap(Map.of()));
        root.put(LIVE,book.write());
        assertTrue(TravelRecord.begin(root,book,Focus.SITES,frame));
        return book;
    }
    void finish(JourneyBook book){
        assertTrue(close(root,owner,book.key(),book.start()));
        assertTrue(TravelRecord.finish(root,book,frame));
    }
    @Test void bothQuotedCommandsRoundTripAndRejectUnboundedOrNoncanonicalRequests(){
        var tree=new CommandDispatcher<CommandSourceStack>();
        tree.register(DepartureDesk.commands());
        var key=UUID.randomUUID();
        for(boolean back:new boolean[]{true,false}){
            var slip=new JourneySlip(key,back,new Stock(LIMIT,LIMIT,LIMIT));
            var parsed=tree.parse("trip catchup "+slip.code(),(CommandSourceStack)null);
            assertFalse(parsed.getReader().canRead());
            assertNotNull(parsed.getContext().getCommand());
            assertEquals(slip,JourneySlip.parse(slip.code()));
        }
        for(String raw:List.of("","x","bad_"+key+"_1_1_1","back_"+key+"_01_1_1","out_"+key+"_0_0_0",
            "out_"+key+"_1_1_1_","out_"+key+"_-1_1_1","out_"+key+"_1_1_2625","x".repeat(58)))
            assertThrows(IllegalArgumentException.class,()->JourneySlip.parse(raw));
    }
    @Test void aLiveButtonExpiresEvenWhenItsOwnTripCloses(){
        var trip=begin();
        var out=new JourneySlip(trip.key(),false,shown);
        var back=new JourneySlip(trip.key(),true,shown);
        assertEquals(Focus.SITES,out.resolve(root,owner).focus());
        assertThrows(IllegalArgumentException.class,()->back.resolve(root,owner));
        assertThrows(IllegalArgumentException.class,()->out.resolve(root,UUID.randomUUID()));
        finish(trip);
        assertThrows(IllegalArgumentException.class,()->out.resolve(root,owner));
        assertEquals(trip.key(),back.resolve(root.copy(),owner).trip().key());
        var next=begin();
        assertThrows(IllegalArgumentException.class,()->back.resolve(root,owner));
        finish(next);
        assertThrows(IllegalArgumentException.class,()->back.resolve(root,owner));
    }
    @Test void closedReceiptMustStillHaveTheSameOwnerFocusAndMatchingNotesWhenOpening(){
        var trip=begin();
        finish(trip);
        var back=new JourneySlip(trip.key(),true,shown);
        var intent=new ResupplyIntent(owner,null,Mode.DIVE,true,Focus.SITES,false,shown,back);
        assertDoesNotThrow(()->intent.check(root.copy(),owner));
        assertThrows(IllegalArgumentException.class,()->intent.check(root,UUID.randomUUID()));
        var other=root.copy();
        other.getCompound(TravelRecord.RETURNED).putString("Aim",Focus.ALL.key());
        assertThrows(IllegalArgumentException.class,()->intent.check(other,owner));
        other.remove(TravelRecord.RETURNED);
        assertThrows(IllegalArgumentException.class,()->intent.check(other,owner));
        var next=begin();
        assertThrows(IllegalArgumentException.class,()->intent.check(root,owner));
        finish(next);
        assertThrows(IllegalArgumentException.class,()->intent.check(root,owner));
    }
    @Test void quantityIsBoundByShownThenConfirmedThenOpeningDeficit(){
        var trip=begin();
        var out=new JourneySlip(trip.key(),false,shown);
        var armed=out.limit(new Stock(2,2,0));
        var intent=new ResupplyIntent(owner,trip.key(),Mode.DIVE,true,Focus.SITES,false,armed,out);
        assertDoesNotThrow(()->intent.check(root,owner));
        assertEquals(new Stock(2,1,0),armed);
        assertEquals(new Stock(1,0,0),intent.limit(new Stock(1,0,2)));
        assertThrows(IllegalArgumentException.class,()->new ResupplyIntent(owner,trip.key(),Mode.DIVE,true,Focus.SITES,true,armed,out));
        assertThrows(IllegalArgumentException.class,()->new ResupplyIntent(owner,trip.key(),Mode.DIVE,true,Focus.SITES,false,new Stock(4,2,1),out));
        assertThrows(IllegalArgumentException.class,()->new ResupplyIntent(owner,null,Mode.DIVE,true,Focus.SITES,false,armed,out));
    }
    @Test void twoOpenersGetIndependentOneShotPermissions(){
        var q=new RefillRequests();
        var other=UUID.randomUUID();
        var a=new JourneySlip(begin().key(),false,shown);
        var b=new JourneySlip(UUID.randomUUID(),true,new Stock(1,0,0));
        q.arm(owner,Mode.DIVE,true,10,90,new ResupplyIntent(owner,a.key(),Mode.DIVE,true,Focus.SITES,false,shown,a));
        q.arm(other,Mode.MINE,false,11,90,new ResupplyIntent(other,null,Mode.MINE,false,Focus.ALL,false,b.shown(),b));
        var click=new RefillRequests.Click("minecraft:overworld",123,10);
        q.click(owner,12,click);
        assertNull(q.opened(other,12,click.dimension(),10));
        assertEquals(click,q.opened(owner,12,click.dimension(),10));
        assertEquals(a,q.claim(owner,12).intent().slip());
        assertNull(q.claim(owner,13));
        q.click(other,13,click);
        assertEquals(click,q.opened(other,13,click.dimension(),10));
        assertEquals(b,q.claim(other,14).intent().slip());
    }
}