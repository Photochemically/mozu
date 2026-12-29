package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.FactoryPlan.*;
import static dev.expedition.exchange.FactoryPlanTest.*;
import static dev.expedition.exchange.WirePlan.*;

/** Model the actual packaged quantities, keeping optional machines out of the planner tests. */
class WirePlanTest {
    static class Electrical extends FactoryPlanTest.Book {
        @Override public Rule standard(String id){
            if(MachinePlan.ALL.containsKey(id))return MachinePlan.ALL.get(id).bench();
            var grid=assembly(id);
            if(grid!=null)return grid.rule();
            var m=metal(id);
            if(m!=null)return rule(2,in(ingot(m),1));
            if(id.equals(IE+"plate_iron") || id.equals(IE+"plate_copper"))return rule(1,in(ingot(id.substring((IE+"plate_").length())),1));
            if(id.equals(CASINGS.get(0)))return rule(1,in(TIMBER,1),in(ALLOY,1));
            if(id.equals(BASIC))return rule(1,in(SLAB,1),in("#forge:gems/quartz",1),in(WirePlan.RED,1),in(wire("electrum"),1));
            if(id.equals(ADV))return rule(1,in("#forge:plates/plastic",1),in(VACUUM,2),in(wire("aluminum"),1));
            return super.standard(id);
        }
        @Override public Rule alternate(String id,String feed){
            if(id.equals(BASIC) && feed.equals(TUBE))return mechanical().rule();
            var m=metal(id);
            if(m==null)return super.alternate(id,feed);
            if(feed.equals(CUTTER))return cut(id).rule();
            if(feed.equals(plate(m)))return rule(2,in(feed,1));
            if(scrap(m).contains(feed))return rule(2,in(feed,9));
            return null;
        }
        @Override public boolean accepts(String k,String id){
            return k.equals("#forge:wires/electrum") && id.equals(wire("electrum")) || super.accepts(k,id);
        }
    }
    static final Electrical live=new Electrical();
    private static Bill bill(String item,int n){
        return plan(Map.of(item,n),Map.of(),live,false);
    }
    @Test void allFiveMetalsSeparateDirectWirePressSawHandAndArc(){
        for(var m:WirePlan.METALS){
            String w=wire(m),bits=scrap(m).get(0);
            assertTrue(RoutePlan.of(bits).wire());
            assertEquals(w,RoutePlan.of(sheet(m)).wires());
            assertEquals(0.5,ArcRates.lookup(IE+"recycling/wire_"+m).amount());
            assertEquals(2,need(bill(w,3),ingot(m)));
            var byHand=plan(Map.of(w,3),Map.of(sheet(m),1),live,false,Map.of(),Variant.HAND);
            assertEquals(2,need(byHand,ingot(m)));
            assertEquals(0,spare(byHand,w));
            assertTrue(cut(w).rule().ways().get(0).cost(3).contains("3 点"));
            assertEquals(1,byHand.consumed().get(sheet(m)));
            var saw=plan(Map.of(w,3),Map.of(sheet(m),1,bits,9),live,false);
            assertEquals(Map.of(sheet(m),1,bits,9),saw.consumed());
            assertEquals(1,spare(saw,w));
            assertEquals(0,need(saw,ingot(m)));
        }
        assertNull(metal(IE+"wire_iron"));
        assertNull(stripped(SIGNAL));
        assertNull(cut(HV));
    }
    @Test void coilBlocksAndLooseWireShareRunsAndPreserveAnOddLeftover(){
        var b=plan(Map.of(IE+"coil_hv",1,HV,1,wire("steel"),1),Map.of(),live,false);
        assertEquals(3,spare(b,HV));
        assertEquals(3,need(b,ROD));
        assertEquals(1,need(b,"#forge:ingots/iron"));
        assertEquals(4,need(b,ingot("steel")));
        assertEquals(1,spare(b,wire("steel")));
        assertEquals(3,need(b,ingot("aluminum")));
        var signal=bill(SIGNAL,4);
        assertEquals(1,need(signal,ingot("aluminum")));
        assertEquals(2,need(signal,WirePlan.RED));
    }
    @Test void splitCopperGrainsAndReservedPlatesCannotBothBecomeWire(){
        var pair=scrap("copper");
        var b=plan(Map.of(WIRE,3,plate("copper"),1,pair.get(0),2),
            Map.of(sheet("copper"),1,pair.get(0),10,pair.get(1),8),live,false);
        assertEquals(2,need(b,CU));
        assertEquals(Map.of(sheet("copper"),1,pair.get(0),2),b.consumed());
        assertEquals(1,spare(b,WIRE));
    }
    @Test void insulationConsumesFiveFabricsPerFourAndNeverInventsReturns(){
        for(String item:List.of(LV,MV)){
            var id=item+"_ins";
            assertEquals(item,cut(id).product());
            assertEquals(List.of(in(id,1)),cut(id).rule().inputs());
            var b=plan(Map.of(id,6),Map.of(id,1,item,4,FABRIC,7),live,false);
            assertEquals(3,spare(b,id));
            assertEquals(4,made(b,item));
            assertEquals(24,need(b,"#forge:fiber_hemp"));
            assertEquals(4,need(b,ROD));
            assertEquals(2,need(b,ingot(item.equals(LV)?"copper":"electrum")));
            assertEquals(7,b.consumed().get(FABRIC));
        }
    }
    @Test void componentBlueprintAndCrafterAreSeparateChoices(){
        var standard=bill(BASIC,2);
        var powered=plan(Map.of(BASIC,2),Map.of(),live,false,Map.of(),Variant.MECHANICAL);
        assertEquals(2,need(standard,WirePlan.RED));
        assertEquals(16,need(powered,WirePlan.RED));
        assertEquals(0,made(standard,TUBE));
        assertEquals(2,made(powered,TUBE));
        assertEquals(2,need(powered,ingot("iron")));
        for(var b:List.of(standard,powered)){
            assertEquals(2,need(b,SLAB));
            assertEquals(1,need(b,ingot("electrum")));
            assertEquals(0,made(b,VACUUM));
        }
        var advanced=plan(Map.of(ADV,2),Map.of(TUBE,5),live,false);
        assertEquals(0,advanced.consumed().size());
        assertEquals(2,spare(advanced,VACUUM));
        assertEquals(1,need(advanced,ingot("aluminum")));
        assertEquals(2,need(advanced,ingot("nickel")));
        assertEquals(1,need(advanced,CU));
    }
    @Test void marketFeeAndGrainsAreReservedBeforeContinuingProduction() throws Exception {
        var supply=FactorySupply.active(WireMarketTest.catalog().orders(),live);
        var w=wire("electrum");
        assertEquals(4,supply.get(w).limit());
        var b=plan(Map.of(MV,12),Map.of(IE+"nugget_electrum",45),live,false,supply);
        assertEquals(12,made(b,w));
        assertEquals(4,need(b,Catalog.CURRENCY));
        assertEquals(45,b.consumed().get(IE+"nugget_electrum"));
        assertEquals(1,need(b,ingot("electrum")));
    }
    @Test void completeStockAlwaysWinsAndUnsupportedRecipesStayUnresolved(){
        for(String id:ASSEMBLIES){
            var b=plan(Map.of(id,8),Map.of(id,8),live,false);
            assertTrue(b.jobs().isEmpty());
            assertTrue(b.raw().isEmpty());
        }
        var unknown=new Electrical(){
            @Override public Rule standard(String id){return id.equals(wire("steel"))?null:super.standard(id);}
        };
        assertEquals(2,need(plan(Map.of(HV,1),Map.of(),unknown,false),wire("steel")));
    }
}
