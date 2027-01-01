package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RewardInboxTest {
    final RewardInbox inbox=new RewardInbox();
    final UUID a=new UUID(0,1),b=new UUID(0,2);
    List<String> at(UUID user,int now){
        return inbox.drain(user,now,true,k->true);
    }

    @Test void differentRoutesAndLoginMakeOneBatchWithoutExtendingWindow(){
        inbox.queue(a,4,"master");
        inbox.queue(a,4,"master");
        inbox.queue(a,16,"works");
        inbox.queue(a,27,"master");
        assertTrue(inbox.drain(a,27,true,k->{throw new AssertionError("early ledger read");}).isEmpty());
        assertEquals(List.of("master","works"),at(a,28));
        inbox.queue(a,55,"master");
        assertFalse(inbox.waiting(a));
        assertTrue(at(a,99).isEmpty());
    }
    @Test void viewingOneReceiptNeverDismissesAnotherNodeOrAnotherPlayer(){
        for(var player:List.of(a,b))for(String key:List.of("works","craft"))inbox.queue(player,0,key);
        inbox.seen(a,"craft");
        assertTrue(inbox.known(a,"craft"));
        assertFalse(inbox.known(b,"craft"));
        assertFalse(inbox.known(a,"works"));
        assertEquals(List.of("works"),at(a,24));
        assertEquals(List.of("works","craft"),at(b,24));
    }
    @Test void directViewBeforeEventSuppressesLaterEcho(){
        inbox.seen(a,"master");
        inbox.queue(a,1,"master");
        assertFalse(inbox.waiting(a));
        inbox.locked(a,"master");
        inbox.queue(a,8,"master");
        assertEquals(List.of("master"),at(a,32));
    }
    @Test void menuWaitsForCollectionAndClosesWithDeadline(){
        inbox.queue(a,0,"field");
        assertTrue(inbox.drain(a,199,false,k->{throw new AssertionError();}).isEmpty());
        assertEquals(List.of("field"),inbox.drain(a,200,false,k->true));
        inbox.queue(b,2,"craft");
        assertTrue(inbox.drain(b,50,false,k->true).isEmpty());
        assertEquals(List.of("craft"),at(b,51));
    }
    @Test void freshReadRulesOutPaymentRevocationInvalidityAndDisabledNodes(){
        var data=new net.minecraft.nbt.CompoundTag();
        var ledger=new net.minecraft.nbt.CompoundTag();
        ledger.putString("master","materials");
        ledger.putString("works","pending_gear");
        data.put(Claims.KEY,ledger);
        var saved=data.copy();
        for(String key:List.of("craft","field","master","works","removed"))inbox.queue(a,0,key);
        var left=inbox.drain(a,50,true,key->{
            if(key.equals("removed"))return false;
            var n=new Catalog.Node(key,key,List.of(List.of("done")),null,null);
            return Claims.status(data,n,id->!key.equals("craft"))==Claims.Status.READY;
        });
        assertEquals(List.of("field"),left);
        assertEquals(saved,data);
        inbox.queue(a,80,"craft");
        assertEquals(List.of("craft"),at(a,104));
    }
    @Test void logoutAndReloadForgetBothReadAndPendingHints(){
        inbox.seen(a,"field");inbox.queue(a,0,"master");inbox.queue(b,0,"master");
        inbox.leave(a);
        assertFalse(inbox.waiting(a));
        inbox.queue(a,10,"field");
        assertEquals(List.of("field"),at(a,34));
        assertTrue(inbox.waiting(b));
        inbox.reset();
        assertFalse(inbox.waiting(b));
        inbox.queue(a,50,"field");
        assertEquals(List.of("field"),at(a,74));
    }
    @Test void tickWrapDoesNotBlockReminder(){
        int start=Integer.MAX_VALUE-3;
        inbox.queue(a,start,"field");
        assertTrue(at(a,start+23).isEmpty());
        assertEquals(List.of("field"),at(a,start+24));
    }
    @Test void noPollingOutsidePendingWindow(){
        inbox.queue(a,1,"works");inbox.locked(a,"works");
        assertFalse(inbox.waiting(a));
        for(int i=0;i<200;i++)assertTrue(inbox.drain(a,i,true,k->{throw new AssertionError();}).isEmpty());
    }
}
