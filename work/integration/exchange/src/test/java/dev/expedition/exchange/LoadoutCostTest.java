package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.RepairRoster.*;
import static dev.expedition.exchange.LoadoutReview.materials;
import static dev.expedition.exchange.LoadoutCost.*;

class LoadoutCostTest {
    static final Supply ORD=Supply.plain("test:stock");
    static final Supply GOOD=new Supply(ORD.id(),Weaves.Quality.S,-1);
    static final Maintenance.Rule BASE=new Maintenance.Rule(ORD.id(),25,250,2,2);
    static Job piece(String slot,int damage){
        return new Job(slot,1000,damage,List.of(new Route(ordinary(BASE,1000,damage,1))));
    }
    @Test void removingOneDemandAlsoChangesTheCoverageOfTheUnchangedItem(){
        var stock=Map.of(ORD,3);
        var vest=piece("chest",450);
        var before=solve(List.of(piece("feet",900),vest),stock);
        var after=solve(List.of(vest),stock);
        assertEquals(0,before.ready());
        assertEquals(1,after.ready());
        assertEquals("受损 1，可修满 1，缺 0 份",status(after));
        assertEquals("6（缺 3）",need(before.needs().get(ORD)));
        assertEquals(1,materials(before,after).size());
        assertFalse(materials(before,after).get(0).worse());
        assertTrue(materials(after,before).get(0).worse());
        assertEquals(3,stock.get(ORD));
    }
    @Test void sameIdDifferentGradesAndPartialFinishingCostsStaySeparate(){
        var grade=new Maintenance.Rule(GOOD.id(),50,500,4,1);
        var base=piece("chest",720);
        var job=new Job(base.place(),1000,720,List.of(base.choices().get(0),mixed(GOOD,grade,1,BASE,1000,720,1,false)));
        var comparison=compare(List.of(job),Map.of(ORD,1,GOOD,1));
        var before=comparison.plain();
        var after=comparison.chosen();
        assertEquals(2,materials(before,after).size());
        assertEquals(new Need(1,1),after.needs().get(ORD));
        assertEquals(new Need(1,1),after.needs().get(GOOD));
        assertEquals(34,after.fees(v->v*v).points());
        assertEquals(2,after.fees(v->v).visits());
        assertEquals(5,after.fees(v->v).peak());
    }
    @Test void sameTotalMissingButDifferentInputsRemainVisible(){
        var other=Supply.plain("test:other");
        var job=new Job("head",1000,500,List.of(new Route(vanilla(other,1000,500,0,64))));
        var from=solve(List.of(piece("head",500)),Map.of());
        var to=solve(List.of(job),Map.of());
        assertEquals(from.missing(),to.missing());
        var rows=materials(from,to);
        assertEquals(2,rows.size());
        assertEquals(other,rows.get(0).key());
        assertTrue(rows.get(0).worse());
        assertEquals(0,rows.get(1).after().units());
        assertTrue(materials(from,from).isEmpty());
    }
    @Test void uncertainRepairsNeverBecomeFreeFullRepairs(){
        var plan=solve(List.of(new Job("unknown",500,400,List.of())),Map.of());
        assertEquals(1,plan.unresolved());
        assertEquals(0,plan.ready());
        assertTrue(status(plan).contains("未算全 1 件"));
        assertEquals("无需上砧",price(Fees.ZERO,true,false));
        var bad=new Fees(2,7,11,-1);
        assertTrue(price(bad,true,false).contains("点数待核"));
        assertTrue(price(bad,false,false).contains("11 级"));
        assertTrue(price(bad,true,true).contains("创造免经验"));
    }
    @Test void sameKitIdStillHasPhysicalLocations(){
        var a=new Supply("test:pouch",Weaves.Quality.NONE,2);
        var b=new Supply(a.id(),Weaves.Quality.NONE,25);
        var left=new Plan(List.of(),Map.of(a,new Need(1,1)),false);
        var right=new Plan(List.of(),Map.of(b,new Need(1,1)),false);
        assertEquals(2,materials(left,right).size());
        assertNotEquals(a,b);
    }
}
