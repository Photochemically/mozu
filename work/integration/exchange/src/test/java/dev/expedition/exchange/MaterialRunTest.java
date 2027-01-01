package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.RefillPlan.*;
import static dev.expedition.exchange.ForgeSupply.ORE;
import static dev.expedition.exchange.ForgePlan.MECHANISM;
import static dev.expedition.exchange.MasterGoods.DUST;
import static dev.expedition.exchange.MaterialRun.plan;

class MaterialRunTest {
    static final String INGOT=ForgeGuide.INGOT;
    static Cell goods(String id,int n){return new Cell(id,Kind.GOODS,n,64);}
    static class Inventory implements Slots {
        final List<Cell> menu=new ArrayList<>(Collections.nCopies(63,Cell.EMPTY));
        final List<Integer> changes=new ArrayList<>();
        public Cell read(int i){return menu.get(i);}
        public void write(int i,Cell c){changes.add(i);menu.set(i,c);}
        Map<String,Integer> sum(int start,int end){
            var stock=new HashMap<String,Integer>();
            for(var c:menu.subList(start,end))if(c.kind()==Kind.GOODS)stock.merge(c.id(),c.count(),Integer::sum);
            return stock;
        }
    }
    @Test void workshopUsesLastHotbarSlotWithoutOpeningItForOutboundDispatch(){
        assertFalse(DepotTransfer.accessible(-1,true));
        for(int i=0;i<63;i++){
            assertTrue(DepotTransfer.accessible(i,true));
            assertEquals(i<54,DepotTransfer.accessible(i,false));
        }
        assertFalse(DepotTransfer.accessible(63,true));
        var v=new Inventory();
        Collections.fill(v.menu,Cell.BLOCKED);
        v.menu.set(0,goods(INGOT,3));v.menu.set(26,goods(INGOT,4));
        v.menu.set(62,Cell.EMPTY);
        var job=plan(Map.of(INGOT,7),v.menu,64);
        assertEquals(Map.of(INGOT,7),job.moved());
        assertEquals(Outcome.APPLIED,job.apply(v));
        assertEquals(List.of(0,26,62),v.changes);
        assertEquals(goods(INGOT,7),v.read(62));
    }
    @Test void fragmentsNeverClaimSpaceNeededByTheNextMaterial(){
        var v=new Inventory();
        Collections.fill(v.menu,Cell.BLOCKED);
        v.menu.set(0,goods(ORE,1));v.menu.set(1,goods(ORE,1));v.menu.set(2,goods(INGOT,3));
        v.menu.set(27,Cell.EMPTY);v.menu.set(28,Cell.EMPTY);
        var job=plan(Map.of(ORE,2,INGOT,3),v.menu,64);
        assertEquals(Outcome.APPLIED,job.apply(v));
        assertEquals(goods(ORE,2),v.read(27));
        assertEquals(goods(INGOT,3),v.read(28));
    }
    @Test void priorityGoesToMergesThenBarrelOrder(){
        var v=new Inventory();
        v.menu.set(0,goods(ORE,64));v.menu.set(1,goods(DUST,6));v.menu.set(40,goods(DUST,61));
        var before=List.copyOf(v.menu);
        var job=plan(Map.of(ORE,5,DUST,5),v.menu,5);
        assertEquals(before,v.menu);
        assertEquals(Map.of(ORE,2,DUST,3),job.moved());
        assertEquals(Map.of(ORE,3,DUST,2),job.deferred());
        assertEquals(Outcome.APPLIED,job.apply(v));
        assertEquals(List.of(0,1,27,40),v.changes);
        assertEquals(64,v.read(40).count());
    }
    @Test void neverConfusesMissingAndFull(){
        var v=new Inventory();
        Collections.fill(v.menu,Cell.BLOCKED);
        v.menu.set(0,goods(INGOT,3));v.menu.set(12,goods(INGOT,2));
        v.menu.set(50,goods(INGOT,63));
        var job=plan(Map.of(INGOT,8,DUST,1),v.menu,64);
        assertEquals(Map.of(INGOT,1),job.moved());
        assertEquals(Map.of(INGOT,4),job.blocked());
        assertEquals(Map.of(INGOT,3,DUST,1),job.absent());
        assertEquals(Outcome.APPLIED,job.apply(v));
        assertTrue(plan(Map.of(INGOT,7),v.menu,64).edits().isEmpty());
    }
    @Test void sameSlotOnlyOnePlayerCanWithdrawOnce(){
        var v=new Inventory();
        v.menu.set(6,goods(ORE,4));
        var first=plan(Map.of(ORE,3),v.menu,64);
        var second=plan(Map.of(ORE,4),v.menu,64);
        assertEquals(Outcome.APPLIED,first.apply(v));
        assertEquals(Outcome.STALE,second.apply(v));
        assertEquals(Outcome.STALE,first.apply(v));
        v.menu.set(27,Cell.EMPTY); // second player's menu, same source
        var live=plan(Map.of(ORE,4),v.menu,64);
        assertEquals(Map.of(ORE,1),live.moved());
        assertEquals(Outcome.APPLIED,live.apply(v));
        assertEquals(Cell.EMPTY,v.read(6));
    }
    @Test void changedSourceOrDestinationPreventsWithdrawal(){
        for(int slot:List.of(1,27)){
            var v=new Inventory();
            v.menu.set(1,goods(ORE,2));
            var plan=plan(Map.of(ORE,2),v.menu,64);
            v.menu.set(slot,Cell.BLOCKED);
            assertEquals(Outcome.STALE,plan.apply(v));
            assertTrue(v.changes.isEmpty());
        }
    }
    @Test void failureOnEitherSideRollsBackInReverseIncludingInterruptedWrite(){
        for(int at=1;at<=4;at++)for(boolean after:List.of(true,false)){
            int stop=at;
            var v=new Inventory(){
                int step;
                public void write(int i,Cell c){
                    boolean fail=++step==stop;
                    if(!after && fail)throw new IllegalStateException();
                    super.write(i,c);
                    if(after && fail)throw new IllegalStateException();
                }
            };
            v.menu.set(5,goods(INGOT,6));v.menu.set(16,goods(ORE,7));
            var before=List.copyOf(v.menu);
            var job=plan(Map.of(INGOT,5,ORE,2),v.menu,64);
            assertEquals(Outcome.REVERTED,job.apply(v));
            assertEquals(before,v.menu);
        }
    }
    @Test void conflictingDestinationDoesNotRestoreSourceBlindly(){
        var v=new Inventory(){
            public void write(int i,Cell c){super.write(i,i==27?goods(ORE,5):c);}
        };
        v.menu.set(1,goods(ORE,4));
        assertEquals(Outcome.REVIEW,plan(Map.of(ORE,2),v.menu,64).apply(v));
        assertEquals(2,v.read(1).count());
    }
    @Test void eligibleCellsAndPhysicalCapsOnly(){
        var v=new Inventory();
        v.menu.set(1,new Cell(ORE,Kind.WET,1,64));
        assertTrue(plan(Map.of(ORE,1),v.menu,64).moved().isEmpty());
        assertThrows(IllegalArgumentException.class,()->plan(Map.of("minecraft:emerald",2),v.menu,64));
        assertThrows(IllegalArgumentException.class,()->plan(Map.of(INGOT,1),v.menu.subList(0,62),64));
        assertThrows(IllegalArgumentException.class,()->plan(Map.of(INGOT,1),v.menu,65));
        assertThrows(IllegalArgumentException.class,()->plan(Map.of(INGOT,0),v.menu,64));
    }
    @Test void generatedCasesConserveStockAndAccountForEveryRequestedUnit(){
        var random=new Random(82);
        var ids=List.of(ORE,DUST,MECHANISM,INGOT);
        for(int round=0;round<1200;round++){
            var v=new Inventory();
            for(int i=0;i<63;i++){
                int r=random.nextInt(8);
                if(r==0)v.menu.set(i,Cell.BLOCKED);
                else if(r>2)v.menu.set(i,goods(ids.get(random.nextInt(4)),1+random.nextInt(64)));
            }
            int cap=1+random.nextInt(64);
            var start=v.sum(0,63);
            var source=v.sum(0,27);
            var needs=new TreeMap<String,Integer>();
            ids.forEach(id->needs.put(id,1+random.nextInt(80)));
            var job=plan(needs,v.menu,cap);
            assertTrue(job.moved().values().stream().mapToInt(n->n).sum()<=cap);
            assertEquals(Outcome.APPLIED,job.apply(v));
            assertEquals(start,v.sum(0,63));
            for(String id:ids){
                int n=job.moved().getOrDefault(id,0);
                assertEquals(n,source.getOrDefault(id,0)-v.sum(0,27).getOrDefault(id,0));
                assertEquals(needs.get(id).intValue(),n+job.blocked().getOrDefault(id,0)+
                        job.absent().getOrDefault(id,0)+job.deferred().getOrDefault(id,0));
            }
        }
    }
}
