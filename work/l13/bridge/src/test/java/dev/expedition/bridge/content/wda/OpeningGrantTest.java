package dev.expedition.bridge.content.wda;

import org.junit.jupiter.api.Test;
import net.minecraft.nbt.CompoundTag;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.bridge.content.wda.ExteriorLedger.*;
import static dev.expedition.bridge.content.wda.ExteriorCompatTest.*;
import static dev.expedition.bridge.content.wda.BuildingPoolTest.restart;
import static dev.expedition.bridge.content.wda.OpeningGrant.*;
import static dev.expedition.bridge.content.wda.OpeningGrant.State.*;

class OpeningGrantTest {
    static final String IRON="minecraft:iron_ingot";
    static Offer iron(String id,int qty,int delay){return Offer.of(RoomOrigin.ROOT,"test:"+id,IRON,To.PLAYER,qty,delay);}
    static Entry begin(ExteriorLedger l,Mode mode){
        var e=ExteriorCompatTest.start(l,mode).entries.get(0);
        open(l,e,true,List.of());
        l.completeMenu(e,LateEvidence.empty(LateEvidence.Status.CLEAN));return e;
    }
    @Test void denyUnpricedOrSpecialItemsAndBadRequestSizes(){
        for(var item:List.of("minecraft:nether_star","minecraft:air","immersiveengineering:blueprint","other:iron_ingot"))
            assertThrows(IllegalArgumentException.class,()->Offer.of(RoomOrigin.ROOT,"test:one",item,To.BOX,1,1));
        for(var n:List.of(0,-1,65))assertThrows(IllegalArgumentException.class,()->iron("one",n,0));
        for(var n:List.of(-1,201))assertThrows(IllegalArgumentException.class,()->iron("one",1,n));
        assertThrows(IllegalArgumentException.class,()->iron("bad key",1,1));
        var fabric=Offer.of(dev.expedition.bridge.domain.EngineerLoot.ROOT,"test:new","immersiveengineering:hemp_fabric",To.BOX,4,1);
        assertFalse(fabric.fits(RoomOrigin.ROOT));
        assertEquals(72,fabric.price());
    }
    @Test void registeredAndUnobservedAndAutomationCannotSpend(){
        var l=new ExteriorLedger();var pool=ExteriorCompatTest.start(l,Mode.SETTLE);
        var a=pool.entries.get(0);var b=pool.entries.get(1);
        assertNull(l.enqueue(a,iron("a",1,1)));
        open(l,a,false,List.of());assertNull(l.enqueue(a,iron("a",1,1)));
        open(l,b,true,List.of());assertNull(l.enqueue(b,iron("b",1,1)));
        l.completeMenu(b,LateEvidence.empty(LateEvidence.Status.UNBOUND));
        assertNull(l.enqueue(b,iron("b",1,1)));
    }
    @Test void oneSourceOnceEvenAfterRestart(){
        var l=new ExteriorLedger();var e=begin(l,Mode.SETTLE);
        var order=iron("direct",2,0);var g=l.enqueue(e,order);
        assertNull(l.enqueue(e,iron("direct",64,2)));
        var w=l.start(e,g);
        assertThrows(IllegalStateException.class,()->l.start(e,g));
        assertEquals(PAID,l.end(e,w,2).state());
        assertThrows(IllegalStateException.class,()->l.end(e,w,2));
        var loaded=restart(l);var row=loaded.get(e.site.key());
        assertNull(loaded.enqueue(row,order));assertEquals(288,row.extraDebit());
        assertEquals(288,row.report().getAsJsonArray("deliveries").get(0).getAsJsonObject().get("debit36").getAsInt());
    }
    @Test void firstHoldThenActualCreditAndNoRestockingOnFull(){
        var l=new ExteriorLedger();var e=begin(l,Mode.SETTLE);
        var w=l.start(e,l.enqueue(e,iron("box",12,4)));assertEquals(1728,e.extraDebit());
        var partial=l.end(e,w,2);assertEquals(PARTIAL,partial.state());assertEquals(288,e.extraDebit());
        var other=l.start(e,l.enqueue(e,iron("more",7,3)));
        assertEquals(FULL,l.end(e,other,0).state());
        assertEquals(288,restart(l).get(e.site.key()).extraDebit());
    }
    @Test void twoRoundsShareAnAllowanceWithMenuAndAdjacentChest(){
        var l=new ExteriorLedger();var p=ExteriorCompatTest.start(l,Mode.SETTLE);var a=p.entries.get(0);var b=p.entries.get(1);
        open(l,a,true,List.of());l.completeMenu(a,add(3,a.headroom()));
        var later=l.enqueue(a,iron("delay",32,200));
        open(l,b,true,List.of());l.completeMenu(b,add(64,b.headroom()));
        var w=l.start(a,later);
        assertEquals((p.limits.cap36()-b.extraDebit()-432)/144,w.permitted(a.mode));
        l.end(a,w,w.permitted(a.mode));assertTrue(a.extraDebit()+b.extraDebit()<=p.limits.cap36());
        assertEquals(CAPPED,l.start(a,l.enqueue(a,iron("no",1,4))).state());
        assertTrue(restart(l).get(a.site.key()).headroom()<144);
    }
    @Test void surveyShowsFullOriginalAndOnlyBooksWholeAffordableUnits(){
        var l=new ExteriorLedger();var e=begin(l,Mode.SURVEY);
        var w=l.start(e,l.enqueue(e,iron("survey",64,1)));
        assertEquals(64,w.permitted(e.mode));assertEquals(PAID,l.end(e,w,64).state());
        assertEquals(19*144,restart(l).get(e.site.key()).extraDebit());
    }
    @Test void noReplayOfMissingPlayerOrInterruptedWrites(){
        var l=new ExteriorLedger();var e=begin(l,Mode.SETTLE);
        var a=l.enqueue(e,iron("quit",1,2));l.stop(e,a,DETACHED);
        l.enqueue(e,iron("delayed",2,50));l.start(e,l.enqueue(e,iron("partial",5,0)));
        var row=restart(restart(l)).get(e.site.key());
        assertEquals(List.of(DETACHED,STOPPED,UNCERTAIN),row.deliveries.values().stream().map(OpeningGrant::state).toList());
        assertEquals(720,row.extraDebit());
        for(var g:row.deliveries.values())assertThrows(IllegalStateException.class,()->g.start(row.mode,144));
    }
    @Test void writesOnlyMatchingOrEmptySlotsAndDoesNotOverflow(){
        for(int n:List.of(27,36)){
            int[] counts=new int[n];Arrays.fill(counts,-1);
            counts[0]=0;counts[n-1]=59;
            int paid=SupplyWriter.insert(n,64,9,i->counts[i]==0?0:counts[i]<0?-1:64-counts[i],(i,room,take)->{
                assertEquals(64-counts[i],room);counts[i]+=take;return take;
            });
            assertEquals(9,paid);assertEquals(64,counts[n-1]);assertEquals(4,counts[0]);assertEquals(-1,counts[1]);
        }
        assertEquals(0,SupplyWriter.insert(27,64,1,i->-1,(i,r,n)->fail("full")));
        assertEquals(3,SupplyWriter.insert(36,64,11,i->i==20?3:-1,(i,r,n)->n));
        assertThrows(IllegalStateException.class,()->SupplyWriter.insert(36,64,8,i->0,(i,r,n)->n+1));
        assertThrows(IllegalArgumentException.class,()->SupplyWriter.insert(41,64,8,i->0,(i,r,n)->n));
    }
    @Test void serverDelaySurvivesTickCounterWrap(){
        assertFalse(OpeningRewards.due(40,21,20));assertTrue(OpeningRewards.due(41,21,20));
        assertFalse(OpeningRewards.due(Integer.MIN_VALUE,Integer.MAX_VALUE-1,3));
        assertTrue(OpeningRewards.due(Integer.MIN_VALUE+1,Integer.MAX_VALUE-1,3));
    }
    @Test void reentrantWriteClaimsBeforeCallbackAndReleasesOnlyTheMissingUnits(){
        var l=new ExteriorLedger();var e=begin(l,Mode.SETTLE);
        var a=l.enqueue(e,iron("one",18,0));var b=l.enqueue(e,iron("two",10,1));
        var writing=l.start(e,a);assertEquals(205,e.headroom());
        var nested=l.start(e,b);assertEquals(1,nested.permitted(e.mode));l.end(e,nested,1);
        l.end(e,writing,4);assertEquals(720,e.extraDebit());
        assertEquals(2077,restart(l).get(e.site.key()).headroom());
    }
    @Test void forgedAmountsAndWrongOwnerFailBeforeIssuance(){
        var l=new ExteriorLedger();var e=begin(l,Mode.SETTLE);
        assertNull(l.enqueue(e,new Offer("test:spoof",IRON,To.PLAYER,1,0,1)));
        var delayed=l.enqueue(e,iron("live",3,40));
        var fake=OpeningGrant.waitFor(delayed.offer());
        assertThrows(IllegalStateException.class,()->l.start(e,fake));
        var bad=delayed.save();bad.putIntArray("Values",new int[]{3,40,144,0,1});
        assertThrows(IllegalArgumentException.class,()->OpeningGrant.load(bad));
    }
    @Test void forgeRouteAndMixedReceiptsStaySeparate(){
        var l=new ExteriorLedger();var pool=ExteriorCompatTest.start(l,Mode.SETTLE);
        var a=pool.entries.get(0);var b=pool.entries.get(1);
        open(l,a,true,List.of());a.forgeScreen=true;
        l.completeMenu(a,new LateEvidence(LateEvidence.Status.MIXED,1,1,0,144,0));
        assertNull(l.enqueue(a,iron("gift",1,1)));
        open(l,b,false,List.of());
        var loaded=restart(l);
        assertTrue(loaded.get(a.site.key()).report().get("forgeScreen").getAsBoolean());
        assertFalse(loaded.get(b.site.key()).report().has("forgeScreen"));
        b.forgeScreen=true;assertThrows(IllegalArgumentException.class,()->restart(l));
    }
    @Test void independentContainerCoversLateAndDirectPaymentsExactlyOnce(){
        var l=new ExteriorLedger();var e=l.arm(crate(7).site(),Mode.SETTLE);
        var plan=dev.expedition.bridge.domain.ExteriorBudget.plan(e.site.rule(),List.of());
        assertTrue(l.hold(e.site,e.ticket,plan,true));l.finish(e,0);
        assertTrue(l.beginMenu(e,true));l.completeMenu(e,add(4,e.headroom()));
        var o=Offer.of(e.site.table(),"test:supply","minecraft:torch",To.BOX,3,20);
        var w=l.start(e,l.enqueue(e,o));l.end(e,w,3);
        var delayed=l.start(e,l.enqueue(e,iron("late",12,40)));
        assertEquals(9,delayed.permitted(e.mode));l.end(e,delayed,9);
        var row=restart(l).get(e.site.key());assertEquals(1926,row.extraDebit());assertEquals(90,row.headroom());
    }
    @Test void randomizedInventoryWritesConserveOriginalAndArrivals(){
        Random rng=new Random(428807);
        for(int trial=0;trial<4096;trial++){
            int slots=trial%2==0?27:36;
            int[] counts=new int[slots];int capacity=0;
            for(int i=0;i<slots;i++){
                counts[i]=rng.nextInt(6)==0?rng.nextInt(65):-1;
                if(counts[i]>=0)capacity+=64-counts[i];
            }
            int[] before=counts.clone();int amount=1+rng.nextInt(64);
            int accepted=SupplyWriter.insert(slots,64,amount,i->counts[i]<0||counts[i]==64?-1:
                    counts[i]==0?0:64-counts[i],(i,r,n)->{counts[i]+=n;return n;});
            assertEquals(Math.min(amount,capacity),accepted);
            int delta=0;
            for(int i=0;i<slots;i++){
                if(before[i]<0)assertEquals(-1,counts[i]);
                assertTrue(counts[i]>=before[i] && counts[i]<=64);delta+=counts[i]-before[i];
            }
            assertEquals(accepted,delta);
        }
    }
    @Test void capOffersAndRejectTampering(){
        var l=new ExteriorLedger();var e=begin(l,Mode.SETTLE);
        for(int i=0;i<8;i++)assertNotNull(l.enqueue(e,iron("key"+i,1,1)));
        assertNull(l.enqueue(e,iron("extra",1,0)));
        for(int i=0;i<5;i++){
            var tag=l.save(new CompoundTag());var list=tag.getList("Entries",10).getCompound(0).getList("Deliveries",10);
            var n=list.getCompound(0);
            switch(i){
                case 0 -> n.putString("Key","test:key1");
                case 1 -> n.putIntArray("Values",new int[]{1,1,1,0,0});
                case 2 -> n.putIntArray("Values",new int[]{1,1,144,1,0});
                case 3 -> n.putString("State","PAID");
                default -> n.putInt("Version",2);
            }
            assertThrows(IllegalArgumentException.class,()->ExteriorLedger.load(tag));
        }
    }
}
