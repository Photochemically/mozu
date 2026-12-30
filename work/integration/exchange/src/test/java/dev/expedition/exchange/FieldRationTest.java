package dev.expedition.exchange;

import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.FieldRation.*;
import static dev.expedition.exchange.FieldRation.Route.HAND;
import static dev.expedition.exchange.FieldRation.Route.MIX;
import static dev.expedition.exchange.FieldKits.Mode;

class FieldRationTest {
    private static JsonObject data()throws Exception{
        var file=Path.of(System.getProperty("modulesDir"),"field_rations.json");
        var rows=JsonParser.parseString(Files.readString(file)).getAsJsonObject().getAsJsonArray("rations");
        for(var entry:rows){
            var obj=entry.getAsJsonObject();
            obj.remove("name");
            obj.addProperty("item","kubejs:expedition_ration_"+obj.get("mode").getAsString());
        }
        var root=new JsonObject();root.addProperty("schema",1);root.add("rations",rows);
        return root;
    }
    private static Catalog.Load load(JsonObject data){
        return Catalog.load(s->s.equals("rations")?data:null,k->false,(n,e)->assertEquals("rations",n));
    }
    @Test void optionalCatalogDoesNotEnableGearOrAnyTrade()throws Exception{
        var on=load(data());
        assertTrue(on.rations());
        assertTrue(on.invalid().isEmpty() && on.field().modes().isEmpty() && on.catalog().orders().isEmpty());
        assertFalse(on.receipts() || on.decisions() || on.loadout());
        assertFalse(load(null).rations());
        assertTrue(load(null).invalid().isEmpty());
        var bad=Catalog.load(s->null,k->k.equals("rations"),(n,e)->assertEquals("rations",n));
        assertFalse(bad.rations());
        assertEquals(List.of("rations"),bad.invalid());
    }
    @Test void catalogRejectsSubstitutionOverlongEffectsAndPartialRows()throws Exception{
        for(String key:List.of("seconds","item","food","hand","basin","mode","effect","stack")){
            var bad=data();
            bad.getAsJsonArray("rations").get(0).getAsJsonObject().addProperty(key,"999");
            assertFalse(load(bad).rations(),key);
            assertEquals(List.of("rations"),load(bad).invalid());
        }
        var missing=data();
        var rows=missing.getAsJsonArray("rations");
        rows.remove(2);
        assertFalse(load(missing).rations());
        rows.add(rows.get(0).deepCopy());
        assertFalse(load(missing).rations());
        var late=data();
        late.getAsJsonArray("rations").get(3).getAsJsonObject().addProperty("seconds",120);
        assertFalse(load(late).rations());
        assertTrue(load(data()).rations());
    }
    @Test void eachModeHasTwoDistinctCostsOnlyTheFiberIsShared(){
        Set<String> ids=new HashSet<>(),recipes=new HashSet<>();
        assertNull(of("minecraft:bread"));
        for(var r:values()){
            assertSame(r,of(r.item));
            assertTrue(ids.add(r.item) && ids.add(r.food) && ids.add(r.hand) && ids.add(r.basin));
            assertEquals(List.of(r.food,r.hand,WRAP),r.ingredients(HAND));
            assertEquals(List.of(r.food,r.food,r.basin,WRAP),r.ingredients(MIX));
            assertTrue(recipes.add(r.recipe(HAND)) && recipes.add(r.recipe(MIX)));
        }
        assertFalse(ids.contains(WRAP));
        assertEquals(8,recipes.size());
    }
    @Test void fireAndMatchingOutfitRefreshOneBoundedWindow(){
        for(var r:values()){
            int base=r.seconds*20,boost=base*3/2;
            assertEquals(base,r.duration(false,false));
            assertEquals(0,r.extension(base,0,false,false));
            assertEquals(boost,r.extension(base,0,true,false));
            assertEquals(boost,r.extension(base,0,false,true));
            assertEquals(boost,r.extension(base,0,true,true));
            assertEquals(boost,r.extension(boost-1,0,true,true));
            assertEquals(0,r.extension(boost,0,true,true));
            assertEquals(0,r.extension(boost+1,0,true,true));
        }
    }
    @Test void absentShortenedInfiniteAndEnhancedEffectsAreLeftAlone(){
        for(var r:values()){
            for(int time:List.of(-1,0,1,r.seconds*20-1,Integer.MAX_VALUE))
                assertEquals(0,r.extension(time,0,true,true));
            assertEquals(0,r.extension(r.seconds*20,1,true,true));
        }
    }
    @Test void upstreamOnlyFillsTheSelectedShortfall(){
        var none=new Stock(0,0,1,1,true,true);
        var one=new Stock(0,1,1,1,true,true);
        for(var r:values()){
            var base=r.base();
            assertEquals(1,base.missing(HAND,none));
            assertEquals(2,base.missing(MIX,none));
            assertEquals(0,base.missing(HAND,one));
            assertEquals(1,base.missing(MIX,one));
            assertEquals(0,base.missing(MIX,new Stock(0,0,0,2,true,false)));
            assertEquals(0,base.missing(MIX,new Stock(0,2,1,1,true,true)));
            assertEquals(500,base.millibuckets(250,base.missing(MIX,none)));
            assertEquals(300,base.millibuckets(300,base.missing(MIX,one)));
        }
        assertNull(PATH.base().input());
        assertEquals("minecraft:bread",MINE.base().input());
        assertThrows(IllegalArgumentException.class,()->DIVE.base().millibuckets(Integer.MAX_VALUE,2));
    }

