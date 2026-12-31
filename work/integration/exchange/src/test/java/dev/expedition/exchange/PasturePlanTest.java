package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.PasturePlan.*;
import static dev.expedition.exchange.PasturePlan.Herd.*;

class PasturePlanTest {
    static Group herd(int n){return new Group(n,n,0);}
    static Estimate plan(Map<Herd,Group> pens,Map<String,Integer> bag){
        var read=new HashSet<String>();
        return allocate(pens,id->{
            assertTrue(read.add(id));
            return bag.getOrDefault(id.substring("minecraft:".length()),0);
        });
    }
    @Test void ignoreCalvesLoveAndCooldownButStillShowCoats(){
        var group=Group.EMPTY.add(-1,true,true).add(10,true,true).add(0,false,true).add(0,true,false);
        assertEquals(new Group(3,1,2),group);
        var estimate=plan(Map.of(SHEEP,group),Map.of("wheat",32));
        assertEquals(0,estimate.pairs());
        assertTrue(estimate.taken().isEmpty());
        assertTrue(plan(Map.of(SHEEP,Group.EMPTY),Map.of()).groups().isEmpty());
    }
    @Test void roundRobinNeverSplitsAPairOrCombinesDifferentSpecies(){
        for(int n=0;n<=14;n++){
            var e=plan(Map.of(COW,herd(7),SHEEP,herd(7)),Map.of("wheat",n));
            assertEquals(Math.min(6,n/2),e.pairs());
            assertEquals((e.pairs()+1)/2,e.groups().get(0).pairs());
            assertEquals(e.pairs()/2,e.groups().get(1).pairs());
            assertEquals(n-e.pairs()*2,e.remaining("minecraft:wheat",n));
        }
        assertTrue(plan(Map.of(COW,herd(1),SHEEP,herd(1)),Map.of("wheat",2)).taken().isEmpty());
    }
    @Test void spareSeedsCanBeMixedWithoutSpendingTheLastTwoOrRareSeeds(){
        var bag=Map.of("pumpkin_seeds",3,"beetroot_seeds",3,"melon_seeds",2,"wheat_seeds",9,"torchflower_seeds",40);
        var e=plan(Map.of(CHICKEN,herd(8)),bag);
        assertEquals(Map.of("minecraft:pumpkin_seeds",1,"minecraft:beetroot_seeds",1),e.taken());
        assertEquals(1,e.pairs());
    }
    @Test void preferDandelionsAndBeetOverSharedRootCrops(){
        var e=plan(Map.of(RABBIT,herd(8),PIG,herd(8)),
            Map.of("golden_carrot",10,"carrot",5,"potato",5,"dandelion",1,"beetroot",1));
        assertEquals(3,e.pairs());
        assertEquals(Map.of("minecraft:dandelion",1,"minecraft:carrot",3),e.groups().get(0).feed());
        assertEquals(Map.of("minecraft:beetroot",1,"minecraft:potato",1),e.groups().get(1).feed());
        assertEquals(2,e.remaining("minecraft:carrot",5));
    }
    @Test void holdingALeadChangesOnlyTheAdvisoryBalance() throws Exception {
        var rows=FarmOrdersTest.rows();
        var bag=Map.of("minecraft:wheat_seeds",20,"minecraft:emerald",1,"minecraft:bread",4,"minecraft:potato",24);
        var ordinary=FarmOrders.plan(rows,b->bag.getOrDefault(b.item(),0));
        assertEquals(1,ordinary.get(3).batches());
        assertEquals(1,KitchenPrep.allocate(ordinary,id->bag.getOrDefault(id,0),r->true).size());
        var e=allocate(Map.of(CHICKEN,herd(2),PIG,herd(2)),id->bag.getOrDefault(id,0));
        var stock=(java.util.function.ToIntFunction<String>)(id->e.remaining(id,bag.getOrDefault(id,0)));
        var adjusted=FarmOrders.plan(rows,b->stock.applyAsInt(b.item()));
        assertEquals(2,adjusted.get(3).right());
        assertEquals(0,adjusted.get(3).batches());
        assertTrue(KitchenPrep.allocate(adjusted,stock,r->true).isEmpty());
        assertEquals(20,bag.get("minecraft:wheat_seeds"));
    }
    @Test void reserveIsNotChargedTwiceAtExactThreshold() throws Exception {
        var bag=Map.of("minecraft:wheat_seeds",22,"minecraft:emerald",1,"minecraft:bread",4,"minecraft:potato",26);
        var e=allocate(Map.of(CHICKEN,herd(2),PIG,herd(2)),id->bag.getOrDefault(id,0));
        var stock=(java.util.function.ToIntFunction<String>)(id->e.remaining(id,bag.getOrDefault(id,0)));
        var rows=FarmOrders.plan(FarmOrdersTest.rows(),b->stock.applyAsInt(b.item()));
        assertEquals(1,rows.get(3).batches());
        assertEquals(1,KitchenPrep.allocate(rows,stock,r->true).size());
    }
    @Test void mixedRandomPensConserveStockAndRespectSpecies(){
        var random=new Random(68);
        for(int i=0;i<512;i++){
            var groups=new EnumMap<Herd,Group>(Herd.class);
            var pantry=new HashMap<String,Integer>();
            for(var h:Herd.values()){
                groups.put(h,herd(random.nextInt(45)));
                for(var id:h.foods)pantry.put(id,random.nextInt(48));
            }
            var e=allocate(groups,pantry::get);
            assertEquals(2*e.pairs(),e.taken().values().stream().mapToInt(Integer::intValue).sum());
            for(var row:e.groups()){
                assertTrue(2*row.pairs()<=row.group().ready());
                assertEquals(2*row.pairs(),row.feed().values().stream().mapToInt(Integer::intValue).sum());
                assertTrue(row.herd().foods.containsAll(row.feed().keySet()));
            }
            e.taken().forEach((id,count)->assertTrue(count+keep(id)<=pantry.get(id)));
        }
    }
}
