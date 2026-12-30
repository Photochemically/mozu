package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.HaulPlan.Reason.*;
import static dev.expedition.exchange.HaulPlanTest.planner;
import static dev.expedition.exchange.ProvisionOrderTest.*;
import static dev.expedition.exchange.FieldRation.WRAP;
import static dev.expedition.exchange.JourneyBook.Stock;
import static dev.expedition.exchange.TravelRecord.Focus;

class ResupplyPlanTest {
    static final Stock NONE=new Stock(0,0,0);

    @Test void productionAndTwoRequestSizesRespectEachFocus(){
        var raw=Map.of("minecraft:coal",1,"minecraft:stick",1,FieldFind.RUIN.sources.get(0).id(),3);
        for(var focus:Focus.values())for(int field:new int[]{0,1}){
            var plan=new PackingPlan(Mode.RUIN,false,focus,field,0,0,false,false,false);
            var target=plan.target(new Stock(8,2,4));
            var p=planner(Mode.RUIN,raw);
            var bill=ResupplyPlan.reserve(Mode.RUIN,target,new Stock(2,1,0),p,active(Mode.RUIN));
            boolean powder=focus==Focus.ALL || field>0 && focus!=Focus.WILD && focus!=Focus.LIMBO;
            assertEquals(new Stock(4,0,powder?3:0),bill.make());
            assertEquals(new Stock(2,1,powder?1:0),bill.gaps(false));
            assertEquals(new Stock(6,1,powder?4:0),bill.gaps(true));
            assertEquals(powder?0:3,p.finish().raw("minecraft:brick"));
        }
    }
    @Test void oneSpecimenAndOneLampBeforeGrindingNoDoubleSale(){
        var p=planner(Mode.DIVE,Map.of(SHARD,6,CRYSTAL,5));
        p.sample(SHARD);
        var bill=ResupplyPlan.reserve(Mode.DIVE,new Stock(1,0,2),NONE,p,active(Mode.DIVE));
        assertEquals(new Stock(1,0,1),bill.make());
        assertEquals(new Stock(0,0,1),bill.gaps(false));
        var h=p.finish();
        assertEquals(1,h.held(SHARD,SAMPLE));
        assertEquals(4,h.held(SHARD,LIGHT));
        assertEquals(1,h.held(SHARD,POWDER));
        assertTrue(h.returned().isEmpty());
    }
    @Test void doNotProcessLastHandLightIntoADiveLamp(){
        var p=planner(Mode.DIVE,Map.of(TORCH,1,IRON,8));
        var target=new Stock(1,0,0);
        p.packed(target,true,true,true);
        var bill=ResupplyPlan.reserve(Mode.DIVE,target,NONE,p,active(Mode.DIVE));
        assertEquals(target,bill.gaps(false));
        assertEquals(1,p.finish().held(TORCH,TOOL));
    }
    @Test void partialBatchAndExistingSubstitutesDoNotAskForUnneededFinishedGoods(){
        var r=FieldRation.MINE;
        var p=planner(r.mode,Map.of(r.food,2,r.basin,1,WRAP,1,"minecraft:stick",1,"minecraft:coal",1));
        var bill=ResupplyPlan.reserve(r.mode,new Stock(8,2,2),new Stock(7,1,3),p,active(r.mode));
        assertEquals(new Stock(4,2,0),bill.make());
        assertEquals(NONE,bill.gaps(false));
        assertEquals(new Stock(1,1,0),bill.gaps(true));
        assertEquals(2,p.finish().held(r.food,MEAL));
    }
    @Test void conditionalInputsStayOutOfSaleButWarehouseDoesNotAssumeFluids(){
        for(var r:FieldRation.values()){
            var items=new HashMap<>(Map.of(r.hand,1,r.basin,1,WRAP,2,r.food,1));
            if(r.base().input()!=null)items.put(r.base().input(),2);
            var p=planner(r.mode,items);
            var bill=ResupplyPlan.reserve(r.mode,new Stock(0,3,0),NONE,p,active(r.mode));
            assertEquals(new Stock(0,1,0),bill.make());
            assertEquals(new Stock(0,2,0),bill.gaps(false));
            assertEquals(NONE,bill.afterFluid());
            var h=p.finish();
            assertEquals(1,h.held(WRAP,MEAL));
            assertEquals(1,h.held(WRAP,FLUID));
            assertEquals(1,h.held(r.basin,FLUID));
            assertTrue(h.returned().isEmpty());
        }
    }
    @Test void unverifiedRoutesCannotSuppressRefillOrReserveMaterial(){
        var r=FieldRation.MINE;
        var items=Map.of(r.hand,1,WRAP,1,r.food,1,"minecraft:stick",1,"minecraft:coal",1,
            FieldFind.MINE.sources.get(0).id(),2);
        var p=planner(r.mode,items);
        var off=new ProvisionOrder.Routes(Set.of(),Set.of(),false,false,0,false,List.of());
        var bill=ResupplyPlan.reserve(r.mode,new Stock(4,1,2),NONE,p,off);
        assertEquals(NONE,bill.make());
        assertEquals(bill.gaps(true),bill.gaps(false));
        var haul=p.finish();
        items.forEach((id,n)->assertEquals(n,haul.raw(id)));
    }
    @Test void randomizedBalanceForAllRoutesIncludingRoundingAndSplitStocks(){
        var rng=new Random(64);
        for(var mode:Mode.values())for(int i=0;i<250;i++){
            var r=FieldRation.valueOf(mode.name());
            var ids=new HashSet<>(List.of(r.food,r.hand,r.basin,WRAP,"minecraft:coal","minecraft:stick",
                TORCH,SHARD,IRON,CRYSTAL,"minecraft:glowstone_dust"));
            if(r.base().input()!=null)ids.add(r.base().input());
            for(var src:FieldFind.valueOf(mode.name()).sources)ids.add(src.id());
            var raw=new TreeMap<String,Integer>();
            ids.forEach(id->raw.put(id,1+rng.nextInt(10)));
            var p=planner(mode,raw);
            var target=new Stock(rng.nextInt(32),rng.nextInt(9),rng.nextInt(9));
            var ready=new Stock(rng.nextInt(12),rng.nextInt(4),rng.nextInt(4));
            var bill=ResupplyPlan.reserve(mode,target,ready,p,active(mode));
            var gaps=bill.gaps(false);
            assertEquals(bill.order().lamps.shortfall(),gaps.lights());
            assertEquals(bill.order().missingMeals,gaps.meals());
            assertEquals(Math.max(0,target.powders()-ready.powders()-bill.make().powders()),gaps.powders());
            var h=p.finish();
            raw.forEach((id,n)->{
                int dry=bill.order().assigned.get(0).getOrDefault(id,0);
                int wet=bill.order().afterFluid.get(0).getOrDefault(id,0);
                assertEquals(n,dry+wet+h.raw(id));
                assertEquals(dry,h.held(id,LIGHT)+h.held(id,MEAL)+h.held(id,POWDER));
                assertEquals(wet,h.held(id,FLUID));
            });
        }
    }
}
