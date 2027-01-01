package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.WorkshopQuote.*;
import static dev.expedition.exchange.SupplyChoice.*;
import static dev.expedition.exchange.ForgePlan.*;

class SupplyChoiceTest {
    private static final String JOB="immersiveengineering:machinist";
    @Test void realProfessionUsesNamespace(){
        assertTrue(MidReserve.outfitter("immersiveengineering:outfitter"));
        assertFalse(MidReserve.outfitter("outfitter"));
        assertFalse(MidReserve.outfitter("other:outfitter"));
        assertTrue(WheelOrder.LOT.matches(JOB,3));
        assertFalse(WheelOrder.LOT.matches("machinist",5));
    }
    @Test void discountsRestockAndInvalidOffers(){
        assertEquals(new Offer(2,1),terms(2,1,2,false));
        assertEquals(new Offer(5,0),terms(5,2,2,true));
        assertEquals(new Offer(3,2),terms(3,0,2,false));
        assertNull(terms(1,0,2,false));
        assertNull(terms(2,0,3,false));
        assertNull(terms(2,-1,2,false));
        assertNull(terms(2,3,2,true));
    }
    @Test void eachVisitUsesOnlyItsOwnFreshQuery(){
        var visits=new Requests<Object>();
        Object a=new String("same"),b=new String("same");
        var target=new Target("fill","both");
        visits.put(a,target,10,1);
        assertNull(visits.take(b,11,JOB,5));
        assertNull(visits.take(a,12,JOB,2));
        assertNull(visits.take(a,13,"other:machinist",5));
        assertEquals(target,visits.take(a,1209,JOB,3));
        assertNull(visits.take(a,1209,JOB,3));
        visits.put(a,target,100,1);
        assertNull(visits.take(a,1300,JOB,4));
        visits.put(a,target,100,1);
        assertNull(visits.take(a,99,JOB,4));
        visits.put(a,target,100,1);
        visits.put(b,target,101,1);
        visits.leave(a);
        assertNull(visits.take(a,102,JOB,4));
        visits.reset();
        assertNull(visits.take(b,102,JOB,4));
    }
    @Test void oneAffordableCommissionBridgesAnActualGap(){
        var stock=new PrecisionPlan.Stock(2,0,10,10,0,3,0,2);
        var discount=choose(1,.8,stock,new Offer(2,1));
        assertEquals(0,discount.own().canStart());
        assertEquals(2,discount.best().canStart());
        assertEquals(.96,discount.best().chance(),1e-7);
        assertTrue(discount.improves());
        for(var ask:Arrays.asList(null,new Offer(2,0),new Offer(3,2))){
            var unable=choose(1,.8,stock,ask);
            assertFalse(unable.improves());
            assertEquals(0,unable.best().bill().lots());
        }
    }
    @Test void fullStockFavorsSelfSupplyAndMissingAlloyBlocksOrders(){
        var good=new PrecisionPlan.Stock(2,0,0,10,20,6,30,6);
        var plan=choose(1,.8,good,new Offer(2,2));
        assertEquals(0,plan.best().bill().lots());
        assertEquals(2,plan.best().canStart());
        var bad=new PrecisionPlan.Stock(2,0,0,10,0,2,0,64);
        assertFalse(choose(1,.8,bad,new Offer(2,2)).improves());
        assertNull(choose(0,.8,bad,null));
        assertNull(choose(257,.8,bad,null));
    }
    @Test void neverInventTicketsOrRaiseChanceFromPartialRuns(){
        for(int stock=0;stock<=2;stock++)for(int price=2;price<=5;price++)for(int emeralds=0;emeralds<=10;emeralds++){
            var s=new PrecisionPlan.Stock(4,0,0,10,0,6,10,emeralds);
            var choice=choose(2,.8,s,new Offer(price,stock));
            var b=choice.best();
            assertTrue(b.bill().lots()<=stock && b.bill().emeralds()<=emeralds);
            assertTrue(b.canStart()<=2 && b.canStart()>=choice.own().canStart());
            assertTrue(b.chance()<=.64000001);
        }
    }
    private static Plan plan(int count,int stones,int missing){
        return new Plan(0,0,Map.of(),Map.of(MECHANISM,new Use(0,count,0,1,1)),missing,stones);
    }
    @Test void compareAlternateShelvesWithoutRaidingTheLastStone(){
        var chosen=plan(2,0,1);
        var options=List.of(chosen,plan(0,1,1),plan(1,0,4),plan(1,0,2));
        assertEquals(3,conserve(options,chosen));
        assertEquals(1,saved(options.get(3),chosen));
        assertEquals(-1,conserve(options,plan(0,0,10)));
    }
    @Test void cannotStartWithoutPlatesEvenIfTheTraderCanSupplyEverythingElse(){
        var stuck=new PrecisionPlan.Stock(0,0,10,10,0,3,0,3);
        var choice=choose(1,.8,stuck,new Offer(3,1));
        assertEquals(0,choice.best().canStart());
        assertFalse(choice.improves());
    }
    @Test void stockAssignedToForgeAndItsIntermediatesIsSpentExactlyOnce(){
        var needs=Map.of(TYRIAN,new Use(4,0,1,0,2),CRIMSON,new Use(1,2,0,0,2),
                MECHANISM,new Use(1,1,0,1,5),MasterGoods.SHEET,new Use(1,0,0,0,1));
        var request=new Plan(0,0,Map.of(),needs,0,0);
        var bag=Map.of(TYRIAN,2,CRIMSON,2,MECHANISM,5,MasterGoods.SHEET,1,MasterGoods.ENDER,1);
        var allocation=ForgeSupply.allocate(request,bag,step->List.of(new ForgeSupply.Machine("工业",0,0)));
        var prep=allocation.estimate();
        assertEquals(Map.of(TYRIAN,2,CRIMSON,2,MECHANISM,3,MasterGoods.SHEET,1,MasterGoods.ENDER,1),allocation.used());
        assertEquals(8,shortages(prep).get("silentgear:crimson_iron_ingot"));
        var share=MasterPlan.shared(Set.of("alloy","sheet","woven","focus"),planned(prep));
        assertEquals(Map.of("alloy",CRIMSON,"sheet",MasterGoods.SHEET),share);
        assertTrue(MasterPlan.shared(Set.of("focus"),planned(prep)).isEmpty());
        var held=new HashMap<>(allocation.used());
        assertEquals(0,MasterPlan.remaining(held,MECHANISM,2));
        assertEquals(2,MasterPlan.remaining(held,MECHANISM,3));
        assertEquals(0,MasterPlan.remaining(held,MasterGoods.ENDER,1));
        assertEquals(1,MasterPlan.remaining(held,MasterGoods.ENDER,1));
        assertEquals(1,allocation.used().get(MasterGoods.ENDER));
        var off=ForgeSupply.allocate(request,bag,step->List.of());
        assertFalse(off.used().containsKey(MasterGoods.ENDER));
        assertEquals(3,shortages(off.estimate()).get(TYRIAN));
        assertTrue(destinations(Set.of(ForgeSupply.SHELL)).isEmpty());
    }
    @Test void oreAndAlloyComeFromTheActualBatchPlan(){
        var request=new Plan(0,0,Map.of(),Map.of(
            ForgeGuide.INGOT,new Use(5,0,0,0,3),TYRIAN,new Use(1,0,1,0,0),
            CRIMSON,new Use(1,2,0,0,3)),6,0);
        var prep=ForgeSupply.expand(request,Map.of(ForgeGuide.INGOT,3,CRIMSON,3,ForgeSupply.ORE,1),
            step->List.of(new ForgeSupply.Machine("工坊",0,0)));
        assertEquals(1,shortages(prep).get(ForgeSupply.ORE));
        assertEquals(4,shortages(prep).get("silentgear:crimson_iron_ingot"));
        assertTrue(planned(prep).containsAll(Set.of(ForgeSupply.AZURE,CRIMSON,TYRIAN)));
        assertTrue(destinations(shortages(prep).keySet()).stream().anyMatch(s->s.contains("以太矿")));
        assertTrue(destinations(Set.of()).isEmpty());
    }
}
