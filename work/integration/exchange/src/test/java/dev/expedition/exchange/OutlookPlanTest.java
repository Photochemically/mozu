package dev.expedition.exchange;

import com.google.gson.JsonParser;
import com.mojang.brigadier.CommandDispatcher;
import java.nio.file.*;
import java.util.*;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.Discovery.*;
import static dev.expedition.exchange.Discovery.Site.*;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.JourneyBook.*;
import static dev.expedition.exchange.OutlookPlan.*;
import static dev.expedition.exchange.TravelRecord.Focus;

class OutlookPlanTest {
    final UUID owner=UUID.randomUUID();
    final CompoundTag root=new CompoundTag();
    final Discovery data;
    final Set<Site> all=EnumSet.allOf(Site.class);
    final String first="minecraft:zombie",other="born_in_chaos_v1:door_knight";
    final GoalSurvey empty=new GoalSurvey(null,null,Set.of(),Set.of(),GoalRoster.EMPTY);
    OutlookPlanTest()throws Exception{data=Discovery.read(DiscoveryTest.data());}
    Snapshot inventory(Map<String,Integer> items){return new Snapshot(new Stock(0,0,0),-1,0,0,0,0,items);}
    GoalSurvey survey(Map<String,Bestiary.Rank> ranks,GoalRoster roster){
        return new GoalSurvey(null,new Bestiary.Journal(owner,ranks),Set.of(first,other),Set.of(),roster);
    }
    TravelFrame snapshot(Set<Site> leads){
        var reader=new TravelFrame.Reader();
        reader.traces(data,root,owner,all,leads);
        reader.animals(root,owner,Mode.MINE,GoalRoster.EMPTY,k->true);
        return reader.frame();
    }
    OutlookHistory last(){return OutlookHistory.read(root,owner,true,true,data);}
    OutlookPlan build(OutlookResearch home,OutlookHistory last,GoalSurvey survey,GoalLimbo limbo){
        return OutlookPlan.build(home,last,survey,limbo,true);
    }
    @Test void oneStoneVolumeAdvancesOnMultipleRoutesWithOnlyOneReward(){
        root.put(LEDGER,new Journal(owner,Set.of(LIBRARY),Set.of()).write());
        var h=OutlookResearch.read(data,root,owner,all,all,Set.of(),last());
        assertEquals(1,h.steps().size());
        var step=h.steps().get(0);
        assertTrue(step.powder());
        assertEquals(Set.of(Mode.RUIN,Mode.MINE,Mode.PATH),step.routes());
        assertTrue(OutlookPlan.build(h,last(),empty,null,false).routes().stream().allMatch(r->r.steps().isEmpty()));
        var plan=build(h,last(),empty,null);
        assertEquals(Why.CLOSE,plan.routes().get(0).why());
        assertEquals(3,plan.routes().stream().filter(r->r.steps().size()==1).count());
        h=OutlookResearch.read(data,root,owner,all,all,Set.of("minecraft:flint"),last());
        assertEquals(Set.of(Mode.PATH),h.training());
        assertEquals(1,h.steps().size());
        assertEquals(Set.of(Mode.RUIN,Mode.MINE),h.steps().get(0).routes());
        assertFalse(h.steps().get(0).powder());
        assertEquals(1,h.ready());
        var claims=new CompoundTag();
        claims.putString(Volume.STONE.choices.get(1).id(),"gear");
        root.put(Claims.KEY,claims);
        h=OutlookResearch.read(data,root,owner,all,all,Set.of("minecraft:flint"),last());
        assertTrue(h.uncertain());
        assertTrue(h.steps().isEmpty());
    }
    @Test void finalPatternSuggestsItsActualSourceAndDoesNotLeakItsName(){
        String id="minecraft:howl_pottery_sherd";
        var patterns=new HashSet<>(TravelFrame.Paper.of(data).ids());
        assertTrue(patterns.remove(id));
        root.put(LEDGER,new Journal(owner,all,patterns).write());
        var h=OutlookResearch.read(data,root,owner,all,all,Set.of(),last());
        var route=build(h,last(),empty,null).routes().get(0);
        assertEquals(Mode.RUIN,route.mode());
        assertEquals(1,route.steps().size());
        assertTrue(route.steps().get(0).contains("矿脉"));
        assertFalse(route.toString().contains(id));
        var incomplete=EnumSet.allOf(Site.class);
        incomplete.remove(HEARTH);
        var paused=OutlookResearch.read(data,root,owner,incomplete,all,Set.of(id),last());
        assertTrue(paused.steps().isEmpty());
        assertTrue(paused.uncertain());
        var held=OutlookResearch.read(data,root,owner,all,all,Set.of(id),last());
        assertTrue(held.steps().isEmpty());
        assertEquals(Set.of(Mode.MINE),held.training());
    }
    @Test void completionOnlyPointsToTheLastOpenPlace(){
        var stamps=EnumSet.copyOf(Volume.STONE.sites());
        stamps.remove(ECHO);
        root.put(LEDGER,new Journal(owner,stamps,Set.of()).write());
        var home=OutlookResearch.read(data,root,owner,all,all,Set.of(),last());
        assertEquals(1,home.steps().size());
        assertEquals(Set.of(Mode.MINE),home.steps().get(0).routes());
        assertTrue(home.steps().get(0).label().contains("读完"));
    }
    @Test void pairedHistoryOnlyPromotesFreshLeadsThatStillNeedWork(){
        var trip=JourneyBook.start(owner,Mode.MINE,false,inventory(Map.of()));
        root.put(LIVE,trip.write());
        assertTrue(TravelRecord.begin(root,trip,Focus.SITES,snapshot(Set.of())));
        root.put(Bestiary.LEDGER,new Bestiary.Journal(owner,Map.of(first,Bestiary.Rank.SEEN)).write());
        assertTrue(close(root,owner,trip.key(),inventory(Map.of())));
        assertTrue(TravelRecord.finish(root,trip,snapshot(Set.of(ECHO))));
        var previous=last();
        assertEquals(Set.of(first),previous.first());
        assertEquals(Set.of("echo"),previous.leads());
        var home=OutlookResearch.read(data,root,owner,all,Set.of(ECHO),Set.of(),previous);
        var before=build(home,previous,survey(Map.of(first,Bestiary.Rank.SEEN),GoalRoster.EMPTY),null);
        assertEquals(Why.RECENT,before.routes().get(0).why());
        assertEquals(Mode.MINE,before.routes().get(0).mode());
        assertEquals(2,before.routes().get(0).recent());
        home=OutlookResearch.read(data,root,owner,all,Set.of(ECHO),Set.of("minecraft:echo_shard"),previous);
        var later=build(home,previous,survey(Map.of(first,Bestiary.Rank.STUDIED),GoalRoster.EMPTY),null);
        assertTrue(later.routes().stream().noneMatch(r->r.recent()>0));
        assertTrue(later.routes().stream().noneMatch(r->r.why()==Why.RECENT));
        assertEquals(previous,last());
    }
    @Test void noCarryOverFromActiveForeignBrokenOrDisabledSource(){
        var trip=JourneyBook.start(owner,Mode.PATH,true,inventory(Map.of())).finish(inventory(Map.of("minecraft:flint",1)));
        root.put(LAST,trip.write());
        assertEquals(OutlookHistory.NONE,OutlookHistory.read(root,owner,false,true,data));
        assertTrue(OutlookHistory.read(root,UUID.randomUUID(),true,true,data).carried().isEmpty());
        assertEquals(Focus.ALL,last().focus());
        assertFalse(last().uncertain());
        root.putString(TravelRecord.RETURNED,"old");
        assertTrue(last().uncertain());
        assertEquals(Set.of("minecraft:flint"),last().net());
        assertFalse(OutlookHistory.read(root,owner,true,false,data).uncertain());
        root.put(LIVE,JourneyBook.start(owner,Mode.PATH,true,inventory(Map.of())).write());
        assertTrue(last().active());
        assertTrue(last().carried().isEmpty());
        assertFalse(last().uncertain());
        root.putString(LIVE,"broken");
        assertTrue(last().active());
        assertTrue(last().uncertain());
        assertEquals("broken",root.getString(LIVE));
    }
    @Test void noNetCreditForAutomaticRefillLossOrMerelyBringingOldItemsHome(){
        var bag=Map.of("minecraft:paper",2,"minecraft:torch",1);
        var fresh=Map.of("minecraft:paper",2,"minecraft:torch",3,"minecraft:bone",1);
        var live=JourneyBook.start(owner,Mode.DIVE,false,inventory(bag)).refill(Map.of("minecraft:torch",2));
        root.put(LAST,live.finish(inventory(fresh)).write());
        assertEquals(Set.of("minecraft:bone"),last().net());
        assertEquals(fresh.keySet(),last().carried());
        for(int i=0;i<2;i++){
            root.put(LAST,live.finish(new Snapshot(new Stock(0,0,0),-1,0,0,i,1-i,fresh)).write());
            assertTrue(last().uncertain());
            assertTrue(last().net().isEmpty());
        }
    }
    @Test void priorFocusTransfersAcrossRoutesWithoutHidingOtherSuggestions(){
        var home=OutlookResearch.read(data,root,owner,all,Set.of(),Set.of(),OutlookHistory.NONE);
        var last=new OutlookHistory(Mode.RUIN,Focus.POTTERY,Set.of(),Set.of(),Set.of(),Set.of(),false,false);
        var plan=build(home,last,empty,null);
        assertEquals(4,plan.routes().size());
        assertEquals(Mode.DIVE,plan.routes().get(0).mode());
        assertEquals(Why.CONTINUE,plan.routes().get(0).why());
        assertTrue(plan.revisits().isEmpty());
        assertEquals(14,plan.newPlaces().stream().mapToInt(Route::missing).sum());
        assertEquals(20,plan.routes().stream().mapToInt(Route::patterns).sum());
        assertEquals(9,plan.routes().stream().mapToInt(Route::relicSteps).sum());
        assertTrue(plan.routes().stream().allMatch(r->!r.rumor().isBlank()));
        assertFalse(plan.toString().contains("minecraft:"));
        for(var relic:Relic.values())assertFalse(plan.toString().contains(relic.name));
        assertEquals(plan,build(home,last,empty,null));
    }
    @Test void oneCarriedPatternCanChangeWhichDestinationFinishesACrossRouteRelic(){
        var r=Relic.HUSH;
        String a=r.pairs.get(0).get(0),b=r.pairs.get(1).get(0);
        root.put(LEDGER,new Journal(owner,Set.of(ECHO),Set.of()).write());
        var home=OutlookResearch.read(data,root,owner,all,Set.of(HEARTH),Set.of(a),last());
        var top=build(home,last(),empty,null).routes().get(0);
        assertEquals(Mode.DIVE,top.mode());
        assertEquals(Why.FINISH,top.why());
        assertEquals(1,top.finalSteps());
        assertFalse(top.toString().contains(b));
        var complete=OutlookResearch.read(data,root,owner,all,Set.of(HEARTH,COLD),Set.of(a,b),last());
        assertEquals(1,complete.unlocks());
        assertTrue(build(complete,last(),empty,null).routes().stream().noneMatch(x->x.finalSteps()>0));
        assertEquals(Set.of(),data.load(root,owner).patterns());
    }
    @Test void aPossibleLastPieceInStorageDoesNotCountAsHeldOrForceAnExpedition(){
        var r=Relic.HUSH;
        String a=r.pairs.get(0).get(0),b=r.pairs.get(1).get(0);
        root.put(LEDGER,new Journal(owner,Set.of(ECHO,HEARTH),Set.of(a)).write());
        var trip=JourneyBook.start(owner,Mode.DIVE,true,inventory(Map.of())).finish(inventory(Map.of(b,1)));
        root.put(LAST,trip.write());
        var home=OutlookResearch.read(data,root,owner,all,Set.of(COLD),Set.of(),last());
        assertEquals(0,home.unlocks());
        assertEquals(0,home.portable());
        assertEquals(1,home.samples(OutlookResearch.Source.CHECK));
        var plan=build(home,last(),empty,null);
        var dive=plan.routes().stream().filter(r1->r1.mode()==Mode.DIVE).findFirst().orElseThrow();
        assertEquals(Why.CHECK,dive.why());
        assertNotEquals(dive,plan.routes().get(0));
        assertTrue(plan.revisits().contains(dive));
        var carried=OutlookResearch.read(data,root,owner,all,Set.of(COLD),Set.of(b),last());
        assertEquals(1,carried.unlocks());
        assertEquals(1,carried.samples(OutlookResearch.Source.NET));
        assertTrue(carried.checkFirst().isEmpty());
    }
    @Test void optionalRosterNeverTurnsUnplacedOrStudiedCreaturesIntoPromises(){
        var roster=new GoalRoster(Map.of(Mode.RUIN,Map.of(other,Set.of(3)),Mode.PATH,Map.of(other,Set.of(2))));
        var seen=Map.of(other,Bestiary.Rank.SEEN);
        var none=build(OutlookResearch.EMPTY,last(),survey(seen,GoalRoster.EMPTY),null);
        assertEquals(1,none.unplaced());
        assertEquals(1,none.routes().size());
        assertEquals(Mode.MINE,none.routes().get(0).mode());
        assertEquals(0,none.revisits().size());
        var active=build(OutlookResearch.EMPTY,last(),survey(seen,roster),null);
        assertEquals(2,active.revisits().size());
        assertEquals(1,active.newPlaces().size());
        assertEquals(0,active.unplaced());
        assertFalse(active.toString().contains(other));
        var allDone=Map.of(first,Bestiary.Rank.STUDIED,other,Bestiary.Rank.STUDIED);
        assertTrue(build(OutlookResearch.EMPTY,last(),survey(allDone,roster),null).routes().isEmpty());
    }
    @Test void separateLimboAdviceCountsOnlyValidAndEnabledChapters(){
        var full=GoalLimbo.read(root,true,true,true);
        var plan=build(OutlookResearch.EMPTY,last(),empty,full);
        assertEquals(5,plan.anomalies());
        assertEquals(8,plan.stories());
        assertTrue(plan.limbo());
        assertTrue(plan.routes().isEmpty());
        root.putInt(LimboSurvey.KEY,7);
        var quiet=build(OutlookResearch.EMPTY,last(),empty,GoalLimbo.read(root,false,false,false));
        assertTrue(quiet.book());
        assertFalse(quiet.limbo());
        root.putInt(LimboArchive.KEY,31);
        root.putInt(LimboTide.KEY,3);
        root.putInt(LimboShore.KEY,7);
        var done=build(OutlookResearch.EMPTY,last(),empty,GoalLimbo.read(root,true,true,true));
        assertFalse(done.limbo());
        assertFalse(done.uncertain());
        root.putString(LimboArchive.KEY,"malformed");
        root.putInt(LimboShore.KEY,5);
        var bad=build(OutlookResearch.EMPTY,last(),empty,GoalLimbo.read(root,true,true,true));
        assertTrue(bad.uncertain());
        assertEquals(1,bad.stories());
        assertEquals(0,bad.anomalies());
    }
    @Test void completedAndDisabledSourcesDoNotGenerateArtificialTasks(){
        root.put(LEDGER,new Journal(owner,all,Set.copyOf(TravelFrame.Paper.of(data).ids())).write());
        var allDone=OutlookResearch.read(data,root,owner,all,all,Set.of(),last());
        assertEquals(9,allDone.ready());
        assertTrue(build(allDone,last(),empty,null).routes().isEmpty());
        root.remove(LEDGER);
        var disabled=OutlookResearch.read(data,root,owner,Set.of(),all,Set.of("minecraft:paper"),last());
        assertTrue(disabled.uncertain());
        assertTrue(build(disabled,last(),empty,null).routes().isEmpty());
    }
    @Test void optionalPageRulesAreStrictAndCannotDisableDepartureOrGoals()throws Exception{
        var path=Path.of(System.getProperty("modulesDir"),"field_outlook.json");
        var json=JsonParser.parseString(Files.readString(path)).getAsJsonObject().getAsJsonObject("resources")
            .getAsJsonObject("kubejs/data/expedition/expedition_exchange/outlook.json");
        var settings=json.getAsJsonArray("outlook").get(0).getAsJsonObject();
        var dep=DepartureTest.file();
        var goals=JsonParser.parseString("{\"schema\":1,\"goals\":[{\"pageSize\":4}]}");
        for(int n:new int[]{5,6,1,7,0,-1}){
            if(n==5)assertEquals(n,settings.get("pageSize").getAsInt());
            settings.addProperty("pageSize",n);
            var config=Catalog.load(k->switch(k){case "outlook"->json;case "departures"->dep;case "goals"->goals;default->null;},
                k->false,(k,x)->assertEquals("outlook",k));
            boolean valid=n>0 && n<=6;
            assertEquals(valid?n:0,config.outlookPage());
            assertEquals(valid?List.of():List.of("outlook"),config.invalid());
            assertTrue(config.departure().enabled());
            assertEquals(4,config.goalPage());
        }
    }
    @Test void realDispatcherAcceptsBothLengthsButNoOtherPlayerOrSampleId(){
        var d=new CommandDispatcher<CommandSourceStack>();
        d.register(DepartureDesk.commands());
        for(boolean longer:List.of(false,true)){
            for(var page:OutlookDesk.Page.values()){
                var path=page.path(longer);
                assertTrue(accept(d,path));
                if(page==OutlookDesk.Page.OVERVIEW)continue;
                assertTrue(accept(d,path+" 1"));
                assertTrue(accept(d,path+" 256"));
                assertFalse(accept(d,path+" 257"));
                assertFalse(accept(d,path+" 0"));
            }
        }
        assertFalse(accept(d,"trip next @a"));
        assertFalse(accept(d,"trip next home minecraft:paper"));
    }
    boolean accept(CommandDispatcher<CommandSourceStack> d,String cmd){
        var parse=d.parse(cmd,(CommandSourceStack)null);
        return !parse.getReader().canRead() && parse.getContext().getCommand()!=null;
    }
}
