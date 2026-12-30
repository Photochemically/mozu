package dev.expedition.exchange;

import java.util.*;
import java.nio.file.*;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.HaulPlan.*;
import static dev.expedition.exchange.HaulPlan.Reason.*;
import static dev.expedition.exchange.JourneyBook.*;
import static dev.expedition.exchange.Catalog.Bundle;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.Weaves.Quality;

class HaulPlanTest {
    static final String SHARD="minecraft:prismarine_shard",CRYSTAL="minecraft:prismarine_crystals";
    static final String COAL="minecraft:coal",LAMP="minecraft:torch",PAPER="minecraft:paper";
    static Snapshot snap(Map<String,Integer> items){
        return new Snapshot(new Stock(0,0,0),-1,0,0,0,0,items);
    }
    static JourneyBook trip(Mode mode,Map<String,Integer> baseline,Map<String,Integer> end){
        return JourneyBook.start(UUID.randomUUID(),mode,false,snap(baseline)).finish(snap(end));
    }
    static Planner planner(Mode mode,Map<String,Integer> inventory){
        var counts=new HashMap<Bundle,Integer>();
        inventory.forEach((k,n)->counts.put(unit(k),n));
        return new Planner(trip(mode,Map.of(),inventory),counts,inventory);
    }
    @Test void catalogCannotTurnOnAnInvalidOrUnboundedPage()throws Exception{
        var data=JsonParser.parseString(Files.readString(Path.of(System.getProperty("modulesDir"),"field_haul.json")))
            .getAsJsonObject().getAsJsonObject("resources").getAsJsonObject("kubejs/data/expedition/expedition_exchange/haul.json");
        var departures=DepartureTest.file();
        for(int size:new int[]{5,0,7,1,6,-1}){
            data.getAsJsonArray("haul").get(0).getAsJsonObject().addProperty("pageSize",size);
            var result=Catalog.load(k->switch(k){
                case "departures" -> departures;
                case "haul" -> data;
                default -> null;
            },k->false,(k,e)->assertEquals("haul",k));
            assertTrue(result.departure().enabled());
            boolean valid=size>=1 && size<=6;
            assertEquals(valid?size:0,result.haulPage());
            assertEquals(valid?List.of():List.of("haul"),result.invalid());
        }
    }
    @Test void noLiveReceiptNoRefundAndOldStockCannotMasqueradeAsFresh(){
        var start=JourneyBook.start(UUID.randomUUID(),Mode.MINE,true,snap(Map.of(LAMP,8,COAL,16)));
        assertThrows(IllegalArgumentException.class,()->new Planner(start,Map.of(),Map.of()));
        var closed=start.refill(Map.of(LAMP,8)).finish(snap(Map.of(LAMP,19,COAL,20)));
        var before=closed.write();
        var plan=new Planner(closed,Map.of(unit(LAMP),17,unit(COAL),16),Map.of(LAMP,17,COAL,16)).finish();
        assertEquals(Map.of(LAMP,3,COAL,4),plan.gains());
        assertEquals(1,plan.raw(LAMP));
        assertEquals(0,plan.raw(COAL));
        assertEquals(before,closed.write());
        assertThrows(UnsupportedOperationException.class,()->plan.returned().clear());
    }
    @Test void offhandAndSpecialStacksNeverIncreaseTheSpendableAmount(){
        var j=trip(Mode.PATH,Map.of(),Map.of(PAPER,16,COAL,8));
        var plan=new Planner(j,Map.of(unit(PAPER),5),Map.of(PAPER,9)).finish();
        assertEquals(5,plan.raw(PAPER));
        assertEquals(4,plan.unsorted(PAPER));
        assertEquals(0,plan.total(COAL));
    }
    @Test void readySuppliesDoNotEnterTheProcessingOrTradePool(){
        String sea="minecraft:sea_lantern",food=FieldRation.DIVE.item,powder=FieldFind.DIVE.item;
        var bag=Map.of(sea,3,LAMP,5,food,4,powder,2,"minecraft:iron_nugget",16);
        var dive=planner(Mode.DIVE,bag);
        dive.packed(new Stock(5,2,2),true,true);
        assertEquals(2,dive.lamps(3,5,Set.of(Departure.Lamp.LANTERN)).lanterns());
        var plan=dive.finish();
        assertEquals(0,plan.raw(sea));
        assertEquals(2,plan.held(LAMP,LIGHT));
        assertEquals(3,plan.raw(LAMP));
        assertEquals(2,plan.raw(food));
        assertEquals(0,plan.raw(powder));
        assertEquals(0,plan.raw("minecraft:iron_nugget"));
        var land=planner(Mode.MINE,bag);
        land.packed(new Stock(4,2,2),true,true);
        var dry=land.finish();
        assertEquals(1,dry.raw(LAMP));
        assertEquals(3,dry.raw(sea));
        assertEquals(4,dry.raw(food));
        var off=planner(Mode.DIVE,bag);
        off.packed(new Stock(1,2,2),false,false);
        var unreserved=off.finish();
        assertEquals(2,unreserved.raw(sea));
        assertEquals(4,unreserved.raw(food));
        assertEquals(2,unreserved.raw(powder));
    }
    @Test void rareTreasuresNeverEnterAPaymentOrProcessingPool(){
        for(String id:List.of("minecraft:angler_pottery_sherd","minecraft:ward_armor_trim_smithing_template",
            "minecraft:heart_of_the_sea","minecraft:echo_shard","minecraft:disc_fragment_5","minecraft:music_disc_relic",
            "minecraft:sniffer_egg","minecraft:filled_map","minecraft:dragon_egg","minecraft:totem_of_undying")){
            var plan=planner(Mode.DIVE,Map.of(id,4)).finish();
            assertTrue(plan.returned().isEmpty());
            assertFalse(plan.surplus().containsKey(unit(id)));
            assertEquals(4,plan.gains().get(id));
        }
    }
    @Test void twoSitesCanShareOneSampleAndAnOldSampleDoesNotDoubleSubtract(){
        var first=planner(Mode.MINE,Map.of(PAPER,4));
        first.sample(PAPER);
        first.sample(PAPER);
        assertEquals(3,first.finish().raw(PAPER));
        var j=trip(Mode.MINE,Map.of(PAPER,1),Map.of(PAPER,5));
        var next=new Planner(j,Map.of(unit(PAPER),5),Map.of(PAPER,5));
        next.sample(PAPER);
        assertEquals(4,next.finish().raw(PAPER));
        assertEquals(1,next.finish().held(PAPER,SAMPLE));
    }
    @Test void reserveOnlyCraftableLightsBeforeSpendingShardsOnPowder(){
        var p=planner(Mode.DIVE,Map.of(SHARD,12,CRYSTAL,10));
        p.sample(CRYSTAL);
        var bill=p.lamps(2,4,Set.of(Departure.Lamp.SEA_LANTERN));
        assertEquals(1,bill.sea());
        assertEquals(1,bill.shortfall());
        var s=FieldFind.DIVE.sources.get(0);
        assertEquals(2,p.powders(2,List.of(new FieldFind.Supply(s,8,true,320))));
        var plan=p.finish();
        assertEquals(4,plan.held(SHARD,LIGHT));
        assertEquals(2,plan.held(SHARD,POWDER));
        assertEquals(6,plan.raw(SHARD));
        assertEquals(4,plan.raw(CRYSTAL));
    }
    @Test void lanternsUseOldTorchesAndCharcoalBeforeTradeCoal(){
        var p=planner(Mode.DIVE,Map.of(COAL,5,"minecraft:charcoal",1,"minecraft:stick",5,
            "minecraft:iron_nugget",56,LAMP,2));
        var bill=p.lamps(0,8,Set.of(Departure.Lamp.TORCH,Departure.Lamp.LANTERN));
        assertEquals(7,bill.lanterns());
        assertEquals(2,bill.batches());
        assertEquals(1,p.finish().held(COAL,LIGHT));
        assertEquals(2,p.finish().held(LAMP,LIGHT));
        assertEquals(0,p.finish().raw("minecraft:iron_nugget"));
        assertThrows(IllegalArgumentException.class,()->p.hold(COAL,5,LIGHT));
    }
    @Test void powderMachinesAreAlternativesAndUnconfirmedRecipesSpendNothing(){
        var s=FieldFind.DIVE.sources.get(2);
        var p=planner(Mode.DIVE,Map.of(s.id(),8));
        assertEquals(0,p.powders(2,List.of(new FieldFind.Supply(s,8,false,0))));
        var route=new FieldFind.Supply(s,8,true,1000);
        assertEquals(6,p.powders(4,List.of(route,route)));
        assertEquals(6,p.finish().raw(s.id()));
        assertThrows(IllegalArgumentException.class,()->p.powders(1,List.of(new FieldFind.Supply(FieldFind.PATH.sources.get(0),2,true,0))));
    }
    @Test void mixingAndHandCraftReserveTheSameWrapPoolAcrossUses(){
        var r=FieldRation.RUIN;
        var p=planner(r.mode,Map.of(r.food,8,r.basin,2,r.hand,4,FieldRation.WRAP,3));
        assertEquals(3,p.meals(r,3,true,true).total());
        var plan=p.finish();
        assertEquals(2,plan.held(FieldRation.WRAP,MEAL));
        assertEquals(1,plan.raw(FieldRation.WRAP));
        assertEquals(2,plan.servings(r,FieldRation.Route.MIX,r.basin));
        assertEquals(1,plan.servings(r,FieldRation.Route.HAND,r.food));
        assertEquals(0,plan.servings(r,FieldRation.Route.HAND,r.basin));
        assertTrue(plan.missing(r,FieldRation.Route.MIX,r.food).isEmpty());
        var only=planner(r.mode,Map.of(r.basin,1));
        assertEquals(0,only.meals(r,2,false,false).total());
        assertEquals(List.of(new Bundle(r.food,2),unit(FieldRation.WRAP)),only.finish().missing(r,FieldRation.Route.MIX,r.basin));
    }
    @Test void sameMaterialAcrossGradesNeverManufacturesExtraGain(){
        var rng=new Random(58);
        String id="silentgear:tyrian_steel_dust";
        for(int i=0;i<500;i++){
            int before=rng.nextInt(10)+1,after=before+rng.nextInt(10)+1;
            var j=trip(Mode.MINE,Map.of(id,before),Map.of(id,after));
            var bag=new HashMap<Bundle,Integer>();
            for(var q:List.of(Quality.NONE,Quality.C,Quality.A,Quality.S))bag.put(new Bundle(id,1,q),1+rng.nextInt(12));
            int total=bag.values().stream().mapToInt(n->n).sum();
            var plan=new Planner(j,bag,Map.of(id,total)).finish();
            assertTrue(plan.total(id)<=after-before);
            plan.returned().forEach((key,n)->assertTrue(n<=bag.get(key)-before));
        }
    }
}
