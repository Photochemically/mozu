package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.Catalog.*;
import static dev.expedition.exchange.FactoryPlan.*;
import static dev.expedition.exchange.WirePlan.*;
import static dev.expedition.exchange.WirePlanTest.live;
import static dev.expedition.exchange.FactoryPlanTest.need;
import static dev.expedition.exchange.FactoryPlanTest.spare;
import static dev.expedition.exchange.WireMarket.*;

class WireMarketTest {
    static final String JOB=IE+"electrician";
    static Catalog catalog() throws Exception {
        var files=ArmorWorkshopTest.files();
        return Catalog.load(files::get,files::containsKey,(n,e)->fail(n,e)).catalog();
    }
    private static Bundle lot(String id,int n){return new Bundle(id,n);}
    private static WorkshopPrices.Offer offer(int rank,String a,int n,String out,int qty,int xp){
        return new WorkshopPrices.Offer(JOB,rank,a,n,out,qty,true,true,16,xp,0.05f);
    }
    private static TradeReceipt.Line buy(String id,int qty,int paid,int base){
        return new TradeReceipt.Line(lot(CURRENCY,paid),null,lot(id,qty),base);
    }
    private static TradeReceipt.Line sell(String id,int n,int base){
        return new TradeReceipt.Line(lot(id,n),null,lot(CURRENCY,1),base);
    }
    @Test void electricianMatchesAllEightOriginalRangesAndDoesNotSetNewFloors(){
        for(var o:List.of(offer(1,WIRE,8,CURRENCY,1,2),offer(5,wire("electrum"),12,CURRENCY,1,5),
                offer(3,wire("aluminum"),4,CURRENCY,1,10),offer(4,VACUUM,6,CURRENCY,1,10),
                offer(1,CURRENCY,1,LV,4,1),offer(2,CURRENCY,1,MV,1,5),offer(3,CURRENCY,1,HV,2,10),
                offer(4,CURRENCY,3,BASIC,1,15))){
            assertTrue(nativeOffer(o));
            assertTrue(o.tracked());
            assertEquals(o.first().equals(wire("aluminum"))?3:0,o.floor());
        }
        for(var o:List.of(offer(1,CURRENCY,1,LV,1,1),offer(2,CURRENCY,1,HV,1,10),
            offer(3,CURRENCY,1,BASIC,1,15),offer(4,CURRENCY,4,BASIC,1,15),offer(3,VACUUM,1,CURRENCY,1,10),
            offer(3,WIRE,8,CURRENCY,1,5),offer(3,TUBE,2,CURRENCY,1,10),offer(6,CURRENCY,1,LV,2,1),
            new WorkshopPrices.Offer(JOB,1,CURRENCY,1,LV,2,true,false,16,1,0.05f),
            new WorkshopPrices.Offer(IE+"machinist",1,CURRENCY,1,LV,2,true,true,16,1,0.05f),
            new WorkshopPrices.Offer(JOB,1,CURRENCY,1,LV,2,true,true,12,1,0.05f)))
            assertFalse(nativeOffer(o));
    }
    @Test void changedOrSwappedTwoSlotOffersDoNotBorrowCostsFromTheCatalog() throws Exception {
        var o=new WorkshopPrices.Offer(JOB,4,CURRENCY,4,BASIC,2,false,true,3,10,0.05f);
        var right=lot(ingot("electrum"),1);
        assertTrue(listed(catalog(),o,right));
        assertFalse(listed(catalog(),o,right.withCount(2)));
        assertFalse(listed(Catalog.EMPTY,o,right));
        assertFalse(listed(catalog(),new WorkshopPrices.Offer(JOB,4,right.item(),1,BASIC,2,false,true,3,10,0.05f),lot(CURRENCY,4)));
        var tubes=new WorkshopPrices.Offer(JOB,4,V+"glass",6,CURRENCY,2,false,true,2,10,0.05f);
        assertTrue(listed(catalog(),tubes,lot(TUBE,3)));
        assertFalse(listed(catalog(),tubes,lot(VACUUM,3)));
    }
    @Test void aggregateLotsBeforeRoundingRatherThanMultiplyingAQuote(){
        var row=buy(LV,2,1,1);
        var first=compare(row,1,live);
        var both=compare(row,2,live);
        assertEquals(2,spare(first.production(),LV));
        assertEquals(0,spare(both.production(),LV));
        assertEquals(1,need(both.production(),ROD));
        assertEquals(2,need(both.production(),ingot("copper")));
        assertTrue(both.consistent(first));
    }
    @Test void observedPricesAndCommissionInputsRemainDistinct(){
        var row=new TradeReceipt.Line(lot(CURRENCY,1),lot(ingot("electrum"),1),lot(BASIC,2),4);
        var c=compare(row,3,live);
        assertEquals(3,c.emeralds());
        assertEquals(12,c.baseEmeralds());
        assertEquals(6,c.units());
        assertEquals(3,c.production().consumed().get(ingot("electrum")));
        assertEquals(Map.of(SLAB,6,"#forge:gems/quartz",6,RED,6),c.saved());
        assertTrue(c.extra().isEmpty());
        var expensive=compare(buy(BASIC,1,5,2),2,live);
        assertEquals(10,expensive.emeralds());
        assertEquals(4,expensive.baseEmeralds());
    }
    @Test void nineGrainsAreNotASecondIngotSavedOnACommission(){
        var row=new TradeReceipt.Line(lot(CURRENCY,1),lot(IE+"nugget_electrum",9),lot(wire("electrum"),2),1);
        var c=compare(row,4,live);
        assertEquals(36,c.production().consumed().get(IE+"nugget_electrum"));
        assertTrue(c.saved().isEmpty());
        assertTrue(c.extra().isEmpty());
        var noPress=new WirePlanTest.Electrical(){
            @Override public Rule alternate(String key,String feed){return null;}
        };
        var separate=compare(row,4,noPress);
        assertEquals(36,separate.extra().get(IE+"nugget_electrum"));
        assertEquals(4,separate.saved().get(ingot("electrum")));
        assertFalse(c.consistent(separate));
    }
    @Test void actualGoodsDiscountsAndDemandRoundIndependentlyForWholeBatches(){
        var row=sell(VACUUM,2,3);
        assertTrue(compare(row,1,live).saved().isEmpty());
        var c=compare(row,3,live);
        assertEquals(9,c.baseUnits());
        assertEquals(6,c.units());
        assertEquals(1,c.saved().get(GLASS));
        assertEquals(1,c.saved().get(ingot("copper")));
        assertEquals(-2,compare(sell(WIRE,12,8),1,live).saved().get(ingot("copper")));
        var demand=new TradeReceipt.Line(lot(V+"glass",4),lot(TUBE,3),lot(CURRENCY,2),6);
        var sold=compare(demand,2,live);
        assertEquals(Map.of(V+"glass",8),sold.extra());
        assertEquals(6,sold.units());
        assertEquals(-4,sold.supportDifference());
        assertEquals(4,sold.emeralds());
        assertEquals(48,need(sold.production(),RED));
    }
    @Test void sameReceiptPathCoversSheetContractsInsulationInputsAndFirstSlotSupport() throws Exception {
        var rows=catalog();
        int orders=0,deliveries=0;
        for(var order:rows.orders()){
            if(order.mark()!=null || !component(order.result().item()))continue;
            var offer=new WorkshopPrices.Offer(IE+order.job(),order.level(),CURRENCY,order.emeralds(),
                order.result().item(),order.result().count(),false,true,order.uses(),order.xp(),0.05f);
            assertTrue(listed(rows,offer,order.input()),order.result().item());
            var line=new TradeReceipt.Line(lot(CURRENCY,1),order.input(),order.result(),order.emeralds());
            var c=compare(line,2,live);
            assertNotNull(c,order.result().item());
            assertEquals(2,c.emeralds());
            assertEquals(2*order.emeralds(),c.baseEmeralds());
            orders++;
        }
        for(var d:rows.demand()){
            if(!component(d.goods().item()))continue;
            var offer=new WorkshopPrices.Offer(IE+d.job(),d.level(),d.support().item(),d.support().count(),CURRENCY,
                d.emeralds(),false,true,d.uses(),d.xp(),0.05f);
            assertTrue(listed(rows,offer,d.goods()),d.goods().item());
            var line=new TradeReceipt.Line(d.support().withCount(1),d.goods(),lot(CURRENCY,d.emeralds()),d.support().count());
            var c=compare(line,2,live);
            assertNotNull(c,d.goods().item());
            assertEquals(2*d.emeralds(),c.emeralds());
            assertEquals(2*d.goods().count(),c.units());
            assertEquals(2*(1-d.support().count()),c.supportDifference());
            deliveries++;
        }
        assertEquals(6,orders);
        assertEquals(5,deliveries);
    }
    @Test void sharedFibreAndQuartzTagsDeductOnlyOnce(){
        var routes=new WirePlanTest.Electrical(){
            @Override public boolean accepts(String key,String id){
                return key.equals("#forge:fiber_hemp") && id.equals(IE+"hemp_fiber")
                    || key.equals("#forge:gems/quartz") && id.equals(V+"quartz") || super.accepts(key,id);
            }
        };
        var fabric=new TradeReceipt.Line(lot(CURRENCY,1),lot(IE+"hemp_fiber",8),lot(FABRIC,1),1);
        var textile=compare(fabric,2,routes);
        assertEquals(Map.of(ROD,2),textile.saved());
        assertEquals(Map.of(IE+"hemp_fiber",16),textile.production().consumed());
        var rose=new TradeReceipt.Line(lot(CURRENCY,1),lot(V+"quartz",2),lot(POLISHED,2),2);
        var gems=compare(rose,2,routes);
        assertEquals(Map.of(RED,32),gems.saved());
        assertEquals(Map.of(V+"quartz",4),gems.production().consumed());
    }
    @Test void noProductionClaimForUnknownOrMissingDependencies(){
        assertNull(compare(buy(BASIC,1,1,2),0,live));
        assertNull(compare(buy(BASIC,1,1,2),65,live));
        assertNull(compare(buy(IE+"wire_unknown",1,1,1),1,live));
        var missing=new WirePlanTest.Electrical(){
            @Override public Rule standard(String key){return key.equals(WIRE)?null:super.standard(key);}
        };
        assertNull(compare(buy(LV,3,1,1),1,missing));
    }
    @Test void menuScopeAndPriceChangesKeepSeparateCostsAndDiscardDrift(){
        var visits=new TradeReceipt.Visits<Object>();
        var id=UUID.randomUUID();
        var menu=new Object();
        var sale=buy(BASIC,1,1,3);
        var totals=visits.trade(id,menu,sale);
        totals.compare(sale,live);
        var second=buy(BASIC,1,2,3);
        visits.trade(id,menu,second).compare(second,live);
        assertEquals(2,totals.production.size());
        assertEquals(-3,totals.net);
        assertEquals(-3,totals.difference);
        var changed=new WirePlanTest.Electrical(){
            @Override public Rule standard(String key){return key.equals(BASIC)?mechanical().rule():super.standard(key);}
        };
        visits.trade(id,menu,sale).compare(sale,changed);
        visits.trade(id,menu,sale).compare(sale,live);
        assertEquals(Set.of(second),totals.production.keySet());
        assertEquals(3,totals.lines.get(sale));
        assertNull(visits.take(id,new Object()));
        assertSame(totals,visits.take(id,menu));
        assertNull(visits.take(id,menu));
    }
}