    @Test void changingFluidTagOrAddingFluidNbtStopsUpstreamEstimate(){
        var milk=new JsonObject();
        milk.addProperty("fluidTag","forge:milk");
        assertTrue(MINE.base().matchesFluid(milk,250));
        assertFalse(MINE.base().matchesFluid(milk,0));
        assertFalse(RUIN.base().matchesFluid(milk,250));
        milk.addProperty("fluid","create:chocolate");
        assertFalse(MINE.base().matchesFluid(milk,250));
        assertFalse(PATH.base().matchesFluid(milk,250));
        milk.remove("fluidTag");
        milk.add("nbt",new JsonObject());
        assertTrue(PATH.base().matchesFluid(milk,250));
        assertTrue(DIVE.base().matchesFluid(milk,250));
        milk.getAsJsonObject("nbt").addProperty("recipe","other");
        assertFalse(PATH.base().matchesFluid(milk,250));
    }

    @Test void maximumMatchesEveryFeasibleCombinationInSmallBags(){
        for(int food=0;food<10;food++)for(int hand=0;hand<6;hand++)for(int mix=0;mix<6;mix++)
            for(int fiber=0;fiber<7;fiber++)for(int mask=0;mask<4;mask++){
                boolean a=(mask&1)!=0,b=(mask&2)!=0;
                var stock=new Stock(0,food,hand,mix,a,b);
                int best=0;
                for(int h=0;h<=(a?hand:0);h++)for(int m=0;m<=(b?mix:0);m++)
                    if(h+m<=fiber && h+2*m<=food)best=Math.max(best,h+2*m);
                var chosen=stock.maximum(fiber);
                assertEquals(best,chosen.total());
                assertTrue(chosen.hand()+chosen.mix()<=fiber);
                assertTrue(chosen.hand()<=(a?hand:0) && chosen.mix()<=(b?mix:0));
            }
    }
    @Test void oneOfEachNeverDoubleSpendsAndPrioritizesWornGear(){
        var stock=new EnumMap<FieldRation,Stock>(FieldRation.class);
        for(var r:values())stock.put(r,new Stock(0,2,1,1,true,true));
        var before=Map.copyOf(stock);
        assertEquals(Map.of(PATH,HAND),plan(stock,1,Set.of(Mode.PATH)));
        assertEquals(List.of(DIVE,PATH,MINE),List.copyOf(plan(stock,3,Set.of(Mode.PATH,Mode.DIVE)).keySet()));
        assertTrue(plan(stock,0,Set.of()).isEmpty());
        assertEquals(4,plan(stock,200,Set.of()).size());
        assertEquals(before,stock);
    }
    @Test void missingRoutesCarriedMealsAndShortBatchesDoNotReserveWrapping(){
        var stock=Map.of(MINE,new Stock(1,4,1,1,true,true),DIVE,new Stock(0,1,0,1,true,true),
            RUIN,new Stock(0,4,3,2,false,false),PATH,new Stock(0,2,2,1,false,true));
        assertEquals(Map.of(PATH,MIX),plan(stock,1,EnumSet.allOf(Mode.class)));
        assertEquals(new Batch(1,2),new Stock(0,5,5,5,true,true).maximum(3));
        assertEquals(new Batch(0,0),new Stock(0,5,5,5,true,true).maximum(-1));
        assertThrows(IllegalArgumentException.class,()->new Stock(0,-1,1,0,true,true));
    }
}
