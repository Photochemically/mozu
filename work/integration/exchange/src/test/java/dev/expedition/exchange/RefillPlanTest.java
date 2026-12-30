package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.JourneyBook.Stock;
import static dev.expedition.exchange.RefillPlan.*;
import static dev.expedition.exchange.RefillPlan.Cell.*;
import static dev.expedition.exchange.RefillPlan.Kind.*;
import static dev.expedition.exchange.RefillPlan.Outcome.*;

class RefillPlanTest {
    final Cell torch=new Cell("minecraft:torch",DRY,8,64);
    final Cell lamp=new Cell("minecraft:lantern",WET,5,64);
    final Cell meal=new Cell("meal",MEAL,4,16);
    final Cell powder=new Cell("powder",POWDER,6,16);
    final Stock need=new Stock(6,2,3);
    static class Inventory implements Slots {
        final List<Cell> slots;
        final List<Integer> writes=new ArrayList<>();
        Inventory(List<Cell> initial){slots=new ArrayList<>(initial);}
        @Override public Cell read(int i){return slots.get(i);}
        @Override public void write(int i,Cell value){writes.add(i);slots.set(i,value);}
    }
    @Test void diveCannotTakeDryLightsAndAFullBagAcceptsOnlyWhatMerges(){
        var slots=List.of(torch,lamp,meal,powder,torch,meal.size(15),powder.size(16),BLOCKED,lamp.size(61));
        var plan=build(slots,4,need,true);
        assertEquals(new Stock(3,1,0),plan.moved);
        assertEquals(Map.of(lamp.id(),3,meal.id(),1),plan.withdrawals());
        var inv=new Inventory(slots);
        assertEquals(APPLIED,plan.apply(inv));
        assertEquals(List.of(1,2,5,8),inv.writes);
        assertEquals(List.of(torch,lamp.size(2),meal.size(3),powder,torch,meal.size(16),powder.size(16),BLOCKED,lamp.size(64)),inv.slots);
        assertTrue(build(inv.slots,4,need.missing(plan.moved),true).moved.empty());
    }
    @Test void mergeExistingBeforeEmptyAndConsolidateSplitSources(){
        var inv=new Inventory(List.of(lamp,torch.size(2),torch,meal,EMPTY,torch.size(63),EMPTY));
        var plan=build(inv.slots,4,need,false);
        assertEquals(Map.of(torch.id(),6,meal.id(),2),plan.withdrawals());
        assertEquals(APPLIED,plan.apply(inv));
        assertEquals(List.of(lamp,EMPTY,torch.size(4),meal.size(2),torch.size(5),torch.size(64),meal.size(2)),inv.slots);
        assertEquals(STALE,plan.apply(inv));
    }
    @Test void competingPlayerMustReplanAgainstActualRemainder(){
        var before=List.of(torch,EMPTY);
        var first=new Inventory(before);
        var second=new Inventory(before);
        var plan=build(before,1,need,false);
        assertEquals(APPLIED,plan.apply(first));
        second.slots.set(0,first.read(0));
        assertEquals(STALE,plan.apply(second));
        assertTrue(second.writes.isEmpty());
        assertEquals(APPLIED,build(second.slots,1,need,false).apply(second));
        assertEquals(EMPTY,second.read(0));
        assertEquals(8,first.read(1).count()+second.read(1).count());
    }
    @Test void failuresBeforeAndAfterEveryWriteReverseOnlyCompletedEdits(){
        var before=List.of(torch,meal,EMPTY,EMPTY);
        var plan=build(before,2,need,false);
        for(boolean after:new boolean[]{false,true})for(int i=1;i<=4;i++){
            int failAt=i;
            var inv=new Inventory(before){
                int call;
                @Override public void write(int slot,Cell value){
                    if(++call!=failAt || after)super.write(slot,value);
                    if(call==failAt)throw new IllegalStateException();
                }
            };
            assertEquals(REVERTED,plan.apply(inv));
            assertEquals(before,inv.slots);
        }
    }
    @Test void ambiguousDestinationCannotTriggerDuplicateRestoration(){
        var before=List.of(torch,EMPTY);
        var plan=build(before,1,need,false);
        var inv=new Inventory(before){
            @Override public void write(int i,Cell value){super.write(i,i==1?BLOCKED:value);}
        };
        assertEquals(REVIEW,plan.apply(inv));
        assertEquals(List.of(torch.size(2),BLOCKED),inv.slots);
        assertEquals(List.of(0,1),inv.writes);
    }
    @Test void requestIsPersonalSingleUseAndNeedsSameTickAndDimension(){
        UUID a=UUID.randomUUID(),b=UUID.randomUUID();
        var requests=new RefillRequests();
        var click=new RefillRequests.Click("here",42,10);
        requests.arm(a,Mode.DIVE,true,100,90);
        requests.click(a,100,click);
        assertNull(requests.opened(b,100,"here",10));
        assertNull(requests.opened(a,100,"elsewhere",10));
        assertNull(requests.opened(a,100,"here",10));
        requests.click(a,101,click);
        assertNull(requests.opened(a,101,"here",11));
        requests.click(a,102,click);
        requests.arm(a,Mode.RUIN,false,103,1);
        assertNull(requests.opened(a,103,"here",10));
        requests.click(a,104,click);
        assertEquals(click,requests.opened(a,104,"here",10));
        assertNull(requests.opened(a,104,"here",10));
        assertEquals(Mode.RUIN,requests.claim(a,1099).mode());
        assertNull(requests.claim(a,1099));
        requests.arm(a,Mode.MINE,false,100,1);
        requests.click(a,1099,click);
        assertNull(requests.opened(a,1100,"here",10));
        assertFalse(requests.pending(a,1100));
        requests.arm(b,Mode.PATH,true,1300,1);
        requests.reset();
        assertNull(requests.claim(b,1300));
    }
    Map<String,Integer> totals(List<Cell> slots){
        var all=new HashMap<String,Integer>();
        for(var s:slots)if(s.kind()!=null)all.merge(s.id(),s.count(),Integer::sum);
        return all;
    }
    @Test void randomizedRealSizedMenusConserveEveryTypeAndNeverExceedShortage(){
        var random=new Random(55055);
        var options=List.of(torch,lamp,meal,powder,EMPTY,BLOCKED);
        for(int k=0;k<1000;k++){
            var before=new ArrayList<Cell>();
            for(int i=0;i<63;i++){
                var cell=options.get(random.nextInt(options.size()));
                before.add(cell.kind()==null?cell:cell.size(1+random.nextInt(cell.limit())));
            }
            var target=new Stock(random.nextInt(85),random.nextInt(35),random.nextInt(35));
            boolean dive=random.nextBoolean();
            var plan=build(before,27,target,dive);
            var inv=new Inventory(before);
            assertEquals(APPLIED,plan.apply(inv));
            assertEquals(totals(before),totals(inv.slots));
            var moved=plan.withdrawals();
            assertEquals(new Stock(moved.getOrDefault(torch.id(),0)+moved.getOrDefault(lamp.id(),0),
                moved.getOrDefault(meal.id(),0),moved.getOrDefault(powder.id(),0)),plan.moved);
            assertTrue(plan.moved.missing(target).empty());
            if(dive)assertFalse(moved.containsKey(torch.id()));
            for(var edit:plan.changes){
                assertNotEquals(BLOCKED,edit.before());
                assertEquals(edit.slot()<27,edit.before().count()>edit.after().count());
            }
            assertTrue(build(inv.slots,27,target.missing(plan.moved),dive).moved.empty());
        }
    }
}
