package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.FactoryPlan.*;

class FactoryPlanTest {
    static final String CU=ingot("copper"), ZN=ingot("zinc"), LOG=V+"stripped_oak_log", WOOD=V+"stripped_birch_wood";
    static final String CASE=CASINGS.get(1), BITS=C+"brass_nugget", RED="#forge:dusts/redstone";
    static Input in(String key,int n){return new Input(key,n);}
    static Rule rule(int n,Input... feeds){return new Rule(n,List.of(feeds),List.of(new Method("work")));}
    static class Book implements Routes {
        @Override public Rule standard(String id){
            if(id.equals(CASE))return rule(1,in(TIMBER,1),in(BRASS,1));
            for(var m:METALS)if(id.equals(plate(m)) || id.equals(sheet(m)))return rule(1,in(ingot(m),1));
            return switch(id){
                case ADV->rule(1,in("#forge:plates/plastic",1),in(VACUUM,2),in("#forge:wires/aluminum",1));
                case VACUUM->rule(3,in(GLASS,1),in(plate("nickel"),1),in(WIRE,1),in(RED,1));
                case WIRE->rule(2,in(CU,1));
                case TUBE->rule(1,in(POLISHED,1),in(plate("iron"),1));
                case POLISHED->rule(1,in(ROSE,1));
                case ROSE->rule(1,in("#forge:gems/quartz",1),in(RED,8));
                case BRASS->rule(2,in(CU,1),in(ZN,1));
                case WHISK->rule(1,in(ALLOY,2),in(plate("iron"),5));
                default->null;
            };
        }
        @Override public Rule alternate(String id,String feed){
            if(id.equals(TUBE))return rule(3,in(IRON_BITS,27),in(POLISHED,3));
            if(id.equals(WHISK))return rule(1,in(IRON_BITS,45),in(ALLOY,2));
            if(id.equals(WIRE))return rule(2,in(plate("copper"),1));
            return rule(1,in(feed,9));
        }
        @Override public boolean accepts(String key,String id){
            if(key.equals(TIMBER))return id.equals(LOG)||id.equals(WOOD);
            return METALS.stream().anyMatch(m->key.equals(plate(m)) && (id.equals(sheet(m)) || id.equals(IE+"plate_"+m)));
        }
    }
    static final Book book=new Book();
    static int made(Bill bill,String id){
        return bill.jobs().stream().filter(j->j.product().equals(id)).mapToInt(j->j.runs()*j.rule().output()).sum();
    }
    static int spare(Bill bill,String id){
        return bill.jobs().stream().filter(j->j.product().equals(id)).mapToInt(Batch::spare).sum();
    }
    static int need(Bill b,String id){return b.raw().getOrDefault(id,new Stock(0,0)).need();}
    @Test void armUsesFourBrassIngotsOnlyWhenThereIsNoPriorStock(){
        var bill=plan(Map.of(CASE,1,plate("brass"),3),Map.of(),book,false);
        assertEquals(4,made(bill,BRASS));
        assertEquals(2,need(bill,CU));
        assertEquals(2,need(bill,ZN));
        assertEquals(1,need(bill,TIMBER));
        assertEquals(BRASS,bill.jobs().get(0).product());
    }
    @Test void mixedCasingsAndPlateOrdersCombineBeforeRoundingBrass(){
        for(int cases=0;cases<=3;cases++)for(int sheets=0;sheets<=5;sheets++)
        for(int bits=0;bits<=46;bits++)for(int ingots=0;ingots<=9;ingots++){
            var stock=Map.of(CASE,cases,sheet("brass"),sheets,BITS,bits,BRASS,ingots);
            var bill=plan(Map.of(CASE,3,plate("brass"),5),stock,book,false);
            int stamps=Math.min(5-sheets,bits/9);
            int remaining=Math.max(0,3-cases+5-sheets-stamps-ingots);
            assertEquals((remaining+1)/2,need(bill,CU));
            assertEquals(need(bill,CU),need(bill,ZN));
            assertEquals(remaining%2,spare(bill,BRASS));
            assertEquals(stamps*9,bill.consumed().getOrDefault(BITS,0));
            assertEquals(5-sheets,made(bill,plate("brass")));
            bill.consumed().forEach((key,n)->assertTrue(n<=stock.getOrDefault(key,0)));
        }
    }
    @Test void separateApplicationInputsAcceptBothTimbersAndIgnorePlanks(){
        var bill=plan(Map.of(CASE,3),Map.of(LOG,1,WOOD,1,V+"oak_planks",64,sheet("brass"),64),book,false);
        assertEquals(new Stock(3,2),bill.raw().get(TIMBER));
        assertEquals(Map.of(LOG,1,WOOD,1),bill.consumed());
        assertEquals(1,spare(bill,BRASS));
    }
    @Test void reserveExactSheetBeforeSpendingGenericPlates(){
        var goal=Map.of(sheet("iron"),1,plate("iron"),2);
        var stocked=plan(goal,Map.of(IE+"plate_iron",2,sheet("iron"),1),book,false);
        assertTrue(stocked.jobs().isEmpty());
        var exact=plan(goal,Map.of(IE+"plate_iron",3),book,false);
        assertEquals(1,made(exact,sheet("iron")));
        assertEquals(1,need(exact,ingot("iron")));
        assertEquals(2,exact.consumed().get(IE+"plate_iron"));
    }
    @Test void copperNuggetIdsCannotShareOneMoldOrGetReservedTwice(){
        var first=C+"copper_nugget";
        var second=IE+"nugget_copper";
        var goal=Map.of(plate("copper"),3,sheet("copper"),1);
        var bill=plan(goal,Map.of(first,5,second,4),book,false);
        assertEquals(4,need(bill,CU));
        assertTrue(bill.consumed().isEmpty());
        var split=plan(goal,Map.of(first,11,second,18),book,false);
        assertEquals(1,need(split,CU));
        assertEquals(Map.of(first,9,second,18),split.consumed());
    }
    @Test void pressWillNotTakeIronGrainsAlreadyPromisedToTheBlueprint(){
        var goal=Map.of(TUBE,3,plate("iron"),1);
        var low=plan(goal,Map.of(IRON_BITS,27),book,true);
        assertEquals(1,need(low,ingot("iron")));
        assertEquals(27,need(low,IRON_BITS));
        var exact=plan(goal,Map.of(IRON_BITS,36),book,true);
        assertEquals(0,need(exact,ingot("iron")));
        assertEquals(36,exact.consumed().get(IRON_BITS));
    }
    @Test void workshopOrderUsesOnlyMissingTubesAndReturnsWholeBlueprintSurplus(){
        var bag=Map.of(TUBE,1,POLISHED,1,ROSE,1,VACUUM,9,IRON_BITS,27);
        var normal=plan(Map.of(TUBE,3),bag,book,false);
        var bulk=plan(Map.of(TUBE,3),bag,book,true);
        assertEquals(2,made(normal,TUBE));
        assertEquals(18,need(normal,IRON_BITS));
        assertEquals(0,need(normal,RED));
        assertEquals(3,made(bulk,TUBE));
        assertEquals(1,spare(bulk,TUBE));
        assertEquals(8,need(bulk,RED));
        assertFalse(bulk.consumed().containsKey(VACUUM));
        assertEquals(27,bag.get(IRON_BITS));
    }
    @Test void advancedElectronicsNeverUseCreateTubesOrCheapQuartz(){
        var empty=plan(Map.of(ADV,2),Map.of(TUBE,6,POLISHED,8),book,false);
        assertEquals(6,made(empty,VACUUM));
        assertEquals(2,spare(empty,VACUUM));
        assertEquals(2,need(empty,ingot("nickel")));
        assertEquals(2,need(empty,GLASS));
        assertEquals(2,need(empty,RED));
        assertEquals(1,need(empty,CU));
        assertTrue(empty.consumed().isEmpty());
        var some=plan(Map.of(ADV,2),Map.of(ADV,1,VACUUM,2),book,false);
        assertEquals(0,made(some,VACUUM));
        assertEquals(1,made(some,ADV));
    }
    @Test void sawOnlyUsesUnclaimedCopperPlatesThenSwitchesToWireDie(){
        var b=plan(Map.of(plate("copper"),1,WIRE,5),Map.of(sheet("copper"),2),book,false);
        assertEquals(2,need(b,CU));
        assertEquals(6,made(b,WIRE));
        assertEquals(1,spare(b,WIRE));
        assertEquals(2,b.consumed().get(sheet("copper")));
    }
    @Test void closedOrChangedRoutesKeepTheUnresolvedItemVisible(){
        var off=new Book(){
            @Override public Rule standard(String id){return id.equals(BRASS)?null:super.standard(id);}
            @Override public Rule alternate(String id,String feed){return null;}
        };
        var b=plan(Map.of(CASE,1,plate("brass"),3),Map.of(BITS,36,BRASS,1),off,false);
        assertEquals(3,b.raw().get(BRASS).missing());
        assertFalse(b.consumed().containsKey(BITS));
        assertEquals(0,need(b,CU));
        assertEquals(plan(Map.of(TUBE,2),Map.of(),off,false),plan(Map.of(TUBE,2),Map.of(),off,true));
    }
    @Test void mechanicalAndManualAlternativesNeverMultiplyYield(){
        var stamp=new Method("die",2401,60);
        assertEquals("die 7200 FE / 180 配方刻",stamp.cost(3));
        var options=new Book(){
            @Override public Rule standard(String id){
                return new Rule(1,List.of(in(ingot("gold"),1)),List.of(stamp,new Method("roll"),new Method("hammer")));
            }
        };
        var b=plan(Map.of(plate("gold"),2048),Map.of(sheet("gold"),1,IE+"plate_gold",7),options,false);
        assertEquals(2040,need(b,ingot("gold")));
        assertEquals(2040,made(b,plate("gold")));
        assertEquals(1,b.jobs().size());
        assertEquals(3,b.jobs().get(0).rule().ways().size());
    }
    private static Map<String,Supply> offers() throws Exception {
        var files=ArmorWorkshopTest.files();
        var catalog=Catalog.load(files::get,files::containsKey,(n,e)->fail(n,e)).catalog();
        return FactorySupply.active(catalog.orders(),book);
    }
    @Test void realPartnersRoundUpAndCarryTheirSparesAndCombinedPrice() throws Exception {
        var offers=offers();
        assertEquals(Set.of(POLISHED,plate("iron"),plate("brass")),offers.keySet());
        var b=plan(Map.of(TUBE,3),Map.of(),book,false,offers);
        assertEquals(6,need(b,Catalog.CURRENCY));
        assertEquals(4,need(b,V+"quartz"));
        assertEquals(36,need(b,IRON_BITS));
        assertEquals(1,spare(b,POLISHED));
        assertEquals(1,spare(b,plate("iron")));
        assertEquals(0,need(b,RED));
        var one=plan(Map.of(TUBE,3),Map.of(TUBE,2,POLISHED,1),book,false,offers);
        assertEquals(1,need(one,Catalog.CURRENCY));
        assertEquals(18,need(one,IRON_BITS));
        assertEquals(0,need(one,V+"quartz"));
    }
    @Test void supplierCapFallsBackToProductionWithoutReusingPayment() throws Exception {
        var b=plan(Map.of(TUBE,12),Map.of(IRON_BITS,81),book,false,offers());
        assertEquals(14,need(b,Catalog.CURRENCY));
        assertEquals(81,need(b,IRON_BITS));
        assertEquals(3,need(b,ingot("iron")));
        assertEquals(16,need(b,RED));
        assertEquals(12,made(b,POLISHED));
        assertEquals(12,made(b,plate("iron")));
    }
    @Test void plateOrderLeavesTheCasingAndWheelCostsToBePaidSeparately() throws Exception {
        var b=plan(Map.of(plate("brass"),3,CASE,1),Map.of(BITS,36),book,false,offers());
        assertEquals(1,need(b,CU));
        assertEquals(1,need(b,ZN));
        assertEquals(1,spare(b,plate("brass")));
        assertEquals(1,spare(b,BRASS));
        assertEquals(8,FactorySupply.combinedFee(6,need(b,Catalog.CURRENCY)));
        assertThrows(IllegalArgumentException.class,()->FactorySupply.combinedFee(0,-1));
    }
    @Test void changedTagsAndUnknownOfferDoNotAdvertiseAFalseTrade() throws Exception {
        var files=ArmorWorkshopTest.files();
        var orders=Catalog.load(files::get,files::containsKey,(n,e)->fail(n,e)).catalog().orders();
        var disabled=new Book(){@Override public boolean accepts(String key,String id){return false;}};
        assertEquals(Set.of(POLISHED),FactorySupply.active(orders,disabled).keySet());
        assertTrue(FactorySupply.active(List.of(),book).isEmpty());
        var order=orders.stream().filter(o->o.result().item().equals(POLISHED)).findFirst().orElseThrow();
        var changed=new Catalog.Order(order.job(),order.level(),1,order.input(),order.result(),order.uses(),order.xp());
        assertTrue(FactorySupply.active(List.of(changed),book).isEmpty());
    }
    @Test void limitsAndEmptyJobsFailSafely(){
        assertThrows(IllegalArgumentException.class,()->plan(Map.of(TUBE,0),Map.of(),book,false));
        assertThrows(IllegalArgumentException.class,()->plan(Map.of(ADV,16385),Map.of(),book,false));
        assertThrows(IllegalArgumentException.class,()->plan(Map.of(),Map.of(CASE,-1),book,false));
        assertThrows(IllegalArgumentException.class,()->new Method("bad",2400,0));
        assertThrows(IllegalArgumentException.class,()->rule(0,in(CASE,1)));
        var b=plan(Map.of(ADV,2),Map.of(ADV,2),book,false);
        assertTrue(b.raw().isEmpty());
        assertTrue(b.jobs().isEmpty());
    }
}
