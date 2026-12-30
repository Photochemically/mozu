package dev.expedition.exchange;

import java.nio.file.*;
import java.util.*;
import com.google.gson.JsonParser;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.JourneyBook.*;

class JourneyBookTest {
    final UUID owner=UUID.randomUUID();
    final Stock stock=new Stock(4,2,1);
    final Snapshot start=new Snapshot(stock,80,100,140,0,0,Map.of("minecraft:sea_lantern",4,"minecraft:stick",2));
    final JourneyBook trip=JourneyBook.start(owner,Mode.DIVE,true,start);
    final CompoundTag data=new CompoundTag();

    @Test void optionalRulesAreStrictAndDoNotDisableExistingPackingLists()throws Exception{
        var path=Path.of(System.getProperty("modulesDir"),"field_journey.json");
        var json=JsonParser.parseString(Files.readString(path)).getAsJsonObject()
            .getAsJsonObject("resources").getAsJsonObject("kubejs/data/expedition/expedition_exchange/journey.json");
        var departures=DepartureTest.file();
        for(int n:new int[]{90,1,120,0,121,-1}){
            var rule=json.getAsJsonArray("journey").get(0).getAsJsonObject();
            if(n==90)assertEquals(n,rule.get("refillSeconds").getAsInt());
            rule.addProperty("refillSeconds",n);
            var load=Catalog.load(k->switch(k){
                case "journey" -> json;
                case "departures" -> departures;
                default -> null;
            },k->false,(k,x)->assertEquals("journey",k));
            boolean valid=n>=1 && n<=120;
            assertEquals(valid?n:0,load.refillSeconds());
            assertEquals(valid?List.of():List.of("journey"),load.invalid());
            assertTrue(load.departure().enabled());
        }
    }
    @Test void useAndRefillSurviveSaveAndChangesExcludeRestocking(){
        var live=trip.use(Use.MEAL).use(Use.POTION).use(Use.POWDER).use(Use.MEAL)
            .refill(Map.of("minecraft:sea_lantern",2)).refill(Map.of("minecraft:sea_lantern",1,"minecraft:torch",1));
        data.put(LIVE,live.write());
        var copy=data.copy();
        assertEquals(live,get(copy,owner,false));
        assertTrue(live.changes().isEmpty());
        var end=new Snapshot(stock,10,100,142,1,0,
            Map.of("minecraft:sea_lantern",6,"minecraft:torch",1,"minecraft:kelp",3,"minecraft:clay",3));
        assertTrue(close(copy,owner,trip.key(),end));
        var done=get(copy.copy(),owner,true);
        assertEquals(live.finish(end),done);
        assertEquals(2,done.lightDelta());
        assertEquals(List.of(new Change("minecraft:clay",3),new Change("minecraft:kelp",3),
            new Change("minecraft:sea_lantern",-1),new Change("minecraft:stick",-2)),done.changes());
        assertSame(done,done.finish(start).use(Use.MEAL).refill(Map.of("minecraft:torch",1)));
        assertNull(get(copy,owner,false));
        assertFalse(close(copy,owner,trip.key(),start));
        assertEquals(live,get(data,owner,false));
    }
    @Test void ownerAndSingleTripTokenAreBothRequired(){
        data.put(LIVE,trip.write());
        var original=data.copy();
        assertThrows(IllegalArgumentException.class,()->close(data,UUID.randomUUID(),trip.key(),start));
        assertFalse(close(data,owner,UUID.randomUUID(),start));
        assertEquals(original,data);
        assertTrue(close(data,owner,trip.key(),start));
        var next=JourneyBook.start(owner,Mode.DIVE,true,start);
        data.put(LIVE,next.write());
        assertFalse(close(data,owner,trip.key(),start));
        assertEquals(next,get(data,owner,false));
        assertEquals(trip.finish(start),get(data,owner,true));
    }
    @Test void damagedPreviousOrCurrentRecordIsNeverSilentlyReplaced(){
        data.put(LIVE,trip.write());
        data.put(LAST,trip.finish(start).write());
        data.getCompound(LAST).getCompound("Start").putLong("Air",101);
        var copy=data.copy();
        assertThrows(IllegalArgumentException.class,()->close(data,owner,trip.key(),start));
        assertEquals(copy,data);
        data.getCompound(LIVE).putDouble("MealsUsed",2);
        assertThrows(IllegalArgumentException.class,()->get(data,owner,false));
        data.put(LIVE,trip.write());
        data.getCompound(LIVE).getCompound("Refilled").putInt("minecraft:diamond",4);
        assertThrows(IllegalArgumentException.class,()->get(data,owner,false));
        assertThrows(IllegalArgumentException.class,()->read(trip.finish(start).write(),owner,false));
    }
    @Test void stockCannotGoNegativeAndResetStatisticsDoNotPretendToMeasureUsage(){
        assertEquals(new Stock(0,1,0),stock.missing(new Stock(30,1,1)));
        assertTrue(stock.missing(stock).empty());
        var reset=new Snapshot(stock,-1,0,0,0,1,start.items());
        assertEquals(-1,trip.finish(reset).lightDelta());
        assertEquals(List.of(),trip.finish(reset).changes());
        assertThrows(IllegalArgumentException.class,()->new Snapshot(stock,-1,0,0,0,0,Map.of("bad id",1)));
        assertThrows(IllegalArgumentException.class,()->new Snapshot(stock,-1,0,0,0,0,Map.of("a:b",LIMIT,"a:c",1)));
        assertThrows(IllegalArgumentException.class,()->trip.refill(Map.of("minecraft:torch",-1)));
        assertEquals(MAX_USE,new JourneyBook(owner,trip.key(),Mode.DIVE,false,start,null,MAX_USE,0,0,Map.of()).use(Use.MEAL).mealsUsed());
    }
    @Test void processingIsCappedByGainAndCurrentFreeStockAfterLighting(){
        var id="minecraft:prismarine_shard";
        var before=new Snapshot(stock,-1,0,0,0,0,Map.of(id,3));
        var after=new Snapshot(stock,-1,0,0,0,0,Map.of(id,9));
        var live=JourneyBook.start(owner,Mode.DIVE,false,before);
        assertEquals(0,live.available(id,12,0));
        var receipt=live.finish(after);
        assertEquals(6,receipt.available(id,15,4));
        assertEquals(5,receipt.available(id,9,4));
        assertEquals(0,receipt.available(id,3,4));
        assertEquals(0,receipt.available("minecraft:brick",3,0));
        assertEquals(1,receipt.available(id,1,0));
        assertEquals(0,JourneyBook.start(owner,Mode.DIVE,false,after).finish(before).available(id,5,0));
    }
    @Test void allFourProfilesAndNineteenSuppliesFitInOneBoundedReceipt(){
        var all=new TreeMap<String,Integer>();
        for(var name:DepartureLights.WET)all.put("minecraft:"+name,1);
        for(var name:DepartureLights.DRY)all.put("minecraft:"+name,1);
        for(var r:FieldRation.values())all.put(r.item,1);
        for(var f:FieldFind.values())all.put(f.item,1);
        assertEquals(19,all.size());
        for(var mode:Mode.values()){
            var saved=JourneyBook.start(owner,mode,false,start).refill(all).finish(start);
            assertEquals(saved,read(saved.write(),owner,true));
            assertEquals(19,saved.changes().size());
        }
    }
}
