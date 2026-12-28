package dev.expedition.exchange;

import org.junit.jupiter.api.Test;
import static dev.expedition.exchange.WorkshopPrices.*;
import static org.junit.jupiter.api.Assertions.*;

class PriceWindowTest {
    @Test void cokeAndAllThreeBoardsKeepAtLeastHalfOfEachNativeLot(){
        for(int level=1;level<=5;level++)for(String id:new String[]{"coal_coke","treated_wood_horizontal",
                "treated_wood_vertical","treated_wood_packaged"}){
            boolean coke=id.equals("coal_coke");
            for(int b=coke?8:4;b<=(coke?16:6);b++){
                var row=new Offer(IE+(coke?"machinist":"engineer"),level,IE+id,b,EM,1,true,true,16,2,.05f);
                assertTrue(row.tracked());
                for(int delta=-64;delta<=16;delta++){
                    int limited=row.adjusted(delta);
                    assertEquals(Math.max((b+1)/2,b+delta),b+limited);
                    assertEquals(limited,row.adjusted(limited));
                    assertEquals((b+1)/2,b+row.adjusted(-64));
                    if(delta>=-1)assertEquals(delta,limited);
                }
            }
        }
    }

    @Test void secondSlotSpecialItemsAndCustomListingsRemainUntouched(){
        String job=IE+"machinist",id=IE+"coal_coke";
        for(var o:java.util.List.of(
                new Offer(IE+"engineer",1,id,8,EM,1,true,true,16,2,.05f),
                new Offer(job,1,IE+"coke",8,EM,1,true,true,16,2,.05f),
                new Offer(job,1,id,7,EM,1,true,true,16,2,.05f),
                new Offer(job,1,id,17,EM,1,true,true,16,2,.05f),
                new Offer(job,1,id,8,EM,1,false,true,16,2,.05f),
                new Offer(job,1,id,8,EM,1,true,false,16,2,.05f),
                new Offer(job,1,id,8,EM,2,true,true,16,2,.05f),
                new Offer(job,1,id,8,EM,1,true,true,15,2,.05f),
                new Offer(job,1,id,8,EM,1,true,true,16,1,.05f),
                new Offer(job,1,id,8,EM,1,true,true,16,2,.2f),
                new Offer(job,1,id,8,"minecraft:diamond",1,true,true,16,2,.05f),
                new Offer(IE+"engineer",1,IE+"slab_treated_wood_horizontal",4,EM,1,true,true,16,2,.05f))){
            assertEquals(0,o.floor());
            assertEquals(-64,o.adjusted(-64));
            assertFalse(o.tracked());
        }
    }

