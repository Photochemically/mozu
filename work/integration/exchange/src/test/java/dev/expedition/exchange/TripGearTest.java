package dev.expedition.exchange;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.Departure.*;
import static dev.expedition.exchange.FieldSupplies.Gauge;
import static dev.expedition.exchange.TripGear.*;
import static dev.expedition.exchange.JourneyBook.Stock;
import static dev.expedition.exchange.TravelRecord.Focus;

class TripGearTest {
    private static final Stock dive=new Stock(4,2,2);
    private static final Gauge full=new Gauge(1,100,100,0);
    private static TripGear air(boolean helmet,boolean reliable,Gauge worn){
        // Even an ocean stone, spare helmet and a full spare tank are not connected.
        return new TripGear(true,Set.of(Mode.DIVE),new Breathing(true,helmet,true,worn,full,true),reliable);
    }
    private static final TripGear fitted=air(true,true,full);
    @Test void allFourDestinationsOfferPrivateChecksAtBothLengths(){
        var dispatcher=new CommandDispatcher<CommandSourceStack>();
        dispatcher.register(DepartureDesk.commands());
        for(var m:Mode.values())for(boolean longer:List.of(false,true)){
            String path=TripCrew.key(m,longer)+" gear";
            var parsed=dispatcher.parse(path,(CommandSourceStack)null);
            assertFalse(parsed.getReader().canRead());
            assertNotNull(parsed.getContext().getCommand());
            assertTrue(dispatcher.parse(path+" confirm",(CommandSourceStack)null).getReader().canRead());
        }
    }
    @Test void defaultAndCustomTargetsAdjustAfterDoublingWithoutChangingTheBase()throws Exception{
        var config=Departure.read(DepartureTest.file());
        assertEquals(new Target(4,1,1),fitted.plan(Mode.DIVE,config.target(Mode.DIVE,false)).target());
        assertEquals(new Target(8,3,3),fitted.plan(Mode.DIVE,config.target(Mode.DIVE,true)).target());
        assertEquals(new Target(4,2,2),config.target(Mode.DIVE,false));
        for(int lights:List.of(1,4,32,64))for(int meals=0;meals<=8;meals++)for(int powders=0;powders<=16;powders++){
            var base=new Stock(lights,meals,powders);
            var actual=fitted.adjust(Mode.DIVE,base);
            assertEquals(new Stock(lights,meals>1?meals-1:meals,powders>1?powders-1:powders),actual);
            assertEquals(base,NONE.adjust(Mode.DIVE,base));
        }
    }
    @Test void requireHalfOfCombinedKnownAirEvenAtOddCapacity(){
        for(int n:new int[]{0,1,20,21,49,50,51,100,101}){
            assertEquals(n>=51,air(true,true,new Gauge(2,n,101,0)).supplied());
            assertEquals(n>=50 && n<=100,air(true,true,new Gauge(2,n,100,0)).supplied());
        }
    }
    @Test void noCreditForCarriedEmptyUncertainOrUnsupportedGear(){
        for(var g:List.of(air(false,true,full),air(true,false,full),air(true,true,full.unknown()),
                air(true,true,Gauge.EMPTY),air(true,true,new Gauge(1,0,100,0)),
                new TripGear(true,Set.of(),new Breathing(false,true,true,full,full,true),true))){
            assertFalse(g.supplied());
            assertEquals(2,g.adjust(Mode.DIVE,dive).meals());
        }
    }
    @Test void maintenanceTakesPrecedenceAtOneFifth(){
        assertFalse(healthy(null));
        for(int damage:new int[]{-1,80,81,99,100,101})assertFalse(healthy(new RepairWatch.Wear("helmet",100,damage)));
        assertTrue(healthy(new RepairWatch.Wear("helmet",100,79)));
        assertTrue(healthy(new RepairWatch.Wear("helmet",101,80)));
        assertFalse(healthy(new RepairWatch.Wear("helmet",101,81)));
    }
    @Test void onlyFreeObservationWithMatchingKitAndLensCounts(){
        for(var m:Mode.values())for(var worn:Mode.values())for(boolean lens:List.of(true,false)){
            var gear=new TripGear(lens,Set.of(worn),null,false);
            var actual=gear.adjust(m,new Stock(8,2,4));
            assertEquals(new Stock(8,2,lens&&m==worn?3:4),actual);
        }
        assertEquals(new Stock(12,2,2),fitted.adjust(Mode.RUIN,new Stock(12,2,2)));
    }
    @Test void focusStillRemovesUnneededPowderButLeavesToolsAndPhysicalSuppliesIntact(){
        var plan=new PackingPlan(Mode.DIVE,false,Focus.WILD,0,0,2,false,false,false);
        var carried=new Stock(4,1,0);
        var target=fitted.adjust(Mode.DIVE,dive);
        assertEquals(carried,plan.target(target));
        var check=DepartureCheck.assess(plan,target,carried,new CrewPersonal.Kit(false,false,false,false),
            false,true,true,fitted.air(),false);
        assertTrue(check.missing().empty());
        assertFalse(check.ready());
        assertEquals(List.of("望远镜","普通书或书与笔"),check.tools());
    }
    @Test void emptyTankIsStillReportedWhenAllBackupItemsArePresent(){
        var plan=new PackingPlan(Mode.DIVE,false,Focus.ALL,0,0,0,false,false,false);
        var gear=air(true,true,new Gauge(1,0,100,0));
        var check=DepartureCheck.assess(plan,gear.adjust(Mode.DIVE,dive),dive,
            new CrewPersonal.Kit(true,true,true,true),true,true,true,gear.air(),false);
        assertTrue(check.missing().empty());
        assertFalse(check.ready());
        assertFalse(check.air().isEmpty());
    }
    @Test void orderUsesRealCountsAndDoesNotMakeTheSavedServingAgain(){
        var physical=new Stock(4,1,1);
        var target=fitted.adjust(Mode.DIVE,dive);
        var plan=ResupplyPlan.reserve(Mode.DIVE,target,physical,HaulPlanTest.planner(Mode.DIVE,Map.of()),
            ProvisionOrderTest.active(Mode.DIVE));
        assertTrue(plan.gaps(true).empty());
        assertTrue(plan.gaps(false).empty());
        assertTrue(plan.make().empty());
        assertEquals(physical,plan.ready());
        assertEquals(new Stock(0,1,1),dive.missing(physical));
    }
    @Test void goalCeilingSurvivesGearChangesAndNewGearCanReduceCollection(){
        var empty=new Stock(0,0,0);
        var reduced=fitted.adjust(Mode.DIVE,dive);
        for(boolean full:List.of(false,true)){
            var intent=new ResupplyIntent(UUID.randomUUID(),null,Mode.DIVE,false,Focus.ALL,full,reduced);
            assertEquals(reduced,intent.limit(dive.missing(empty)));
            assertEquals(empty,intent.limit(reduced.missing(dive)));
            assertEquals(reduced,new ResupplyIntent(intent.owner(),null,Mode.DIVE,false,Focus.ALL,full,dive).limit(reduced));
        }
    }
    private static final String steel=Tempering.STEEL+"helmet";
    private static Outfit outfit(Map<String,Integer> ranks){
        return new Outfit(List.of(new Piece("头部",steel,false,ranks)),false);
    }
    private static StudyUse.Choice quote(String key,int rank,int stock,boolean held,boolean spent){
        var q=new Tempering.Quote(new Tempering.Mark(key,rank),1,3,1);
        return new StudyUse.Choice("头部",steel,held,false,MasterGoods.FIBER,q,
            new StudyUse.Allocation(stock,spent?1:0,0,1,false,false),0);
    }
    @Test void noUpgradeFromHeldCopiesWrongSlotsLowWearOrInsufficientStock(){
        var next=quote(DIG,1,1,false,false);
        for(var ignored:List.of(quote(DIG,2,2,false,false),quote(DIG,1,1,true,false),
                quote(DIG,1,0,false,false),quote(DIG,1,1,false,true),
                new StudyUse.Choice("足部",steel,false,false,next.material(),next.quote(),next.split(),0),
                new StudyUse.Choice("头部",steel,false,false,next.material(),next.quote(),next.split(),1)))
            assertTrue(outfit(Map.of()).next(Mode.DIVE,false,List.of(ignored)).isEmpty());
        for(var o:List.of(new Outfit(List.of(),false),new Outfit(outfit(Map.of()).pieces(),true),
                new Outfit(List.of(new Piece("头部",steel,true,Map.of())),false),
                new Outfit(List.of(new Piece("头部","other",false,Map.of())),false)))
            assertTrue(o.next(Mode.DIVE,false,List.of(next)).isEmpty());
    }
    @Test void suppressRepeatedAdviceAndRankOnlyRelevantFirstSteps(){
        var offers=List.of(quote(LAST,1,1,false,false),quote(BREATH,1,1,false,false),quote(DIG,1,1,false,false));
        var o=outfit(Map.of(BREATH,2));
        assertEquals(DIG,o.next(Mode.DIVE,false,offers).orElseThrow().quote().mark().enchantment());
        assertTrue(o.next(Mode.PATH,false,offers).isEmpty());
        assertEquals(LAST,o.next(Mode.PATH,true,offers).orElseThrow().quote().mark().enchantment());
        var done=outfit(Map.of(DIG,1,BREATH,2,LAST,1));
        for(var m:Mode.values())assertTrue(done.next(m,true,offers).isEmpty());
    }
    @Test void steelHelmetCanBeImprovedWithRealBackupsButCannotReduceThem(){
        var steelOnly=new Breathing(true,false,false,full,Gauge.EMPTY,false);
        var wearing=outfit(Map.of());
        assertTrue(wearing.canConsiderDive(steelOnly));
        assertFalse(new TripGear(true,Set.of(),steelOnly,true).supplied());
        assertFalse(new Outfit(List.of(),false).canConsiderDive(steelOnly));
        assertFalse(wearing.canConsiderDive(air(false,false,full).air()));
        assertFalse(wearing.canConsiderDive(air(true,true,full.unknown()).air()));
        assertFalse(wearing.canConsiderDive(air(true,true,new Gauge(1,20,100,0)).air()));
        assertTrue(wearing.canConsiderDive(fitted.air()));
    }
    @Test void abilitiesNeverSubstituteForUnrelatedEssentials(){
        var o=outfit(Map.of(DIG,1,BREATH,2,GUARD,3,FALL,4));
        assertTrue(TripGearDesk.ability(o,Mode.DIVE).contains("不能代替供气"));
        assertTrue(TripGearDesk.ability(o,Mode.PATH).contains("不能缓降"));
        assertTrue(TripGearDesk.ability(o,Mode.RUIN).contains("另备抗火"));
        assertEquals(Mode.DIVE,route(DIG));
        assertEquals(Mode.PATH,route(FALL));
        assertEquals(Mode.RUIN,route(GUARD));
    }
}
