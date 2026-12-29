package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static dev.expedition.exchange.FactoryPlan.*;
import static dev.expedition.exchange.PlantPlan.*;
import static org.junit.jupiter.api.Assertions.*;

class PlantPlanTest {
    static final Routes book=new WirePlanTest.Electrical(){
        @Override public Rule standard(String id){
            return PARTS.containsKey(id)?PARTS.get(id).bench():super.standard(id);
        }
    };
    private static Batch job(Bill bill,String id){
        return bill.jobs().stream().filter(j->j.product().equals(IE+id)).findFirst().orElseThrow();
    }
    @Test void everySiteAndLineQuotesAtLimitAndStockCancelsExactly(){
        assertEquals(22,SITES.size());
        assertEquals(17,PARTS.size());
        assertEquals(17,ORDER.size());
        assertTrue(Collections.disjoint(MachinePlan.ALL.keySet(),PARTS.keySet()));
        for(var key:new TreeSet<String>(SITES.keySet()))check(key);
        LINES.keySet().forEach(PlantPlanTest::check);
        assertThrows(IllegalArgumentException.class,()->blocks("fuel",0));
        assertThrows(IllegalArgumentException.class,()->blocks("steel",65));
        assertThrows(IllegalArgumentException.class,()->blocks("other",1));
    }
    private static void check(String key){
        var goal=blocks(key,LIMIT);
        var all=plan(goal,Map.of(),book,false);
        assertFalse(all.jobs().isEmpty(),key);
        assertTrue(all.raw().keySet().stream().noneMatch(PARTS::containsKey),key);
        assertEquals(all.jobs().size(),all.jobs().stream().map(Batch::product).distinct().count());
        var ready=plan(goal,goal,book,false);
        assertEquals(goal,ready.consumed());
        assertTrue(ready.jobs().isEmpty() && ready.raw().isEmpty());
    }
    @Test void fullExcavatorIsNotAThirdAssembly(){
        var full=blocks("excavator_full",1);
        assertEquals(SITES.get("excavator_full").blocks(),full);
        assertEquals(68,full.values().stream().mapToInt(i->i).sum());
        assertEquals(26,full.get(IE+"steel_scaffolding_standard"));
        var s=SITES.get("excavator");
        assertTrue(s.matches(3,3,6,s.blocks()));
        assertFalse(s.matches(3,3,6,full));
        assertFalse(s.matches(6,3,3,s.blocks()));
    }
    @Test void wholeBatchesShareRadiatorsAndEmptyBucketsCanBeRefilled(){
        var single=plan(blocks("diesel_generator",1),Map.of(),book,false);
        assertEquals(3,job(single,"radiator").runs());
        assertEquals(3,job(single,"radiator").spare());
        assertEquals(3,single.raw().get(V+"water_bucket").missing());
        var two=plan(blocks("diesel_generator",2),Map.of(IE+"radiator",2,V+"water_bucket",1),book,false);
        assertEquals(4,job(two,"radiator").runs());
        assertEquals(0,job(two,"radiator").spare());
        assertEquals(3,two.raw().get(V+"water_bucket").missing());
    }
    @Test void biodieselAndWorkshopShareSubassembliesBeforeRounding(){
        var fuel=plan(blocks("fuel",1),Map.of(),book,false);
        assertEquals(1,job(fuel,"rs_engineering").runs());
        assertEquals(2,job(fuel,"slab_treated_wood_horizontal").runs());
        assertEquals(4,job(fuel,"wooden_barrel").runs());
        assertEquals(2,job(fuel,"light_engineering").spare());
        var shop=plan(blocks("shop",1),Map.of(),book,false);
        assertEquals(1,job(shop,"rs_engineering").runs());
        assertEquals(1,job(shop,"heavy_engineering").runs());
    }
    @Test void coldUpgradeReusesBricksButNotTheirSteelPlates(){
        var old=blocks("blast_furnace",1);
        var upgrade=blocks("improved_blast_furnace",1);
        var bill=plan(upgrade,old,book,false);
        assertEquals(old,bill.consumed());
        assertEquals(27,job(bill,"blastbrick_reinforced").runs());
        assertTrue(bill.jobs().stream().noneMatch(j->j.product().equals(IE+"blastbrick")));
        var change=move(upgrade,blocks("arcfurnace",1));
        assertEquals(Map.of(IE+"blastbrick_reinforced",27),change.used());
        assertEquals(Map.of(V+"hopper",1),change.excess());
        assertFalse(change.missing().containsKey(IE+"blastbrick_reinforced"));
    }
    @Test void salvageRequiresAnAllowedRecipeAndNeverExpandsTheReturnTwice(){
        var arc=blocks("arcfurnace",1);
        assertEquals(arc,strip(arc,Set.of()).intact());
        var salvage=strip(arc,arc.keySet());
        assertEquals(27+10+5,salvage.wear());
        assertEquals(Map.of(IE+"blastbrick",27,MachinePlan.IRON,10,MachinePlan.STEEL,5),salvage.parts());
        assertTrue(salvage.intact().containsKey(IE+"storage_steel"));
        assertFalse(salvage.intact().containsKey(IE+"blastbrick_reinforced"));
    }
    @Test void allPairsConserveOldAndNewBlocksSeparately(){
        for(var from:SITES.values())for(var to:SITES.values()){
            var change=move(from.blocks(),to.blocks());
            var left=new TreeMap<>(change.used());
            var target=new TreeMap<>(change.used());
            change.excess().forEach((id,n)->left.merge(id,n,Integer::sum));
            change.missing().forEach((id,n)->target.merge(id,n,Integer::sum));
            assertEquals(from.blocks(),left);
            assertEquals(to.blocks(),target);
        }
    }
}
