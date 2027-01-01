package dev.expedition.exchange;

import com.google.gson.*;
import java.util.*;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.CarePlan.*;
import static dev.expedition.exchange.CareProcessing.*;
import static dev.expedition.exchange.JourneyBook.*;
import static dev.expedition.exchange.DepotRules.MC;

class CareTest {
    static final Rule RULE=new Rule(1,1);
    static final Set<BrewPlan.Part> BENCH=EnumSet.allOf(BrewPlan.Part.class);
    static final UUID OWNER=UUID.randomUUID();
    static final Snapshot START=new Snapshot(new Stock(1,2,1),-1,0,0,0,0,Map.of(MILK,1,HONEY,2));
    private static JourneyBook trip(){return JourneyBook.start(OWNER,FieldKits.Mode.DIVE,true,START);}
    private static Catalog.Load load(JsonObject obj){
        return Catalog.load(k->k.equals("care")?obj:null,k->k.equals("care"),(k,e)->{});
    }

    @Test void optionalPolicyRejectsWideOrMalformedInputs()throws Exception{
        var file=CatalogTest.read("field_care","care");
        assertEquals(RULE,load(file).care());
        assertTrue(load(file).invalid().isEmpty());
        assertEquals(Rule.OFF,new Catalog.Load(Catalog.EMPTY,List.of()).care());
        for(var field:List.of("honey","milk","extra"))
            for(var bad:List.of("0","-1","3","true","null","1.0","\"1\"")){
                var copy=file.deepCopy();
                copy.getAsJsonArray("care").get(0).getAsJsonObject().add(field,JsonParser.parseString(bad));
                assertEquals(Rule.OFF,load(copy).care());
                assertEquals(List.of("care"),load(copy).invalid());
            }
        file.getAsJsonArray("care").add(file.getAsJsonArray("care").get(0).deepCopy());
        assertThrows(IllegalArgumentException.class,()->CarePlan.read(file));
    }
    @Test void longTravelsNeedMoreHoneyButMilkOccupiesOneSlot(){
        var shortTrip=Pack.of(RULE,false,Map.of(HONEY,2,MILK,2));
        var longer=Pack.of(RULE,true,Map.of(HONEY,2,MILK,2));
        assertEquals(1,shortTrip.honey().spare());
        assertEquals(0,longer.honey().spare());
        assertEquals(new Need(1,1,0,1),longer.milk());assertEquals(shortTrip.milk(),longer.milk());
        assertEquals(2,Pack.of(RULE,true,Map.of(EMPTY,40,BLOCK,1)).honey().gap());
        assertEquals(1,Pack.of(RULE,false,Map.of(BUCKET,1)).milk().gap());
    }
    @Test void poisonWithDivingBuffAndResistantEffect(){
        var status=assess(List.of(new Effect(true,true,true,true),new Effect(false,false,true,true),
            new Effect(false,true,false,true)),0);
        assertEquals(new Risk(true,1,1,0),status);
        assertTrue(status.warn());assertTrue(status.hint().contains("蜂蜜"));
        var other=assess(List.of(new Effect(false,true,false,true)),0);
        assertFalse(other.warn());assertFalse(other.poison());assertEquals(0,other.milkHarm());
        var partial=assess(List.of(new Effect(false,true,true,false)),4);
        assertTrue(partial.warn());assertEquals(5,partial.unknown());assertEquals(0,partial.milkHarm());
    }
    @Test void partialOrIncompatibleDrinksNeverGenerateAnEntry(){
        assertEquals(Drink.HONEY_BOTTLE,spent(HONEY,1,EMPTY,1,false));
        // A returned bottle may be dropped if the inventory is full.
        for(int n=2;n<=16;n++)assertEquals(Drink.HONEY_BOTTLE,spent(HONEY,n,HONEY,n-1,true));
        assertEquals(Drink.MILK_BUCKET,spent(MILK,1,BUCKET,1,false));
        assertNull(spent(MILK,1,EMPTY,1,false));assertNull(spent(MILK,2,MILK,1,true));
        assertNull(spent(HONEY,3,HONEY,2,false));assertNull(spent(HONEY,2,HONEY,2,true));
        assertNull(spent(HONEY,3,HONEY,1,true));assertNull(spent(HONEY,2,EMPTY,1,false));
        assertNull(spent(HONEY,1,EMPTY,0,false));assertNull(spent(HONEY,17,HONEY,16,true));
        assertNull(spent(MC+"potion",1,EMPTY,1,false));
    }
    @Test void oldJourneyWithoutDrinksStillReadsAndUnrelatedCountersStayIntact(){
        var old=trip().use(Use.MEAL);
        assertFalse(old.write().contains("Care"));
        assertEquals(old,JourneyBook.read(old.write(),OWNER,false));
        var mixed=old.drink(Drink.HONEY_BOTTLE).use(Use.POTION).refill(Map.of(MC+"torch",2))
            .drink(Drink.MILK_BUCKET).use(Use.POWDER).drink(Drink.HONEY_BOTTLE);
        var saved=JourneyBook.read(mixed.write(),OWNER,false);
        assertEquals(mixed,saved);assertEquals(2,saved.honeyUsed());assertEquals(1,saved.milkUsed());
        assertEquals(1,saved.potionsUsed());assertEquals(1,saved.mealsUsed());assertEquals(1,saved.powdersUsed());
        assertEquals(Map.of(MC+"torch",2),saved.refilled());
        assertThrows(IllegalArgumentException.class,()->saved.refill(Map.of(HONEY,1)));
    }
    @Test void returnCountsActualDrinksNotInventoryDeltasOrProjectedEmpties(){
        var live=trip().drink(Drink.HONEY_BOTTLE).drink(Drink.MILK_BUCKET);
        var data=new CompoundTag();data.put(LIVE,live.write());
        assertThrows(IllegalArgumentException.class,()->get(data,UUID.randomUUID(),false));
        assertFalse(close(data,OWNER,UUID.randomUUID(),START));assertTrue(close(data,OWNER,live.key(),START));
        assertFalse(close(data,OWNER,live.key(),START));
        var receipt=get(data,OWNER,true);
        assertEquals(1,receipt.honeyUsed());assertEquals(1,receipt.milkUsed());
        assertTrue(receipt.changes().isEmpty());
        assertSame(receipt,receipt.drink(Drink.MILK_BUCKET));
        assertFalse(trip().write().contains("Care"));
    }
    @Test void malformedDrinkRecordsAreNeverSilentlyReset(){
        var live=trip().drink(Drink.HONEY_BOTTLE);
        for(String key:List.of("Honey","Milk")){
            for(int n:new int[]{-1,MAX_USE+1}){
                var data=live.write();data.getCompound("Care").putInt(key,n);
                assertThrows(IllegalArgumentException.class,()->JourneyBook.read(data,OWNER,false));
            }
            var data=live.write();data.getCompound("Care").putString(key,"1");
            assertThrows(IllegalArgumentException.class,()->JourneyBook.read(data,OWNER,false));
        }
        var invalid=live.finish(START).write();invalid.getCompound("Care").putInt("Unused",1);
        var root=new CompoundTag();root.put(LAST,invalid);root.put(LIVE,live.write());
        var prev=root.copy();
        assertThrows(IllegalArgumentException.class,()->close(root,OWNER,live.key(),START));
        assertEquals(prev,root);
    }
    @Test void consumptionCountersSaturate(){
        var data=trip().drink(Drink.MILK_BUCKET).write();
        data.getCompound("Care").putInt("Milk",MAX_USE);
        assertEquals(MAX_USE,JourneyBook.read(data,OWNER,false).drink(Drink.MILK_BUCKET).milkUsed());
    }
    @Test void vesselsPriceOnlyWholeCraftsAndRespectMissingRecipes(){
        assertEquals(new Vessel(2,1,1,3,2,1),Vessel.plan(2,1,2,3,true));
        assertEquals(new Vessel(4,0,2,6,2,0),Vessel.plan(4,0,6,3,true));
        assertEquals(new Vessel(1,0,1,3,0,3),Vessel.plan(1,0,0,1,true));
        assertEquals(new Vessel(2,1,0,0,0,1),Vessel.plan(2,1,15,3,false));
        assertThrows(IllegalArgumentException.class,()->Vessel.plan(5,0,9,3,true));
    }
    @Test void drinksInStorageDoNotFundTheirOwnContainers(){
        var stock=Map.of(HONEY,1,MILK,1,GLASS,2);
        var plan=new StationPlan(stock);kit(plan,RULE,BENCH);
        var row=plan.rows.get(0);
        assertEquals(stock,row.held);
        assertEquals(Map.of(HONEY,1),row.missing);
        assertEquals(Map.of(GLASS,1),row.alternative);
        assertTrue(row.work.isEmpty());
        var disabled=new StationPlan(Map.of(GLASS,3,IRON,3));kit(disabled,RULE,Set.of());
        assertEquals(Map.of(EMPTY,2,BUCKET,1),disabled.rows.get(0).alternative);
        assertTrue(disabled.rows.get(0).held.isEmpty());
    }
    @Test void breweryAndHoneyCannotUseTheSameThreeBottlesTwice(){
        var list=BatchPlan.parse("care brew",2);
        var stock=Map.of(EMPTY,3,BUCKET,1,BrewPlan.FUEL,1,BrewPlan.WART,2);
        for(var order:List.of(list,list.first(1))){
            var bill=order.run(stock,Map.of(),CareTest::apply);
            assertEquals(Map.of(GLASS,3),bill.needs(true));
            assertEquals(3,bill.held().get(EMPTY));assertEquals(1,bill.held().get(BUCKET));
            assertFalse(bill.needs(false).isEmpty());
        }
        var parcel=list.run(stock,Map.of(StationPlan.Job.SHOP,Map.of(HONEY,2,MILK,1)),CareTest::apply);
        assertTrue(parcel.needs(false).isEmpty());assertTrue(parcel.needs(true).isEmpty());
        assertEquals(Map.of(BUCKET,1),parcel.remaining());
        assertEquals(3,parcel.lines().get(1).loose().get(EMPTY));
    }
    private static void apply(DepotTask task,StationPlan plan){
        if(task.purpose()==DepotTask.Purpose.CARE)kit(plan,RULE,BENCH);
        else BrewPlan.starter(plan,BENCH);
    }
    @Test void reserveWholeBlocksUntilAllBottlesArePacked(){
        var shortOne=Pack.of(RULE,true,Map.of(HONEY,1,MILK,2));
        assertEquals(new Supply(0,1000),liquids(shortOne,3,true,true,true));
        var enough=Pack.of(RULE,true,Map.of(HONEY,5,MILK,2));
        assertEquals(new Supply(2750,1000),liquids(enough,2,true,true,true));
        assertEquals(new Supply(2000,0),liquids(enough,2,false,true,false));
        assertEquals(new Supply(750,0),liquids(enough,2,true,false,false));
    }
    @Test void kitchenOptionsRequireBothLiquidsAndEverySolid(){
        var food=Map.of("create:wheat_flour",5,MC+"egg",4,"create:dough",4,MC+"cocoa_beans",8);
        assertEquals(2,Job.ROLLS.runs(1000,2000,food));assertEquals(1,Job.ROLLS.runs(250,2000,food));
        assertEquals(2,Job.CHOCOLATE.runs(1000,2000,food));assertEquals(0,Job.CHOCOLATE.runs(250,749,food));
        assertEquals(0,Job.CAKE.runs(0,2000,food));assertEquals(1,Job.CAKE.runs(500,1000,food));
        assertEquals(2,Job.EYES.runs(500,0,Map.of(MC+"spider_eye",6,MC+"brown_mushroom",7)));
        assertEquals(0,Job.EYES.runs(250,0,Map.of(MC+"spider_eye",3,MC+"brown_mushroom",2)));
    }
    @Test void caneSubstitutionUsesOnlySurplusAndNeverManufacturesExtraStock(){
        assertEquals(new Sugar(1,1,2),substitute(1,1));
        assertEquals(new Sugar(0,0,0),substitute(5,0));
        assertEquals(new Sugar(1,3,0),substitute(5,1));
        assertEquals(new Sugar(2,5,1),substitute(5,8));
    }
    @Test void exhaustiveReserveAndContainerConservation(){
        for(int h=0;h<=16;h++)for(int m=0;m<=4;m++)for(int blocks=0;blocks<=4;blocks++)
            for(boolean longer:List.of(true,false))for(int e=0;e<=4;e++){
                var p=Pack.of(RULE,longer,Map.of(HONEY,h,MILK,m));
                var s=liquids(p,blocks,true,true,true);
                assertEquals(h,p.honey().held()+p.honey().spare());
                assertEquals(m,p.milk().held()+p.milk().spare());
                assertTrue(s.honeyMB()+p.honey().held()*250<=h*250+blocks*1000);
                assertEquals(m*1000,s.milkMB()+p.milk().held()*1000);
                var v=Vessel.plan(p.honey().gap(),e,0,3,true);
                assertEquals(v.held()+v.crafts()*3,p.honey().gap()+v.extra());
                assertTrue(v.held()<=e);assertEquals(v.crafts()*3,v.missing());
            }
    }
}
