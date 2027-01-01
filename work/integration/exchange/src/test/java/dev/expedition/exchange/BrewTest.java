package dev.expedition.exchange;

import com.google.gson.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.BrewPlan.*;
import static dev.expedition.exchange.BrewPlan.Medicine.*;
import static dev.expedition.exchange.DepotRules.MC;

class BrewTest {
    static final Stock EMPTY=new Stock(0,0,0,0,0,0);
    static final Set<Part> ALL=EnumSet.allOf(Part.class);
    private static Catalog.Load load(JsonObject data){
        return Catalog.load(k->k.equals("brewing")?data:null,k->k.equals("brewing"),(k,e)->{});
    }
    @Test void standaloneRuleIsStrictAndRemovedOnReload()throws Exception{
        var data=CatalogTest.read("field_brewing","brewing");
        assertEquals(3,load(data).brewBatch());
        assertTrue(load(data).invalid().isEmpty());
        assertEquals(0,new Catalog.Load(Catalog.EMPTY,List.of()).brewBatch());
        for(String value:List.of("0","1.5","5","-1","true","null","\"3\"")){
            var copy=data.deepCopy();
            copy.getAsJsonArray("brewing").get(0).getAsJsonObject().add("batch",JsonParser.parseString(value));
            assertEquals(0,load(copy).brewBatch());
            assertEquals(List.of("brewing"),load(copy).invalid());
        }
        data.getAsJsonArray("brewing").add(data.getAsJsonArray("brewing").get(0).deepCopy());
        assertThrows(IllegalArgumentException.class,()->BrewPlan.read(data));
    }
    @Test void allDepartureModesUseTheSamePotionAndTheSameMealIngredient()throws Exception{
        var d=Departure.read(CatalogTest.read("field_departure","departures"));
        for(var ration:FieldRation.values()){
            var med=Medicine.valueOf(ration.mode.name());
            assertSame(ration,med.ration);
            assertEquals(ration.hand,med.ingredient);
            assertTrue(DepartureBag.isBottle(ration,med.id,med.effect,med.normal));
            assertTrue(DepartureBag.isBottle(ration,med.upgraded(),med.effect,med.enhanced));
            int n=med==DIVE?2:1;
            assertEquals(n,d.target(ration.mode,false).meals());
            assertEquals(n*2,d.target(ration.mode,true).meals());
        }
    }
    @Test void potionAndEffectKeysAreSeparateAndExact(){
        assertEquals(MC+"instant_health",HEAL.effect);
        assertEquals(MC+"strong_healing",HEAL.upgraded());
        assertEquals(MC+"speed",SWIFT.effect);
        assertEquals(MC+"long_swiftness",SWIFT.upgraded());
        assertEquals(1800,PATH.normal);assertEquals(4800,PATH.enhanced);
        for(var med:Medicine.values()){
            int amp=med==HEAL?1:0;
            assertTrue(med.matches(med.id,med.effect,med.normal,0));
            assertTrue(med.matches(med.upgraded(),med.effect,med.enhanced,amp));
            assertFalse(med.matches(WATER,med.effect,med.normal,0));
            assertFalse(med.matches(med.upgraded(),med.effect,med.enhanced-1,amp));
            assertFalse(med.matches(med.id,"other:effect",med.normal,0));
            assertFalse(med.matches(med.id,med.effect,med.normal,1));
            assertFalse(med.matches(med.upgraded(),med.effect,med.enhanced,1-amp));
        }
    }
    @Test void fourBottlesCostTwoRoundsOnAStandOrOneHeatedTank(){
        var stand=plan(DIVE,EMPTY,4,false,false);
        assertEquals(4,stand.operations());
        assertEquals(Map.of(BOTTLE,4,WART,2,DIVE.ingredient,2,FUEL,1),stand.demand());
        var plant=plan(DIVE,EMPTY,4,false,true);
        assertEquals(1000,plant.waterMB());
        assertEquals(0,plant.surplus());
        assertEquals(Map.of(BOTTLE,4,WART,1,DIVE.ingredient,1),plant.demand());
        assertEquals(2,plant.operations());
    }
    @Test void oneBottleLeavesThreeInTheTankAndNeverPrecreditsAnEmpty(){
        var s=new Stock(1,1,1,1,2,3);
        var bill=plan(DIVE,s,4,false,true);
        assertEquals(1,bill.need());assertEquals(750,bill.surplus());assertEquals(1,bill.newBottles());
        assertEquals(Map.of(BOTTLE,1,WART,1,DIVE.ingredient,1),bill.demand());
        var manual=plan(DIVE,s,4,false,false);
        assertEquals(Map.of(DIVE.ingredient,1,FUEL,1),manual.demand());
        assertEquals(0,manual.newBottles());
        for(boolean plant:List.of(true,false)){
            var full=plan(DIVE,s,3,false,plant);
            assertEquals(0,full.need());assertTrue(full.demand().isEmpty());assertEquals(0,full.waterMB());
            assertEquals(0,full.operations());assertEquals(0,full.surplus());
        }
    }
    @Test void reserveDistinctOrdinaryBasesAndSkipCompletedSteps(){
        var bill=plan(MINE,new Stock(3,2,1,1,1,2),6,true,false);
        assertEquals(5,bill.need());
        assertEquals(2,bill.waterBottles());
        assertEquals(1,bill.newBottles());
        assertEquals(List.of(new Step(WATER,WART,AWKWARD,3,1),new Step(AWKWARD,MINE.ingredient,MINE.id,4,2),
            new Step(MINE.id,DUST,MINE.upgraded(),5,2)),bill.steps());
        assertEquals(Map.of(DUST,2,BOTTLE,1,MINE.ingredient,2,WART,1,FUEL,1),bill.demand());
        var only=plan(HEAL,new Stock(0,3,0,3,1,1),3,true,false);
        assertEquals(Map.of(MC+"glowstone_dust",1,FUEL,1),only.demand());
        assertEquals(1,only.operations());
        var named=plan(HEAL,new Stock(0,3,0,0,0,0),3,true,false);
        assertEquals(3,named.newBottles());
        assertEquals(3,named.operations());
    }
    @Test void bottlesRoundToThreesAndGoldUsesEightNuggetsPerCraft(){
        var raw=Map.of(BOTTLE,1,MC+"glass",3,MC+"gold_nugget",7,MC+"carrot",1);
        var bill=plan(MINE,EMPTY,2,false,false);
        var m=materials(bill,raw,ALL);
        assertEquals(Map.of(BOTTLE,3,MINE.ingredient,1, FUEL,2),m.make());
        assertEquals(Map.of(BOTTLE,2,FUEL,1),m.extra());
        assertEquals(Map.of(WART,1,MC+"gold_nugget",1,MC+"blaze_rod",1),m.missing());
        assertEquals(raw,m.take());
        var noWorkbench=materials(bill,raw,Set.of());
        assertEquals(Map.of(BOTTLE,1,MINE.ingredient,1,WART,1,FUEL,1),noWorkbench.missing());
        assertTrue(noWorkbench.make().isEmpty());
    }
    @Test void powderIsSharedOnceBetweenCreamAndStand(){
        var bill=plan(RUIN,EMPTY,4,false,false);
        var m=materials(bill,Map.of(FUEL,1,MC+"blaze_rod",1,MC+"slime_ball",2,BOTTLE,4,WART,2),ALL);
        assertTrue(m.missing().isEmpty());assertTrue(m.extra().isEmpty());
        assertEquals(1,m.take().get(FUEL));
        assertEquals(2,m.make().get(FUEL));
        assertEquals(2,m.make().get(RUIN.ingredient));
        var shortOne=materials(bill,Map.of(FUEL,2),ALL);
        assertEquals(1,shortOne.missing().get(MC+"blaze_rod"));
        assertEquals(1,shortOne.extra().get(FUEL));
    }
    @Test void invisibilityKeepsTheMiningSupplyAndChargesForBothIngredients(){
        var b=plan(HIDE,EMPTY,3,true,false);
        assertEquals(List.of(AWKWARD,MINE.id,HIDE.id,HIDE.upgraded()),b.steps().stream().map(Step::to).toList());
        assertEquals(Map.of(BOTTLE,3,WART,1,MINE.ingredient,1,HIDE.ingredient,1,DUST,1,FUEL,1),b.demand());
        var m=materials(b,Map.of(MC+"sugar_cane",1,MC+"brown_mushroom",1),ALL);
        assertEquals(1,m.make().get(MC+"sugar"));
        assertEquals(1,m.missing().get(MC+"spider_eye"));
        assertEquals(8,m.missing().get(MC+"gold_nugget"));
        assertEquals(1,m.take().get(MC+"brown_mushroom"));
        assertFalse(m.missing().containsKey(MC+"sugar_cane"));
    }
    @Test void growingAndUnpackingAreOptionalAndRoundUp(){
        assertEquals(new Harvest(2,1),harvest(3,2));
        assertEquals(new Harvest(1,8),harvest(1,9));
        assertEquals(new Harvest(0,0),harvest(0,9));
        var b=plan(HEAL,EMPTY,3,false,false);
        var m=materials(b,Map.of(MC+"melon",1),ALL);
        assertEquals(1,m.missing().get(MC+"melon_slice"));
        assertEquals(8,m.missing().get(MC+"gold_nugget"));
        assertFalse(m.take().containsKey(MC+"melon"));
        assertThrows(IllegalArgumentException.class,()->harvest(3,0));
    }
    @Test void flowerSoupsAreAlternativesAndDoNotAppearInReadyPotions(){
        var stock=Map.of(MC+"red_mushroom",4,MC+"brown_mushroom",3,MC+"bowl",2,MC+"poppy",3,MC+"dandelion",1);
        assertEquals(2,BrewGarden.possible(stock,BrewGarden.Crop.POPPY));
        assertEquals(1,BrewGarden.possible(stock,BrewGarden.Crop.DANDELION));
        assertEquals(0,BrewGarden.possible(stock,BrewGarden.Crop.CANE));
        assertEquals(0,BrewGarden.possible(stock,BrewGarden.Crop.DAISY));
    }
    @Test void barrelReservesOneWartAndOnlyChargesMissingSupplies(){
        var p=new StationPlan(Map.of(BOTTLE,2,WART,1,MC+"glass",3,MC+"blaze_rod",1));
        starter(p,ALL);
        var r=p.rows.get(0);
        assertEquals(Map.of(WART,1),r.missing);
        assertEquals(Map.of(BOTTLE,2,WART,1,MC+"glass",3,MC+"blaze_rod",1),r.held);
        assertEquals(2,r.work.size());
        assertEquals(2,r.work.get(0).extra());
        assertEquals(1,r.work.get(1).extra());
        var sealed=new StationPlan(Map.of(MC+"glass",3,MC+"blaze_rod",1));
        starter(sealed,Set.of());
        assertEquals(Map.of(BOTTLE,3,FUEL,1,WART,2),sealed.rows.get(0).missing);
        assertTrue(sealed.rows.get(0).held.isEmpty());
    }
    @Test void sharedGlassCanFundWindowsOrBottlesButNotBoth(){
        String glass=MC+"glass";
        var list=BatchPlan.parse("brew window",2);
        var stock=Map.of(glass,6,WART,2,FUEL,1);
        java.util.function.BiConsumer<DepotTask,StationPlan> apply=(t,p)->{
            if(t.purpose()==DepotTask.Purpose.BREW)starter(p,ALL);
            else p.build(t.pieces("white"),StationPlanTest.BENCH);
        };
        for(var tasks:List.of(list,list.first(1))){
            var bill=tasks.run(stock,Map.of(),apply);
            assertEquals(6,bill.lines().stream().mapToInt(l->l.loose().getOrDefault(glass,0)).sum());
            assertTrue(bill.lines().get(0).row().missing.isEmpty());
            assertEquals(3,bill.lines().get(1).row().missing.get(glass));
            assertEquals(Map.of(),bill.remaining());
        }
        var boxed=list.run(stock,Map.of(StationPlan.Job.SHOP,Map.of(BOTTLE,3)),apply);
        assertTrue(boxed.lines().stream().allMatch(l->l.row().missing.isEmpty()));
        assertEquals(Map.of(BOTTLE,3),boxed.lines().get(0).boxed());
        assertEquals(6,boxed.lines().get(1).loose().get(glass));
    }
    @Test void invalidPlansNeverGetAQuote(){
        assertThrows(IllegalArgumentException.class,()->new Stock(0,0,0,1,0,0));
        assertThrows(IllegalArgumentException.class,()->new Stock(-1,0,0,0,0,0));
        for(int n:List.of(-1,0,9))assertThrows(IllegalArgumentException.class,()->plan(DIVE,EMPTY,n,false,true));
    }
    @Test void randomizedBillConservesInventoryAndLiquidsAcrossEveryPlan(){
        var random=new Random(740);
        for(var med:Medicine.values())for(boolean plant:List.of(true,false))for(boolean plus:List.of(true,false))
            for(int goal=1;goal<=8;goal++)for(int k=0;k<10;k++){
                int basic=random.nextInt(4);
                var s=new Stock(med.ration==null?0:random.nextInt(2),basic,random.nextInt(3),random.nextInt(basic+1),
                    random.nextInt(3),random.nextInt(3));
                var b=plan(med,s,goal,plus,plant);
                assertEquals(Math.max(0,goal-s.available(plus)),b.need());
                int bottles=plant?b.batches()*4:b.need();
                if(plant){
                    assertEquals(b.waterMB(),b.need()*250+b.surplus());assertTrue(b.surplus()<1000);
                    assertEquals(b.need(),b.newBottles());assertFalse(b.demand().containsKey(FUEL));
                }else{
                    assertTrue(b.waterBottles()<=s.water());
                    assertEquals(b.need(),b.newBottles()+b.waterBottles()+
                        Math.min(b.need(),(plus?s.clean():0)+s.awkward()));
                }
                for(var step:b.steps()){
                    assertTrue(step.volume()>0 && step.volume()<=bottles);
                    assertEquals(1+(step.volume()-1)/(plant?4:3),step.runs());
                }
                var raw=new HashMap<String,Integer>();
                var enabled=EnumSet.noneOf(Part.class);
                for(var part:Part.values()){
                    if(random.nextBoolean())enabled.add(part);
                    for(String id:part.inputs)raw.put(id,random.nextInt(4));
                    raw.put(part.product,random.nextInt(3));
                }
                var m=materials(b,raw,enabled);
                var uses=new TreeMap<>(b.demand());
                m.extra().forEach((id,n)->uses.merge(id,n,Integer::sum));
                for(var part:Part.values()){
                    int made=m.make().getOrDefault(part.product,0);
                    assertEquals(0,made%part.yield);
                    if(made>0)for(String id:part.inputs)uses.merge(id,made/part.yield,Integer::sum);
                }
                var supply=new TreeMap<>(m.take());
                m.take().forEach((id,n)->assertTrue(n<=raw.getOrDefault(id,0)));
                m.make().forEach((id,n)->supply.merge(id,n,Integer::sum));
                m.missing().forEach((id,n)->supply.merge(id,n,Integer::sum));
                assertEquals(uses,supply);
            }
    }
}
