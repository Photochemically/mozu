package dev.expedition.exchange;

import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.Departure.*;
import static dev.expedition.exchange.Departure.Lamp.*;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.FieldSupplies.Gauge;

class DepartureTest {
    @Test void forgeStickAlternativeIsNarrow(){
        assertTrue(DepartureLights.woodenRod(JsonParser.parseString("{\"tag\":\"forge:rods/wooden\"}")));
        for(String other:List.of("null","[]","{}","{\"tag\":\"forge:rods\"}","{\"item\":\"forge:rods/wooden\"}",
            "{\"tag\":\"forge:rods/wooden\",\"type\":\"custom:special\"}","{\"tag\":[\"forge:rods/wooden\"]}"))
            assertFalse(DepartureLights.woodenRod(JsonParser.parseString(other)),other);
    }
    static JsonObject file()throws Exception{
        var file=Path.of(System.getProperty("modulesDir"),"field_departure.json");
        return JsonParser.parseString(Files.readString(file)).getAsJsonObject()
            .getAsJsonObject("resources").getAsJsonObject("kubejs/data/expedition/expedition_exchange/departures.json");
    }
    static Catalog.Load load(JsonElement file){
        return Catalog.load(k->k.equals("departures")?file:null,k->false,(key,e)->assertEquals("departures",key));
    }
    @Test void fourIndependentDestinationsAndTwoLengths()throws Exception{
        var loaded=load(file());
        assertTrue(loaded.invalid().isEmpty());
        assertFalse(loaded.rations() || loaded.finds());
        var config=loaded.departure();
        assertTrue(config.enabled());
        assertEquals(new Target(16,1,2),config.target(Mode.MINE,false));
        assertEquals(new Target(4,2,2),config.target(Mode.DIVE,false));
        assertEquals(new Target(12,1,2),config.target(Mode.RUIN,false));
        assertEquals(new Target(8,1,2),config.target(Mode.PATH,false));
        for(var m:Mode.values()){
            var base=config.target(m,false);
            assertEquals(new Target(base.lights()*2,base.meals()*2,base.powders()*2),config.target(m,true));
            assertFalse(DepartureDesk.title(m).isBlank());
            assertEquals(m,FieldRation.valueOf(m.name()).mode);
            assertEquals(m,FieldFind.valueOf(m.name()).mode);
        }
        assertThrows(UnsupportedOperationException.class,()->config.profiles().clear());
        assertFalse(load(null).departure().enabled());
        assertTrue(load(null).invalid().isEmpty());
    }
    @Test void reloadRejectsBadDataAndNeverKeepsTheOldValues()throws Exception{
        for(var key:List.of("missing","dup","typo","extra","lights","meals","powders","fraction","string")){
            var input=file();
            var rows=input.getAsJsonArray("departures");
            var first=rows.get(0).getAsJsonObject();
            switch(key){
                case "missing" -> rows.remove(1);
                case "dup" -> rows.set(1,first.deepCopy());
                case "typo" -> first.addProperty("mode","Dive");
                case "fraction" -> first.addProperty("powders",2.5);
                case "string" -> first.addProperty("meals","1");
                default -> first.addProperty(key,key.equals("lights")?0:99);
            }
            var loaded=load(input);
            assertFalse(loaded.departure().enabled(),key);
            assertEquals(List.of("departures"),loaded.invalid());
        }
        var custom=file();
        custom.getAsJsonArray("departures").get(0).getAsJsonObject().addProperty("lights",32);
        assertEquals(64,load(custom).departure().target(Mode.MINE,true).lights());
        assertEquals(32,load(file()).departure().target(Mode.MINE,true).lights());
    }
    @Test void exactDrinkableEffectsOnly(){
        for(var r:FieldRation.values()){
            int base=r.seconds*20;
            assertTrue(DepartureBag.isBottle(r,r.effect,r.effect,base));
            assertTrue(DepartureBag.isBottle(r,"minecraft:long_"+r.effect.substring(10),r.effect,base));
            assertFalse(DepartureBag.isBottle(r,"custom:water",r.effect,base));
            assertFalse(DepartureBag.isBottle(r,r.effect,"minecraft:instant_health",base));
            assertFalse(DepartureBag.isBottle(r,r.effect,r.effect,base-1));
        }
    }
    @Test void packEnoughWithoutWastingSingleServings(){
        var all=new FieldRation.Stock(0,4,4,2,true,true);
        assertEquals(new FieldRation.Batch(1,0),cook(all,2,1));
        assertEquals(new FieldRation.Batch(0,1),cook(all,1,2));
        assertEquals(new FieldRation.Batch(1,1),cook(all,2,3));
        assertEquals(new FieldRation.Batch(0,2),cook(all,2,4));
        assertEquals(new FieldRation.Batch(0,0),cook(all,0,4));
        assertEquals(new FieldRation.Batch(0,1),cook(new FieldRation.Stock(0,2,0,1,true,true),1,1));
    }
    @Test void foodPlanMatchesBruteForceWithFiniteIngredientsAndDisabledMachines(){
        for(int mask=0;mask<4;mask++)for(int foods=0;foods<=8;foods++)
        for(int singles=0;singles<=4;singles++)for(int doubles=0;doubles<=4;doubles++)
        for(int wraps=0;wraps<=4;wraps++)for(int need=0;need<=8;need++){
            var bag=new FieldRation.Stock(0,foods,singles,doubles,(mask&1)>0,(mask&2)>0);
            var b=cook(bag,wraps,need);
            assertTrue(b.hand()+b.mix()<=wraps && b.total()<=foods);
            assertTrue(b.hand()<=(bag.handValid()?singles:0) && b.mix()<=(bag.mixValid()?doubles:0));
            int best=0;
            for(int hand=0;hand<=(bag.handValid()?singles:0);hand++)
            for(int mix=0;mix<=(bag.mixValid()?doubles:0);mix++){
                int out=hand+2*mix;
                if(hand+mix>wraps || out>foods)continue;
                if(best<need && out>best || out>=need && out<best)best=out;
            }
            assertEquals(best,b.total());
        }
    }
    @Test void landVsWaterAndTwoStageCraft(){
        var counts=Map.of("minecraft:soul_torch",6,"minecraft:torch",1,"minecraft:coal",1,
            "minecraft:stick",1,"minecraft:iron_nugget",32,"minecraft:glowstone",1,"minecraft:redstone_torch",20);
        var bag=DepartureLights.count(counts,counts);
        assertEquals(8,bag.packed(false));
        assertEquals(1,bag.packed(true));
        var p=bag.plan(true,5,EnumSet.allOf(Lamp.class));
        assertEquals(new LightPlan(1,4,0,0,0),p);
        assertEquals(4,p.added(true));
        assertTrue(DepartureDesk.lightingBill(p).contains("铁粒 32"));
        assertEquals(new LightPlan(0,1,0,0,3),bag.plan(true,5,Set.of(LANTERN)));
        assertEquals(4,bag.plan(true,5,Set.of(TORCH)).shortfall());
        assertEquals(0,bag.plan(false,8,Set.of()).shortfall());
        assertEquals(new LightPlan(1,0,0,0,0),bag.plan(false,9,Set.of(TORCH)));
    }
    @Test void oreLampAndPowderNeverPromiseTheSameShards(){
        var bag=new Lighting(0,0,0,0,0,0,4,8,5);
        var routes=EnumSet.allOf(Lamp.class);
        var plan=bag.plan(true,2,routes);
        assertEquals(new LightPlan(0,0,1,1,0),plan);
        assertEquals(0,bag.plan(true,1,routes).reserved());
        assertEquals(0,bag.plan(true,2,Set.of(GLOWSTONE)).reserved());
        var sources=FieldFind.DIVE.sources;
        var shard=new FieldFind.Supply(sources.get(0),8,true,1600);
        var fish=new FieldFind.Supply(sources.get(1),2,true,0);
        var stomach=new FieldFind.Supply(sources.get(2),1,false,1600);
        assertEquals(new Grinding(11,4,false),grind(List.of(shard,fish,stomach),plan.reserved()));
        var unavailable=new FieldFind.Supply(sources.get(0),8,false,0);
        assertEquals(new Grinding(4,0,true),grind(List.of(unavailable,fish),plan.reserved()));
        assertEquals(15,grind(List.of(shard,fish,stomach),0).possible());
    }
    @Test void lightPlanRespectsInputsAcrossReloadAndNeverBillsUnderwaterTorchesTwice(){
        var random=new Random(53);
        for(int run=0;run<10000;run++){
            var routes=EnumSet.noneOf(Lamp.class);
            for(var route:Lamp.values())if(random.nextBoolean())routes.add(route);
            int target=random.nextInt(64)+1;
            boolean dive=random.nextBoolean();
            int torches=random.nextInt(9);
            var s=new Lighting(random.nextInt(9),torches+random.nextInt(9),torches,random.nextInt(8),
                random.nextInt(8),random.nextInt(72),random.nextInt(33),random.nextInt(33),random.nextInt(41));
            var plan=s.plan(dive,target,routes);
            int batches=routes.contains(TORCH)?Math.min(s.sticks(),s.fuel()):0;
            int total=s.packed(dive);
            if(!dive)total+=4*batches;
            if(dive && routes.contains(LANTERN))total+=Math.min(s.nuggets()/8,torches+4*batches);
            if(routes.contains(GLOWSTONE))total+=s.dust()/4;
            if(routes.contains(SEA_LANTERN))total+=Math.min(s.shards()/4,s.crystals()/5);
            assertEquals(Math.max(0,target-total),plan.shortfall());
            assertEquals(plan.shortfall(),Math.max(0,target-s.packed(dive)-plan.added(dive)));
            assertTrue(plan.batches()<=batches && plan.lanterns()<=torches+plan.batches()*4);
            assertTrue(plan.lanterns()*8<=s.nuggets() && plan.glow()*4<=s.dust());
            assertTrue(plan.reserved()<=s.shards() && plan.sea()*5<=s.crystals());
            assertEquals(plan.shortfall()==0,plan.next(dive,s,routes).isBlank());
        }
    }
    @Test void reserveTanksAndOceanStoneDoNotProvideAConnectedTank(){
        var spare=Gauge.EMPTY.add(90,100);
        assertEquals(SupplyState.NO_HELMET,new Breathing(true,false,true,spare,spare,true).state());
        var unworn=new Breathing(true,true,false,Gauge.EMPTY,spare,true);
        assertEquals(SupplyState.NO_TANK,unworn.state());
        assertTrue(unworn.advice().contains("需装备"));
        assertEquals(SupplyState.EMPTY,new Breathing(true,true,false,Gauge.EMPTY.add(0,100),spare,true).state());
        assertEquals(SupplyState.UNKNOWN,new Breathing(false,true,false,spare,spare,true).state());
        assertEquals(SupplyState.UNKNOWN,new Breathing(true,true,false,Gauge.EMPTY.unknown(),spare,true).state());
    }
    @Test void airWarningIsBasedOnWornTanksNotTotalStockOrMinutes(){
        var reserve=Gauge.EMPTY.add(250,250);
        for(int i=1;i<=100;i++){
            var air=new Breathing(true,true,false,Gauge.EMPTY.add(i,100),reserve,false);
            assertEquals(i<=20?SupplyState.LOW:SupplyState.CONNECTED,air.state());
            assertFalse(air.advice().contains("秒"));
        }
        var multiple=Gauge.EMPTY.add(10,100).add(30,100);
        assertEquals(SupplyState.LOW,new Breathing(true,true,false,multiple,reserve,false).state());
    }
}
