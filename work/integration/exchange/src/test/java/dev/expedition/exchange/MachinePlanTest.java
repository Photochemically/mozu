package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.FactoryPlan.*;
import static dev.expedition.exchange.FactoryPlanTest.*;
import static dev.expedition.exchange.MachinePlan.*;

class MachinePlanTest {
    static final String COPPER="#forge:ingots/copper", PIPE=IE+"fluid_pipe", PUMP=IE+"fluid_pump",
        HEAT=IE+"thermoelectric_generator", COIL=IE+"coil_lv", MOTOR=IE+"dynamo";
    static final Routes shop=new WirePlanTest.Electrical(){
        @Override public Rule standard(String id){
            if(id.equals(IRON)||id.equals(STEEL))return rule(1,in(plate(id.equals(IRON)?"iron":"steel"),2),in(COPPER,1));
            return super.standard(id);
        }
        @Override public Rule alternate(String id,String key){
            if(id.equals(IRON)||id.equals(STEEL)){
                if(key.equals(TABLE))return ALL.get(id).bench();
                if(key.equals(CRAFTER))return rule(1,in(plate(id.equals(IRON)?"iron":"steel"),3),in(COPPER,1));
                if(key.equals(GRAIN))return rule(1,in(id.equals(IRON)?IRON_BITS:IE+"nugget_steel",18),in(COPPER,1));
            }
            if(id.equals(BELT)&&key.equals(WirePlan.FABRIC))return rule(8,in(key,3),in("#forge:ingots/iron",2),in(RED,1));
            return super.alternate(id,key);
        }
        @Override public boolean accepts(String key,String id){
            return key.equals(COPPER)&&id.equals(CU) || super.accepts(key,id);
        }
    };
    private static Bill kit(String key){return plan(kits(key),Map.of(),shop,false);}
    @Test void signaturesAreUniqueBoundedAndTopologicallyOrdered(){
        assertEquals(59,ALL.size());
        assertEquals(59,ORDER.stream().distinct().count());
        assertEquals(59,ALL.values().stream().map(Machine::command).distinct().count());
        assertEquals(25,ALL.values().stream().filter(m->m.part()!=null).count());
        assertFalse(ALL.containsKey(C+"creative_motor"));
        for(var m:ALL.values()){
            for(var key:m.inputs().keySet())if(ALL.containsKey(bind(key)))assertTrue(ORDER.indexOf(m.id())<ORDER.indexOf(bind(key)));
            assertDoesNotThrow(()->plan(Map.of(m.id(),256),Map.of(),shop,false));
        }
        var loop=new Machine("x","x","r",1,1,1,Map.of("x",1),null,0);
        assertThrows(IllegalArgumentException.class,()->ordered(Map.of("x",loop)));
        assertThrows(IllegalArgumentException.class,()->new Machine("x","x","r",1,1,2,Map.of("y",1),"y",1));
    }
    @Test void oneBatchOfPipeServesBothPumpAndExtensions(){
        var b=kit("pump");
        assertEquals(8,made(b,PIPE));assertEquals(0,spare(b,PIPE));
        assertEquals(11,need(b,ingot("iron")));assertEquals(1,need(b,COPPER));
        var split=plan(Map.of(PUMP,1,C+"mechanical_pump",1),Map.of(PIPE,3),shop,false);
        assertEquals(0,made(split,PIPE));assertEquals(4,made(split,C+"fluid_pipe"));
        assertEquals(3,spare(split,C+"fluid_pipe"));
        assertEquals(7,spare(split,C+"shaft"));
    }
    @Test void alternateMechanicalPartsAccountForCopperAndDoNotShareInventoryBetweenQuotes(){
        var stock=Map.of(CU,1,IRON_BITS,18);
        var bench=plan(kits("pump"),stock,shop,false,Map.of(),Variant.WORKBENCH);
        var grains=plan(kits("pump"),stock,shop,false,Map.of(),Variant.GRAINS);
        // In the bench route the same 18 grains go to two plates, never also to a blueprint.
        assertEquals(12,need(plan(kits("pump"),Map.of(),shop,false,Map.of(),Variant.CRAFTER),ingot("iron")));
        assertEquals(13,need(plan(kits("pump"),Map.of(),shop,false,Map.of(),Variant.WORKBENCH),ingot("iron")));
        assertEquals(11,need(bench,ingot("iron")));assertEquals(9,need(grains,ingot("iron")));
        assertEquals(18,grains.consumed().get(IRON_BITS));assertEquals(18,bench.consumed().get(IRON_BITS));
        for(var b:List.of(bench,grains))assertEquals(1,b.consumed().get(CU));
        var heavy=plan(Map.of(IE+"heavy_engineering",4),Map.of(),shop,false,Map.of(),Variant.GRAINS);
        assertEquals(72,need(heavy,IE+"nugget_steel"));assertEquals(4,need(heavy,COPPER));
    }
    @Test void turbineModuleIsSoldInFoursAndConsumesFourMediumCoils(){
        var id=IE+"generator";
        var b=plan(Map.of(id,1),Map.of(),shop,false);
        assertEquals(4,made(b,id));assertEquals(3,spare(b,id));
        assertEquals(4,made(b,IE+"coil_mv"));assertEquals(32,made(b,WirePlan.MV));
        assertEquals(16,need(b,ingot("electrum")));assertEquals(4,need(b,ingot("steel")));
        assertEquals(1,made(b,IRON));
        assertEquals(0,made(kit("water"),id));assertEquals(4,made(kit("water"),IE+"waterwheel_segment"));
        assertEquals(8,made(kit("wind"),IE+"windmill_blade"));
        assertEquals(384,need(kit("wind"),"#forge:fiber_hemp"));
    }
    @Test void longQuotesDisplayEachBatchOnceInProductionOrder(){
        for(var key:List.of("grid","wind","water","line","pump","chutes")){
            var bill=kit(key);
            assertTrue(bill.sections().stream().allMatch(part->!part.isEmpty() && part.size()<=3));
            assertEquals(bill.jobs(),bill.sections().stream().flatMap(List::stream).toList());
        }
        assertTrue(plan(kits("pump"),kits("pump"),shop,false).sections().isEmpty());
    }
    @Test void tierChangesShareOneBatchOfConnectors(){
        var b=kit("grid");
        assertEquals(4,made(b,IE+"connector_mv"));assertEquals(0,spare(b,IE+"connector_mv"));
        assertEquals(1,spare(b,IE+"connector_lv"));assertEquals(1,spare(b,IE+"connector_hv"));
        assertEquals(2,made(b,WirePlan.BASIC));assertEquals(4,made(kit("chutes"),C+"chute"));
    }
    @Test void leatherAndClothRoutesProduceTheSameLine(){
        var ordinary=kit("line");
        var cloth=plan(kits("line"),Map.of(),shop,false,Map.of(),Variant.BELTS);
        for(var b:List.of(ordinary,cloth)){assertEquals(16,made(b,BELT));assertEquals(0,spare(b,BELT));}
        assertEquals(6,need(ordinary,"#forge:leather"));assertEquals(0,need(cloth,"#forge:leather"));
        assertEquals(6,made(cloth,WirePlan.FABRIC)-made(ordinary,WirePlan.FABRIC));
    }
    @Test void capacitorCostsOneBucketPerUnitAndNeverPromisesSalvage(){
        var goal=new HashMap<String,Integer>();
        for(String t:List.of("lv","mv","hv")){
            String id=IE+"capacitor_"+t;
            assertNull(ALL.get(id).part());goal.put(id,2);
        }
        var b=plan(goal,Map.of(ACID,1,IE+"capacitor_lv",1),shop,false);
        assertEquals(5,need(b,ACID));assertEquals(4,b.raw().get(ACID).missing());
    }
    @Test void oneMachineOnlyAndNoCreditForUnavailableRoutes(){
        var stock=Map.of(MOTOR,16,HEAT,1);
        var old=ALL.get(MOTOR);
        var b=replace(old,ALL.get(HEAT),stock,shop,true);
        assertEquals(1,made(b.fresh(),HEAT));assertEquals(1,made(b.fresh(),COIL));
        assertEquals(0,made(b.reuse(),COIL));assertEquals(1,b.reuse().consumed().get(COIL));
        assertEquals(5,need(b.reuse(),ingot("constantan")));assertEquals(16,stock.get(MOTOR));
        assertNull(replace(old,old,stock,shop,false).reuse());assertNull(replace(old,ALL.get(PUMP),stock,shop,true).reuse());
        assertEquals(1,made(replace(old,old,stock,shop,true).reuse(),MOTOR));
    }
    @Test void exactAndTaggedCopperShareOnePool(){
        var b=plan(Map.of(MOTOR,1),Map.of(CU,4),shop,false);
        assertEquals(4,b.consumed().get(CU));assertEquals(0,b.raw().get(CU).missing());
        assertEquals(1,b.raw().get(COPPER).missing());
    }
}