    private Offer sell(String part,int base,int xp){
        return new Offer(IE+"electrician",3,EM,base,IE+"armor_faraday_"+part,1,true,true,3,xp,0.2f);
    }
    private Offer buy(String material,int base){
        boolean wire=material.equals(IE+"wire_aluminum");
        return new Offer(IE+(wire?"electrician":"engineer"),wire?3:2,material,base,EM,1,true,true,16,10,0.05f);
    }
    @Test void everyNativeAmountKeepsItsBasePremiumAndSmallDiscounts(){
        var rows=new java.util.ArrayList<Offer>();
        for(int b=4;b<=8;b++)for(String id:new String[]{IE+"stick_iron","silentgear:iron_rod",IE+"wire_aluminum"})
            rows.add(buy(id,b));
        for(int b=5;b<=7;b++){rows.add(sell("boots",b,15));rows.add(sell("helmet",b,20));}
        for(int b=9;b<=11;b++)rows.add(sell("leggings",b,15));
        for(int b=11;b<=15;b++)rows.add(sell("chestplate",b,20));
        assertEquals(29,rows.size());
        for(var offer:rows){
            assertTrue(offer.floor()>0 && offer.floor()<=offer.base());
            for(int special=-64;special<=16;special++){
                int limited=offer.adjusted(special);
                assertEquals(Math.max(offer.floor(),offer.base()+special),offer.base()+limited);
                assertEquals(limited,offer.adjusted(limited));
                assertTrue(limited<=Math.max(special,0));
            }
        }
    }
    @Test void evenWhenBuyingAndSellingToDifferentResidentsNoMinting(){
        assertEquals(4,buy(IE+"stick_iron",4).floor());
        assertEquals(4,buy("silentgear:iron_rod",8).floor());
        int wires=buy(IE+"wire_aluminum",4).floor();
        assertEquals(3,wires);
        var pieces=new Offer[]{sell("helmet",5,20),sell("chestplate",11,20),sell("leggings",9,15),sell("boots",5,15)};
        int[] recovered={10,16,14,8};
        for(int i=0;i<pieces.length;i++)assertTrue(pieces[i].floor()*wires>recovered[i]);
    }
    @Test void unrelatedOffersAreNotRepriced(){
        for(var o:java.util.List.of(
                new Offer(IE+"engineer",1,IE+"stick_iron",4,EM,1,true,true,16,10,0.05f),
                new Offer(IE+"engineer",2,IE+"stick_iron",4,EM,1,false,true,16,10,0.05f),
                new Offer(IE+"engineer",2,IE+"stick_iron",4,EM,1,true,false,16,10,0.05f),
                new Offer(IE+"engineer",2,IE+"stick_iron",4,EM,2,true,true,16,10,0.05f),
                new Offer(IE+"engineer",2,IE+"stick_iron",4,EM,1,true,true,3,10,0.05f),
                new Offer(IE+"engineer",2,IE+"stick_iron",4,EM,1,true,true,16,10,0.2f),
                new Offer(IE+"machinist",2,IE+"stick_iron",4,EM,1,true,true,16,10,0.05f),
                new Offer(IE+"electrician",2,EM,5,IE+"armor_faraday_helmet",1,true,true,3,20,0.2f),
                sell("boots",4,15),sell("helmet",7,15),buy("other:iron_rod",4),buy(IE+"stick_iron",9))){
            assertEquals(0,o.floor());
            assertEquals(-20,o.adjusted(-20));
        }
    }
    @Test void failedInteractionsCannotLeakToAnotherPlayerTickOrReplacement(){
        var p=new Pending<String,String>();
        String a=new String("player"),b=new String("player");
        var cancel=p.expect(a,"blacksmith",3);
        p.expect(b,"other",3);
        p.expect(a,"electrician",3);
        cancel.run();
        assertEquals("electrician",p.take(a,3));
        assertNull(p.take(a,3));
        assertNull(p.take(b,4));
        var cancel2=p.expect(b,"gone",5);
        cancel2.run();
        assertNull(p.take(b,5));
        p.expect(a,"restarting",6);p.clear();
        assertNull(p.take(a,6));
    }
    @Test void restockProjectionUsesActualUsesCurrentDemandAndExistingDiscount(){
        assertEquals(new StockQuote(0,16,12),StockQuote.after(8,64,16,16,0,-2,0.05f));
        assertEquals(new StockQuote(8,16,6),StockQuote.after(8,64,8,16,0,-2,0.05f));
        assertEquals(new StockQuote(15,16,6),StockQuote.after(8,64,1,16,10,-2,0.05f));
        assertEquals(1,StockQuote.after(8,64,1,16,-99,-100,0.05f).nextCost());
        assertEquals(16,StockQuote.after(8,16,14,16,50,0,0.05f).nextCost());
        assertNull(StockQuote.after(8,64,17,16,0,0,0.05f));
        assertNull(StockQuote.after(8,64,0,16,0,0,0.05f));
        assertNull(StockQuote.after(8,64,1,16,Integer.MAX_VALUE,0,0.05f));
        assertNull(StockQuote.after(8,64,1,16,0,0,Float.NaN));
    }
    @Test void toolSalesAreReportedWithoutApplyingAnExtraDiscountClamp(){
        var hammer=new Offer(IE+"machinist",1,EM,2,IE+"hammer",1,true,true,12,1,0.2f);
        var cutter=new Offer(IE+"electrician",1,EM,1,IE+"wirecutter",1,true,true,12,1,0.2f);
        for(Offer tool:new Offer[]{hammer,cutter}){
            assertTrue(tool.tracked());
            assertEquals(0,tool.floor());
            assertEquals(-8,tool.adjusted(-8));
        }
        assertTrue(buy(IE+"stick_iron",4).tracked());
        assertTrue(sell("helmet",6,20).tracked());
        assertFalse(new Offer(IE+"outfitter",2,EM,10,IE+"hammer",1,true,true,3,20,0.05f).tracked());
        assertFalse(new Offer(IE+"machinist",1,EM,2,IE+"hammer",1,true,false,12,1,0.2f).tracked());
    }
    @Test void oneSlotAndTwoSlotRowsKeepSeparateCashAndStock(){
        var totals=new TradeReceipt.Totals();
        var emerald=new Catalog.Bundle(EM,1);
        var rods=new Catalog.Bundle(IE+"stick_iron",4);
        var tool=new Catalog.Bundle(IE+"hammer",1);
        var receipt=new TradeReceipt.Line(emerald,null,tool,2);
        totals.record(receipt);
        totals.record(new TradeReceipt.Line(rods,null,emerald,6));
        assertEquals(2,totals.nativeCount);
        assertEquals(0,totals.net);
        assertEquals(-1,totals.difference);
        totals.record(new TradeReceipt.Line(emerald,rods,tool,1));
        assertEquals(1,totals.ordered);
        assertEquals(-1,totals.net);
        assertEquals(3,totals.lines.size());
        assertThrows(IllegalArgumentException.class,()->new TradeReceipt.Line(rods,null,tool,4));
        assertThrows(IllegalArgumentException.class,()->new TradeReceipt.Line(emerald,null,emerald,1));
    }
    @Test void actualSingleSlotAvailabilityIncludesDemandAndDepletedStock(){
        assertEquals(5,TradeDesk.singleTrades(4,20,16,3));
        assertEquals(2,TradeDesk.singleTrades(8,20,16,3));
        assertEquals(1,TradeDesk.singleTrades(3,24,3,2));
        assertEquals(0,TradeDesk.singleTrades(3,24,3,3));
        assertEquals(0,TradeDesk.singleTrades(3,2,3,0));
        assertEquals(0,TradeDesk.singleTrades(0,24,3,0));
        assertEquals(0,TradeDesk.singleTrades(2,24,3,-1));
    }
    @Test void tankShopCostRequiresUniqueUnambiguousActiveAlternate(){
        String id="create:copper_backtank";
        var out=new Catalog.Bundle(id,1);
        var shop=new Catalog.Order("gunsmith",5,7,new Catalog.Bundle("minecraft:copper_block",1),out,1,15);
        var unrelated=new Catalog.Order("gunsmith",5,7,new Catalog.Bundle("minecraft:stone",1),out,1,15);
        var only=new Catalog(java.util.List.of(shop),java.util.List.of(),java.util.List.of());
        assertSame(shop,GearBill.tankOrder(only,id));
        assertNull(GearBill.tankOrder(only,"other:copper_backtank"));
        assertNull(GearBill.tankOrder(Catalog.EMPTY,id));
        assertNull(GearBill.tankOrder(new Catalog(java.util.List.of(unrelated),java.util.List.of(),java.util.List.of()),id));
        assertNull(GearBill.tankOrder(new Catalog(java.util.List.of(shop,shop),java.util.List.of(),java.util.List.of()),id));
    }
    @Test void gearValueKeysAreExactAndDoNotRoundSmallLossesAway(){
        int targets=0;
        for(var armor:new String[]{"steel","faraday"})for(var slot:new String[]{"boots","leggings","chestplate","helmet"}){
            var b=GearBill.forItem(IE+"armor_"+armor+"_"+slot);
            assertTrue(b.plates());
            assertEquals(9,b.units(b.ingot()));
            assertEquals(1,b.units(IE+"nugget_"+b.metal()));
            assertEquals(0,b.units("minecraft:iron_ingot"));
            targets++;
        }
        for(String id:new String[]{IE+"hammer",IE+"wirecutter","create:copper_diving_boots",
                "create:copper_diving_helmet","create:copper_backtank"}){
            var b=GearBill.forItem(id);
            assertFalse(b.plates());
            assertEquals(9,b.units(b.ingot()));
            assertEquals(1,b.units(b.metal().equals("iron")?"minecraft:iron_nugget":"create:copper_nugget"));
            targets++;
        }
        assertEquals(13,targets);
        assertNull(GearBill.forItem("other:hammer"));
        assertNull(GearBill.forItem("create:netherite_diving_helmet"));
        assertEquals("99%",GearBill.fraction(107,108));
        assertEquals("75%",GearBill.fraction(81,108));
        assertEquals("0%",GearBill.fraction(0,72));
        assertThrows(IllegalArgumentException.class,()->GearBill.fraction(1,0));
        assertEquals("19200 FE / 480 配方刻",new GearBill.Cost(2400,60).total(8));
    }
}
