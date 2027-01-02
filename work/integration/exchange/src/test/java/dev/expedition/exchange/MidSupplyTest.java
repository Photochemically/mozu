package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.MidGoods.*;
import static dev.expedition.exchange.MidPlan.*;
import static dev.expedition.exchange.MidPlan.Way.*;
import static dev.expedition.exchange.MidWorkshopTest.*;
import static dev.expedition.exchange.MidSupply.*;
import static dev.expedition.exchange.MidSupply.Good.*;

class MidSupplyTest {
    private static Catalog.Order order(Good g,int rank,int cost,int extra,int output,int uses,int xp){
        return new Catalog.Order(g.job,rank,cost,new Catalog.Bundle(g.second,extra),new Catalog.Bundle(g.item,output),uses,xp);
    }
    static final Catalog CATALOG=new Catalog(List.of(order(QUARTZ,1,2,2,2,5,3),order(GRID,5,7,3,9,2,15),
            order(APPLE,2,1,4,2,2,4),order(BERRIES,2,1,8,2,2,4),order(MIXER_KIT,3,3,5,1,2,10)),List.of(),List.of());
    private static Option option(Good good,Stock s,FieldRation meal,int cash,int extra){
        var pending=Set.of(good.criterion);
        var local=best(options(good.way,pending,s,true,meal));
        return compare(offer(good,CATALOG),s,pending,meal,local,true,cash,extra);
    }
    @Test void shopIdentityUsesProfessionRankTermsAndStockShape(){
        var o=offer(PART,CATALOG);
        assertTrue(o.matches("immersiveengineering:machinist",2,false));
        assertFalse(o.matches("immersiveengineering:machinist",1,true));
        assertFalse(o.matches("minecraft:machinist",5,true));
        assertTrue(o.accepts(5,1,0,1,12,5,0.05f));
        assertTrue(o.accepts(2,3,0,1,12,5,0.05f));
        assertFalse(o.accepts(2,4,0,1,12,5,0.05f));
        assertFalse(o.accepts(2,3,1,1,12,5,0.05f));
        assertFalse(o.accepts(2,3,0,1,12,5,0.2f));
        var b=offer(DRAWING,CATALOG);
        assertTrue(b.accepts(1,16,0,1,3,5,0.2f));
        assertFalse(b.accepts(1,5,0,1,3,5,0.2f));
        var q=offer(QUARTZ,CATALOG);
        assertTrue(q.matches("immersiveengineering:electrician",1,true));
        assertFalse(q.matches("immersiveengineering:electrician",5,false));
        assertFalse(q.accepts(1,2,2,1,5,3,0.05f));
        assertFalse(q.accepts(1,2,2,2,6,3,0.05f));
        assertFalse(q.accepts(1,2,2,2,5,5,0.05f));
    }
    @Test void absentOrAmbiguousModulesNeverPromiseStock(){
        for(var g:Good.values())assertNull(offer(g,Catalog.EMPTY));
        var duplicate=new ArrayList<>(CATALOG.orders());
        duplicate.add(duplicate.get(0));
        assertNull(offer(QUARTZ,new Catalog(duplicate,List.of(),List.of())));
        assertNotNull(offer(GRID,CATALOG));
    }
    @Test void useCurrentPriceSecondSlotAndRemainingLots(){
        var q=offer(QUARTZ,CATALOG);
        assertEquals(new Payment(0,0,2),payment(q,1,5,2,4));
        assertEquals(new Payment(1,1,0),payment(q,3,5,2,1));
        assertEquals(new Payment(0,0,1),payment(q,1,1,64,64));
        assertFalse(payment(q,1,0,64,64).ready());
        assertThrows(IllegalArgumentException.class,()->payment(q,1,6,64,64));
        assertThrows(IllegalArgumentException.class,()->payment(q,0,1,64,64));
    }
    @Test void alternativesDoNotPoolInputsOrBorrowAnyPreview(){
        var s=stock(Map.of(IRON,1,"minecraft:quartz",2),Map.of());
        var pending=INDUSTRY.criteria;
        var q=plan(s,INDUSTRY,"tube","component");
        var part=compare(offer(PART,CATALOG),s,pending,null,q,true,2,0);
        var quartz=compare(offer(QUARTZ,CATALOG),s,pending,null,q,true,2,2);
        assertEquals(Map.of(POLISHED,1),part.preview().missing());
        assertEquals("手制电子管",MidDesk.method(part.preview()));
        assertFalse(quartz.preview().prepared());
        assertFalse(quartz.preview().missing().containsKey(POLISHED));
        assertEquals(2,s.count("minecraft:quartz"));
        assertFalse(s.has(POLISHED));
        assertTrue(q.missing().containsKey(POLISHED));
    }
    @Test void completedOrCarriedAlternativeStopsSale(){
        for(var id:List.of(STEEL_ID,IRON_ID))for(var g:List.of(GRID,DRAWING,PART))
            assertFalse(g.needed(stock(Map.of(id,1),Map.of()),INDUSTRY.criteria,null));
        assertFalse(QUARTZ.needed(stock(Map.of(TUBE_ID,1),Map.of()),INDUSTRY.criteria,null));
        assertFalse(PART.needed(stock(Map.of(),Map.of()),Set.of("tube"),null));
        assertNull(option(DRAWING,stock(Map.of(IRON,2,COPPER,1),Map.of()),null,20,0));
        assertNull(option(DRAWING,stock(Map.of(IRON,2,COPPER,1),Map.of(A,node(WORKBENCH)),PRINT),null,20,0));
        var book=option(DRAWING,stock(Map.of(IRON,2,COPPER,1),Map.of(A,node(WORKBENCH))),null,5,0);
        assertEquals(1,book.pay().gems());
        assertTrue(book.preview().prepared());
        assertEquals(WorkFloor.Level.VERIFY,book.sites().get(BLUEPRINT).level());
    }
    @Test void equipmentPurchaseStillRequiresAssemblyAndMustImproveTheRoute(){
        var bag=Map.of(IRON,3,COPPER,1,CASING,3);
        var s=stock(bag,Map.of());
        var grid=option(GRID,s,null,7,3);
        assertTrue(grid.pay().ready());
        assertFalse(grid.preview().prepared());
        assertEquals(WorkFloor.Level.PLACE,grid.preview().setup());
        assertEquals(9,grid.offer().output());
        assertNull(option(GRID,stock(Map.of(IRON,4,COPPER,1),Map.of(A,node(BENCH))),null,7,3));
        var r=FieldRation.DIVE;
        var food=Map.of(r.food,2,FieldRation.WRAP,1,r.basin,1);
        assertNull(option(MIXER_KIT,stock(food,Map.of()),r,3,5));
        var mixer=option(MIXER_KIT,stock(food,Map.of(B,node(BASIN))),r,3,5);
        assertNotNull(mixer,"A basin and ingredients are on hand. A mixer removes the final purchase.");
        assertFalse(mixer.preview().prepared());
        var owned=stock(food,Map.of(B,node(BASIN)),MIXER);
        assertEquals(WorkFloor.Level.PLACE,best(options(TRIP,Set.of("ration"),owned,true,r)).setup());
        assertNull(option(MIXER_KIT,owned,r,3,5));
        assertEquals(WorkFloor.Level.PLACE,mixer.preview().setup());
    }
    @Test void buyFoodForTheChosenJourneyOnly(){
        var r=FieldRation.RUIN;
        var s=stock(Map.of(FieldRation.WRAP,1,r.hand,1),Map.of());
        assertNull(option(BERRIES,s,r,2,8));
        var can=option(APPLE,s,r,1,4);
        assertTrue(can.preview().prepared());
        var shortOfFruit=option(APPLE,s,r,20,2);
        assertEquals(2,shortOfFruit.pay().extra());
        assertEquals(can,rank(List.of(shortOfFruit,can)).get(0));
        assertNull(option(APPLE,stock(Map.of(r.item,1),Map.of()),r,1,4));
        assertNull(option(APPLE,stock(Map.of(r.food,1),Map.of()),r,1,4));
    }
    @Test void requestsAreSingleUsePrivateReplaceableAndTimeBound(){
        var a=UUID.randomUUID();var b=UUID.randomUUID();
        var shop="immersiveengineering:machinist";
        var r=new Requests();
        var part=option(PART,stock(Map.of(),Map.of()),null,1,0);
        var apple=option(APPLE,stock(Map.of(),Map.of()),FieldRation.RUIN,1,4);
        r.put(a,part,10,1);
        r.put(b,part,10,1);
        r.put(a,apple,20,1);
        assertNull(r.take(a,21,shop,2,false));
        assertNull(r.take(a,22,shop,1,true));
        assertNull(r.take(a,23,"immersiveengineering:engineer",2,true));
        assertEquals(FieldRation.RUIN,r.take(a,24,shop,2,true).meal());
        assertNull(r.take(a,25,shop,2,true));
        assertEquals(PART,r.take(b,1209,shop,2,false).offer().good());
        r.put(a,part,10,1);
        assertNull(r.take(a,1210,shop,2,true));
        r.put(a,part,10,1);
        assertNull(r.take(a,9,shop,2,true));
        r.put(a,part,10,1);r.leave(a);
        assertNull(r.take(a,11,shop,2,true));
        r.put(b,part,10,1);r.clear();
        assertNull(r.take(b,11,shop,2,true));
        assertThrows(IllegalArgumentException.class,()->r.put(a,part,10,61));
    }
    @Test void commandsReachTheSelectedRoute(){
        var tree=new com.mojang.brigadier.CommandDispatcher<net.minecraft.commands.CommandSourceStack>();
        tree.register(MidDesk.commands());
        for(String input:List.of("industry buy","industry buy part","industry buy drawing","industry buy grid",
                "trip dive buy berries","trip ruin buy apple","trip buy mixer_kit","cancel")){
            var parsed=tree.parse("mid "+input,(net.minecraft.commands.CommandSourceStack)null);
            assertFalse(parsed.getReader().canRead(),input);
            assertNotNull(parsed.getContext().getCommand(),input);
        }
    }
}
