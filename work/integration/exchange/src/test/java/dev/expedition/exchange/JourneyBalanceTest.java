package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.JourneyBook.*;
import static dev.expedition.exchange.JourneyBalance.*;

class JourneyBalanceTest {
    private static final UUID OWNER=UUID.randomUUID();
    private static final Ability KIT=new Ability(true,true), NONE=new Ability(false,false);
    private static final Stock BASE=new Stock(4,2,2), LIGHT=new Stock(4,1,1), EMPTY=new Stock(0,0,0);
    private static final Spares BOTH=new Spares(true,true);
    private static Snapshot snap(Stock pack,Ability a){
        return new Snapshot(pack,50,100,0,0,0,Map.of(),a);
    }
    private static JourneyBook trip(){return JourneyBook.start(OWNER,Mode.DIVE,false,snap(LIGHT,KIT));}

    @Test void oldSavesAreReadableWithoutInferringPastEquipment(){
        var s=new Snapshot(BASE,95,100,23,0,0,Map.of());
        var legacy=JourneyBook.start(OWNER,Mode.DIVE,true,s).finish(s);
        var data=legacy.write();
        assertFalse(data.contains("Warned"));
        assertEquals(9,data.getCompound("Start").size());
        var restored=JourneyBook.read(data,OWNER,true);
        assertNull(restored.start().ability());
        assertEquals(data,restored.write());
        assertEquals(BASE,bill(null,NONE,BOTH,BASE,EMPTY,EMPTY).quick());
    }
    @Test void newSnapshotsAndOneShotFlagsSurviveFurtherUseRefillsDrinksAndReload(){
        var live=trip().use(Use.POTION).notifiedOnce(Use.POTION)
            .refill(Map.of(FieldRation.DIVE.item,2)).drink(CarePlan.Drink.HONEY_BOTTLE).use(Use.MEAL);
        var restored=JourneyBook.read(live.write(),OWNER,false);
        assertEquals(live,restored);
        assertTrue(restored.notified(Use.MEAL));
        assertFalse(restored.notified(Use.POWDER));
        var closed=restored.use(Use.POWDER).notifiedOnce(Use.POWDER).finish(snap(EMPTY,NONE));
        assertEquals(closed,JourneyBook.read(closed.write(),OWNER,true));
        assertEquals(KIT,closed.start().ability());
        assertEquals(NONE,closed.end().ability());
        assertEquals(3,closed.warned());
        assertSame(closed,closed.notifiedOnce(Use.MEAL));
    }
    @Test void damagedOrWronglyTypedFlagsNeverOverwriteHistory(){
        for(int i:new int[]{-1,4,255}){
            var tag=trip().write();
            tag.getCompound("Start").putInt("Ability",i);
            assertThrows(IllegalArgumentException.class,()->JourneyBook.read(tag,OWNER,false));
            var malformed=trip().write();
            malformed.putInt("Warned",i);
            assertThrows(IllegalArgumentException.class,()->JourneyBook.read(malformed,OWNER,false));
        }
        var tag=trip().write();
        tag.getCompound("Start").putString("Ability","0");
        assertThrows(IllegalArgumentException.class,()->JourneyBook.read(tag,OWNER,false));
    }
    @Test void effectiveChangesOnlyAndNoPowderAdviceForUnrelatedGoals(){
        for(int i=0;i<4;i++)assertEquals(i,Ability.read(i).bits());
        assertEquals("",KIT.change(KIT,true));
        assertEquals("",KIT.change(null,true));
        assertEquals("",KIT.change(new Ability(false,true),false));
        assertTrue(NONE.change(KIT,true).contains("单点"));
        assertTrue(KIT.change(NONE,true).contains("水肺"));
    }
    @Test void anExtraBottleReceivedAfterDepartureSuppressesTheOldThresholdHint(){
        var first=trip().use(Use.MEAL);
        assertFalse(depleted(first.key(),Use.MEAL,1,first,LIGHT,true));
        var second=first.use(Use.POTION);
        assertTrue(depleted(second.key(),Use.POTION,2,second,EMPTY,true));
        assertFalse(depleted(second.key(),Use.MEAL,1,second,EMPTY,true));
        var marked=second.notifiedOnce(Use.POTION).use(Use.MEAL).use(Use.POWDER);
        assertFalse(depleted(marked.key(),Use.MEAL,3,marked,EMPTY,true));
        assertTrue(depleted(marked.key(),Use.POWDER,1,marked,EMPTY,true));
        assertFalse(depleted(marked.key(),Use.POWDER,1,marked,new Stock(0,0,1),true));
    }
    @Test void noHintFromAStaleUseOrUnverifiedRead(){
        var first=trip().use(Use.POWDER);
        assertFalse(depleted(first.key(),Use.POWDER,1,null,EMPTY,true));
        assertFalse(depleted(first.key(),Use.POWDER,1,first,EMPTY,false));
        assertFalse(depleted(first.key(),Use.POWDER,1,trip().use(Use.POWDER),EMPTY,true));
        assertFalse(depleted(first.key(),Use.POWDER,1,first.finish(snap(EMPTY,KIT)),EMPTY,true));
        assertFalse(depleted(first.key(),Use.MEAL,0,first,EMPTY,true));
    }
    @Test void separateConfirmedUseFromStashingGiftsAndTopUps(){
        var trip=trip().use(Use.MEAL).use(Use.POTION).use(Use.POWDER)
            .refill(Map.of(FieldRation.DIVE.item,1,FieldFind.DIVE.item,2,FieldFind.MINE.item,1,"minecraft:torch",4))
            .finish(snap(LIGHT,NONE));
        var f=flows(trip);
        assertEquals(new Flows(1,2,1,-1,5,true),f);
        assertTrue(f.report().contains("+1"));
        assertTrue(f.report().contains("-1"));
        assertEquals(2,trip.spent(Use.MEAL));
        assertEquals(1,trip.spent(Use.POWDER));
        var stored=trip().finish(snap(EMPTY,KIT));
        assertEquals(0,stored.spent(Use.POTION));
        assertEquals(-1,flows(stored).otherFood());
        assertEquals("",flows(trip().finish(snap(LIGHT,KIT))).report());
    }
    @Test void noReconciliationAcrossDeathsMissingStacksOrSaturatedCounters(){
        for(int i:new int[]{0,1}){
            var end=new Snapshot(EMPTY,20,100,1,i,1-i,Map.of(),KIT);
            var flows=flows(trip().finish(end));
            assertFalse(flows.reliable());
            assertTrue(flows.report().isEmpty());
        }
        var z=trip();
        var large=new JourneyBook(OWNER,z.key(),Mode.DIVE,false,z.start(),snap(EMPTY,KIT),MAX_USE,0,0,Map.of());
        assertFalse(flows(large).reliable());
    }
    private static Departure.Breathing air(boolean helmet,FieldSupplies.Gauge worn,FieldSupplies.Gauge spare){
        return new Departure.Breathing(true,helmet,true,worn,spare,false);
    }
    @Test void spareAirRequiresOneVerifiedTankAndAUsableHelmet(){
        var empty=FieldSupplies.Gauge.EMPTY;
        var half=empty.add(50,100);
        var low=empty.add(49,100);
        assertTrue(Spares.reconnect(air(true,low,half),true,false));
        assertTrue(Spares.reconnect(air(false,half,empty),false,true));
        assertTrue(Spares.reconnect(air(false,empty,half),false,true));
        assertFalse(Spares.reconnect(air(false,empty,half),false,false));
        assertFalse(Spares.reconnect(air(true,low,low),true,false));
        assertFalse(Spares.reconnect(air(false,low,empty),false,true));
        assertFalse(Spares.reconnect(air(true,low,half),false,false));
        assertFalse(Spares.reconnect(air(true,empty,half.unknown()),true,false));
        assertFalse(Spares.reconnect(air(true,empty,half.add(60,100)),true,false));
        assertFalse(Spares.reconnect(air(true,empty.unknown(),half),true,false));
        assertFalse(Spares.reconnect(null,true,true));
    }
    @Test void quickDefersOnlyRecoverableExtrasNotTheSafetyUnit(){
        var paused=bill(KIT,NONE,BOTH,BASE,LIGHT,EMPTY);
        assertEquals(new Stock(0,1,1),paused.gap());
        assertEquals(EMPTY,paused.quick());
        assertFalse(paused.pause().isEmpty());
        assertEquals(LIGHT,bill(KIT,NONE,BOTH,BASE,EMPTY,EMPTY).quick());
        assertEquals(BASE,bill(KIT,NONE,new Spares(false,false),BASE,EMPTY,EMPTY).quick());
        assertEquals(new Stock(4,2,1),bill(KIT,NONE,new Spares(true,false),BASE,EMPTY,EMPTY).quick());
        assertEquals(new Stock(4,1,2),bill(KIT,NONE,new Spares(false,true),BASE,EMPTY,EMPTY).quick());
        assertEquals(BASE,bill(KIT,null,BOTH,BASE,EMPTY,EMPTY).quick());
        assertEquals(LIGHT,bill(KIT,KIT,BOTH,LIGHT,EMPTY,EMPTY).quick());
        assertEquals(LIGHT,bill(KIT,NONE,BOTH,LIGHT,EMPTY,EMPTY).quick());
    }
    @Test void onHandAndCraftedSuppliesCanOnlyShrinkTheOrder(){
        var ready=bill(KIT,NONE,BOTH,BASE,new Stock(1,0,2),new Stock(4,1,0));
        assertEquals(new Stock(3,2,0),ready.missing());
        assertEquals(new Stock(0,1,0),ready.gap());
        assertTrue(ready.prepare());
        assertTrue(ready.quick().empty());
        assertEquals(new Stock(8,3,3),bill(KIT,NONE,BOTH,new Stock(8,4,4),EMPTY,EMPTY).quick());
        assertEquals(0,bill(KIT,NONE,BOTH,new Stock(4,2,0),EMPTY,EMPTY).quick().powders());
    }
    @Test void plannedQuickQuantityNeverExceedsTheActualShortage(){
        var random=new Random(94);
        for(int i=0;i<4096;i++){
            var base=new Stock(random.nextInt(24),random.nextInt(7),random.nextInt(7));
            var held=new Stock(random.nextInt(20),random.nextInt(6),random.nextInt(6));
            var made=new Stock(random.nextInt(10),random.nextInt(6),random.nextInt(6));
            var plan=bill(Ability.read(random.nextInt(4)),Ability.read(random.nextInt(4)),
                new Spares(random.nextBoolean(),random.nextBoolean()),base,held,made);
            assertEquals(base.missing(held).missing(made),plan.gap());
            assertTrue(plan.quick().missing(plan.gap()).empty());
            var deferred=plan.gap().missing(plan.quick());
            assertEquals(0,deferred.lights());
            assertTrue(deferred.meals()<=1 && deferred.powders()<=1);
            assertTrue(base.meals()==0 || held.meals()+made.meals()+plan.quick().meals()>=1);
            assertTrue(base.powders()==0 || held.powders()+made.powders()+plan.quick().powders()>=1);
        }
    }
}