package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static dev.expedition.exchange.ArcSchedule.*;
import static org.junit.jupiter.api.Assertions.*;

class ArcScheduleTest {
    static Product metal(String id,int n){return new Product(id,n,64);}
    static final Product AIR=metal("empty",0),IRON=metal("iron",1),GOLD=metal("gold",1);
    static Lot order(int n,int time,int rate,Product... out){return new Lot(n,time,rate,List.of(out));}
    static List<Product> fit(List<Product> slots,Product... out){
        return ArcSpace.place(slots,List.of(out),Product::count,Product::max,i->64,
            (a,b)->a.id().equals(b.id()),(p,n)->metal(p.id(),n));
    }
    @Test void zeroYieldAndImpossibleSixSlotOrdersStayOutsideTheQueue(){
        assertFalse(ArcSpace.possible(List.of(AIR),AIR,Product::count,Product::max,Objects::equals));
        var blocked=Collections.nCopies(7,metal("iron",33));
        assertFalse(ArcSpace.possible(blocked,AIR,Product::count,Product::max,Objects::equals));
        assertTrue(ArcSpace.possible(Collections.nCopies(7,IRON),AIR,Product::count,Product::max,Objects::equals));
        assertEquals(0,plan(List.of(new Lot(1,5,5,Collections.nCopies(7,IRON))),1,5).unloads());
    }
    @Test void differentMetalsCannotDoubleClaimLastSlot(){
        var bins=List.of(metal("full",64),AIR);
        assertNotNull(fit(bins,IRON));
        assertNotNull(fit(bins,GOLD));
        assertNull(fit(bins,IRON,GOLD));
        assertEquals(List.of(metal("full",64),metal("iron",2)),fit(bins,IRON,IRON));
        assertEquals(AIR,bins.get(1));
    }
    @Test void wholeOutputsUseNativeOrderWithoutSplittingOrRepacking(){
        var partial=metal("iron",63);
        assertNull(fit(List.of(partial,partial),metal("iron",2)));
        assertNull(fit(List.of(AIR,partial),IRON,GOLD));
        assertEquals(List.of(metal("iron",64),GOLD),fit(List.of(partial,AIR),IRON,GOLD));
        assertFalse(ArcSpace.fits(List.of(AIR),List.of(metal("iron",2)),Product::count,Product::max,i->1,Objects::equals));
        assertFalse(ArcSpace.fits(List.of(new Product("small",15,16)),List.of(new Product("small",2,16)),
            Product::count,Product::max,i->64,(x,y)->true));
    }
    @Test void concurrencyFollowsBothPowerAndSlotsWithoutChangingTotals(){
        var source=List.of(order(12,100,200,IRON,GOLD));
        var serial=plan(source,1,4096);
        var four=plan(source,12,850);
        var full=plan(source,12,2400);
        assertEquals(1200,serial.ticks());
        assertEquals(300,four.ticks());
        assertEquals(100,full.ticks());
        assertEquals(800,four.peak());
        assertEquals(240000,four.work());
        assertEquals(full.work(),serial.work());
        assertEquals(Map.of("iron",12L,"gold",12L),full.totals());
        assertEquals(serial.totals(),four.totals());
    }
    @Test void mixedDurationsReleasePowerAtCompletion(){
        var r=plan(List.of(order(1,10,50,GOLD),order(1,40,50,IRON),order(2,15,50,IRON)),3,100);
        assertEquals(40,r.ticks());
        assertEquals(4000,r.work());
        assertEquals(4,r.runs());
        assertEquals(3L,r.totals().get("iron"));
    }
    @Test void clearWholeOutputOnlyWhenNextBatchNeedsSpace(){
        var r=plan(List.of(order(13,4,1,metal("iron",33))),12,12);
        assertEquals(2,r.unloads());
        assertEquals(429L,r.totals().get("iron"));
        assertEquals(8,r.ticks());
        var lots=List.of(order(1,1,1,IRON,GOLD,metal("a",1),metal("b",1),metal("c",1)),
            order(1,1,1,metal("d",1),metal("e",1)));
        assertEquals(1,plan(lots,2,2).unloads());
    }
    @Test void rejectUnpayableOrEmptyPlans(){
        var source=List.of(order(1,10,100,IRON));
        assertThrows(IllegalArgumentException.class,()->plan(source,12,99));
        assertThrows(IllegalArgumentException.class,()->plan(source,13,100));
        assertThrows(IllegalArgumentException.class,()->order(1,5,5,AIR));
        assertThrows(IllegalArgumentException.class,()->order(1,5,5));
        assertThrows(IllegalArgumentException.class,()->metal("gold",65));
    }
}
