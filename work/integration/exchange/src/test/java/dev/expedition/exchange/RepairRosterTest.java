package dev.expedition.exchange;

import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.RepairRoster.*;
import static dev.expedition.exchange.Weaves.Quality;

class RepairRosterTest {
    static final Supply PART=Supply.plain("immersiveengineering:component_steel");
    static final Supply GOOD=new Supply("silentgear:crimson_steel_dust",Quality.S,-1);
    static final Maintenance.Rule BASE=new Maintenance.Rule(PART.id(),35,192,2,2);
    static final Maintenance.Rule FINE=new Maintenance.Rule(GOOD.id(),50,278,2,2);
    static Job plain(String label,int damage){
        return new Job(label,500,damage,List.of(new Route(ordinary(BASE,500,damage,7))));
    }
    static Job advanced(String label,int damage){
        var routes=new ArrayList<>(plain(label,damage).choices());
        for(int i=1;i<=2;i++){
            var route=mixed(GOOD,FINE,i,BASE,500,damage,7,false);
            if(route!=null)routes.add(route);
        }
        return new Job(label,500,damage,routes);
    }
    @Test void deployedSwitchIsOptionalAndRejectsUnknownLimits()throws Exception{
        var data=JsonParser.parseString(Files.readString(Path.of(System.getProperty("modulesDir"),"set_service.json")))
            .getAsJsonObject().getAsJsonObject("resources").getAsJsonObject("kubejs/data/expedition/expedition_exchange/roster.json");
        assertTrue(RepairWatch.read(data));
        assertFalse(Catalog.load(k->null,k->false,(n,e)->fail(n)).roster());
        assertTrue(Catalog.load(k->k.equals("roster")?data:null,k->false,(n,e)->fail(n)).roster());
        data.addProperty("critical",99);
        var bad=Catalog.load(k->k.equals("roster")?data:null,k->false,(n,e)->assertEquals("roster",n));
        assertFalse(bad.roster());
        assertEquals(List.of("roster"),bad.invalid());
    }
    @Test void oneLedgerForFourArmorSlotsAndBothHands(){
        assertEquals(6,new HashSet<>(RepairWatch.SLOTS).size());
        var jobs=RepairWatch.SLOTS.stream().map(s->plain(RepairWatch.place(s),480)).toList();
        var plan=solve(jobs,Map.of(PART,11));
        assertEquals(6,plan.rows().size());
        assertEquals(3,plan.ready());
        assertEquals(7,plan.needs().get(PART).missing());
        assertEquals(370,plan.rows().get(3).after());
        assertEquals(20,plan.rows().get(5).after());
        assertThrows(IllegalArgumentException.class,()->solve(Collections.nCopies(7,plain("x",10)),Map.of()));
    }
    @Test void detailedDrawsFollowTheWinningPlanAndFlagPartialNativeWork(){
        var nativeStep=vanilla(PART,400,225,2,64);
        var nativeJob=new Job("shield",400,225,List.of(new Route(nativeStep)));
        var plan=compare(List.of(nativeJob,advanced("steel",420)),Map.of(PART,2,GOOD,1)).chosen();
        assertEquals(List.of("steel","shield"),plan.rows().stream().map(r->r.job().place()).toList());
        var steel=plan.rows().get(0).draws();
        assertEquals(List.of(1,1),steel.stream().map(Draw::allocated).toList());
        assertFalse(steel.get(1).waitForFullStack());
        var shield=plan.rows().get(1).draws().get(0);
        assertEquals(1,shield.allocated());
        assertEquals(2,shield.missing());
        assertTrue(shield.waitForFullStack());
        assertEquals(new Need(4,2),plan.needs().get(PART));
        assertEquals(275,plan.rows().get(1).after());
        assertFalse(solve(List.of(nativeJob),Map.of(PART,3)).rows().get(0).draws().get(0).waitForFullStack());
    }
    @Test void urgentSlotsGoFirstEvenWhenOtherItemsNeedLess(){
        var plan=solve(List.of(plain("spare",1),plain("worn",480)),Map.of(PART,3));
        assertEquals("worn",plan.rows().get(0).job().place());
        assertTrue(plan.rows().get(0).ready());
        assertEquals(0,plan.rows().get(1).covered());
    }
    @Test void gradedStockIsRetainedWhenOrdinaryCoverageIsEnough(){
        var plan=solve(List.of(advanced("one",480),advanced("two",5)),Map.of(PART,4,GOOD,10));
        assertEquals(2,plan.ready());
        assertEquals(Map.of(PART,new Need(4,4)),plan.needs());
        assertEquals(3,plan.fees(n->n*n).visits());
        assertEquals(11,plan.fees(n->n*n).peak());
        assertEquals(121+81+81,plan.fees(n->n*n).points());
        assertEquals(-1,plan.fees(n->{throw new LinkageError();}).points());
    }
    @Test void compareUsesOneSnapshotAndOnlySpendsRareWhenCoverageImproves(){
        var j=advanced("head",420);
        var best=compare(List.of(j),Map.of(PART,1,GOOD,1));
        assertEquals(0,best.plain().ready());
        assertEquals(1,best.chosen().ready());
        assertEquals(1,best.chosen().safeCount());
        var keep=compare(List.of(j),Map.of(PART,3,GOOD,1));
        assertSame(keep.plain(),keep.chosen());
        var extra=vanilla(Supply.plain("example:metal"),500,420,0,64);
        var choices=new ArrayList<>(j.choices());
        choices.add(new Route(extra));
        var nativePlan=compare(List.of(new Job(j.place(),500,420,choices)),Map.of(extra.material(),4));
        assertEquals(0,nativePlan.plain().ready());
        assertEquals(1,nativePlan.chosen().ready());
        assertEquals(0,nativePlan.chosen().rare());
    }
    @Test void differentRecipesCannotClaimTheSameUnitAndTheCombinedPathCanUseAnAlternative(){
        var nativeStep=vanilla(PART,400,80,0,64);
        var fixed=new Job("native",400,80,List.of(new Route(nativeStep)));
        var plans=List.of(advanced("armor",120),fixed);
        var scarce=solve(plans,Map.of(PART,1));
        assertEquals(1,scarce.ready());
        assertEquals(1,scarce.needs().get(PART).missing());
        var both=solve(plans,Map.of(PART,1,GOOD,1));
        assertEquals(2,both.ready());
        assertEquals(1,both.needs().get(GOOD).allocated());
        assertEquals(1,both.needs().get(PART).allocated());
    }
    @Test void oneGradedUnitThenOrdinaryFinishingWorkUsesTwoSeparateFees(){
        var plan=solve(List.of(advanced("one",420)),Map.of(PART,1,GOOD,1));
        assertEquals(1,plan.ready());
        assertEquals(List.of(Method.GRADE,Method.INDUSTRY),plan.rows().get(0).route().steps().stream().map(Step::method).toList());
        assertEquals(2,plan.fees(n->n).visits());
        assertEquals(18,plan.fees(n->n).levels());
        assertEquals(9,plan.fees(n->n).peak());
    }
    @Test void multiVisitGradeDoesNotChargeAFinalPhantomUnit(){
        var grade=new Maintenance.Rule(GOOD.id(),15,110,2,2);
        var route=mixed(GOOD,grade,5,BASE,500,350,2,false);
        assertEquals(350,route.restored());
        assertEquals(new WorkshopCare.Total(3,5,6,4),route.steps().get(0).bill());
        assertNull(mixed(GOOD,grade,6,BASE,500,350,2,false));
        assertNull(mixed(GOOD,grade,1,BASE,500,350,39,false));
    }
    @Test void preserveOneStoneAcrossRepeatedSlotsAndCountTheRestOnce(){
        var stone=Supply.plain("enigmaticlegacy:ocean_stone");
        var stoneRule=new Maintenance.Rule(stone.id(),50,960,8,1);
        var large=mixed(stone,stoneRule,1,BASE,500,245,0,true);
        var job=new Job("head",500,245,List.of(plain("a",245).choices().get(0),large));
        var pair=List.of(job,job);
        assertEquals(0,solve(pair,Map.of(stone,1)).ready());
        var plan=solve(pair,Map.of(stone,2));
        assertEquals(1,plan.ready());
        assertEquals(new Need(1,1),plan.needs().get(stone));
        assertEquals(2,solve(pair,Map.of(stone,3)).ready());
    }
    @Test void kitSlotIsExclusiveAndPartialRepairIsNotAFullBill(){
        Supply a=new Supply("silentgear:azure_repair_kit",Quality.NONE,1);
        Supply b=new Supply(a.id(),Quality.NONE,2);
        var ra=new Route(new Step(Method.KIT,a,1,100,0,null));
        var rb=new Route(new Step(Method.KIT,b,1,100,0,null));
        var job=new Job("x",1000,110,List.of(ra,rb));
        var one=solve(List.of(job,job),Map.of(a,99));
        assertEquals(0,one.ready());
        assertEquals(2,one.unresolved());
        assertEquals(100,one.rows().stream().mapToInt(Row::covered).sum());
        assertEquals(200,solve(List.of(job,job),Map.of(a,1,b,1)).rows().stream().mapToInt(Row::covered).sum());
        assertEquals(0,one.fees(n->n).visits());
    }
    @Test void silentGearKeepsGradeSeparateAndSplitsForSecondItem(){
        var raw=Supply.plain(GOOD.id());
        var options=new ArrayList<Route>();
        GearRepair.looseRoutes(options,GOOD,90,2,64,50,50,1,1,1);
        var job=new Job("tool",300,90,options);
        assertEquals(0,solve(List.of(job),Map.of(raw,64)).ready());
        var both=solve(List.of(job,job),Map.of(GOOD,3));
        assertEquals(1,both.ready());
        assertEquals(140,both.rows().stream().mapToInt(Row::covered).sum());
        assertEquals(3,both.needs().get(GOOD).allocated());
        assertEquals(0,both.fees(n->n).visits());
    }
    @Test void sameItemLowerGradeFirstEvenWhenHigherQualityIsEarlier(){
        var cheap=new Supply(GOOD.id(),Quality.C,-1);
        var options=new ArrayList<Route>();
        for(var key:List.of(GOOD,cheap))GearRepair.looseRoutes(options,key,10,1,64,20,0,1,1,0);
        var plan=solve(List.of(new Job("tool",100,10,options)),Map.of(cheap,1,GOOD,1));
        assertEquals(Set.of(cheap),plan.needs().keySet());
    }
    @Test void gridAndAnvilLimitsAreRespected(){
        var options=new ArrayList<Route>();
        GearRepair.looseRoutes(options,PART,4000,64,16,1,1,1,1,1);
        assertEquals(24,options.size());
        assertEquals(8,options.stream().filter(r->r.steps().get(0).method()==Method.GRID).count());
        assertEquals(16,options.stream().mapToInt(Route::restored).max().orElseThrow());
        assertEquals(5,vanilla(PART,101,101,0,64).units());
        assertNull(vanilla(PART,3,2,0,64));
        assertNull(vanilla(PART,101,101,35,64));
        assertNull(vanilla(PART,101,101,1,4));
        assertNull(vanilla(GOOD,101,101,1,64));
    }
    @Test void largeChoiceSetsRemainBoundedAndDeterministic(){
        var options=new ArrayList<Route>();
        var stock=new TreeMap<Supply,Integer>(Comparator.comparing(Supply::id));
        for(int i=0;i<36;i++){
            var key=Supply.plain("fixture:part_"+i);
            stock.put(key,64);
            GearRepair.looseRoutes(options,key,800,64,64,17,17,1,1,1);
        }
        assertEquals(64,bounded(options).size());
        var jobs=Collections.nCopies(6,new Job("armor",1000,800,options));
        var plan=solve(jobs,stock);
        assertTrue(plan.limited());
        assertEquals(plan,solve(jobs,stock));
        assertEquals(6*39,plan.needs().values().stream().mapToInt(Need::allocated).sum());
        plan.needs().forEach((id,need)->assertTrue(need.allocated()<=stock.get(id)));
    }
    @Test void everyStockSplitConservesMaterialsAcrossSixSlots(){
        var jobs=List.of(advanced("a",490),advanced("b",473),advanced("c",321),
            advanced("d",206),advanced("e",100),advanced("f",10));
        for(int n=0;n<=16;n++)for(int g=0;g<=12;g++){
            var stocks=Map.of(PART,n,GOOD,g);
            var copy=Map.copyOf(stocks);
            var plan=solve(jobs,stocks);
            assertEquals(copy,stocks);
            assertEquals(6,plan.rows().size());
            plan.needs().forEach((k,v)->{
                assertEquals(Math.min(v.units(),stocks.get(k)),v.allocated());
                if(k.equals(GOOD))assertEquals(0,v.missing());
            });
            var sums=new HashMap<Supply,Integer>();
            for(var row:plan.rows()){
                for(var draw:row.draws()){
                    assertTrue(draw.allocated()>=0 && draw.missing()>=0);
                    sums.merge(draw.step().material(),draw.allocated(),Integer::sum);
                }
                assertTrue(row.covered()>=0 && row.covered()<=row.job().damage());
                assertEquals(row.after()==row.job().max(),row.ready());
            }
            plan.needs().forEach((key,need)->assertEquals(need.allocated(),sums.get(key)));
            if(n>=13)assertEquals(6,plan.ready());
        }
    }
    @Test void lowWearAlertsOnlyOnEntryWorseningOrReplacement(){
        var safe=new RepairWatch.Wear("x",100,79);
        var low=new RepairWatch.Wear("x",100,80);
        var critical=new RepairWatch.Wear("x",100,95);
        assertFalse(safe.alert(null));
        assertTrue(low.alert(safe));
        assertFalse(low.alert(low));
        assertTrue(critical.alert(low));
        assertFalse(low.alert(critical));
        assertTrue(low.alert(new RepairWatch.Wear("y",100,81)));
        assertTrue(new RepairWatch.Wear("x",100,100).alert(critical));
        assertFalse(new RepairWatch.Wear("x",101,80).alert(safe));
    }
}
