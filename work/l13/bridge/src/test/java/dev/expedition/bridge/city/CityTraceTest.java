package dev.expedition.bridge.city;

import com.google.gson.Gson;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.bridge.city.CityTrace.*;
import static dev.expedition.bridge.city.CityDanger.*;
import static dev.expedition.bridge.city.CityPlan.*;
import static dev.expedition.bridge.city.CityRoom.State;
import static dev.expedition.bridge.city.CityPressure.Point;

class CityTraceTest {
    static final Point CENTER=new Point(-3,71,22);
    static final Rules R=Rules.defaults();
    static Preview preview(State room,Rules rules){
        Band b=band(Zone.BUILDING,room);
        Map<Source,Reason> forecasts=new EnumMap<>(Source.class);
        for(var s:Source.values())if(s.managed())forecasts.put(s,decide(rules,b,s,false,Count.EMPTY).reason());
        return new Preview(CENTER,Status.OK,Zone.BUILDING,room,b,rules.local(b),Count.EMPTY,CityFormation.Stock.EMPTY,forecasts,Load.EMPTY);
    }
    static CityTrace sample(Rules rules) {
        return new CityTrace("lostcities:lostcity",100,rules,CityFormation.Policy.defaults(),CityFarm.Limits.defaults(),preview(State.DARK,rules));
    }
    static Key position(String id,Stage stage) {
        return new Key(stage,Status.OK,Zone.STREET,id,Mark.NONE,"NATURAL",Source.NATURAL,null,null,null,false,false,false,false,null,false);
    }
    static Tally attempt(CityTrace trace,String raw,State room,Mark mark,Count counts,boolean prior) {
        return attempt(trace,raw,room,mark,counts,prior,UUID.randomUUID());
    }
    static Tally attempt(CityTrace trace,String raw,State room,Mark mark,Count counts,boolean prior,UUID event){
        var source=Source.of(raw);
        var b=band(Zone.BUILDING,room);
        boolean exempt=prior||!source.managed();
        var v=decide(trace.rules,b,source,exempt,counts);
        return trace.record(new Key(Stage.JOIN,Status.OK,Zone.BUILDING,"minecraft:zombie",mark,
                raw==null?"UNVERIFIED":raw,source,CityFormation.Role.FRONT,b,v.reason(),prior,v.deny(),v.wouldDeny(),source==Source.CAGE,source==Source.CAGE?new Point(4,71,22):null,false),
                new Evidence(110,CENTER,room,counts,CityFormation.Stock.EMPTY,exempt,
                        source==Source.CAGE?new Load(new CityFarm.Traffic(counts.source(),counts.source(),counts.source()),0,0):Load.EMPTY,source==Source.CAGE?event:null));
    }
    static CityTrace cases(Rules rules) {
        var w=sample(rules);
        w.record(position("minecraft:zombie",Stage.POSITION),null);
        w.record(position("test:hostile",Stage.POSITION_DENIED),null);
        w.record(position("minecraft:zombie",Stage.FINALIZE),null);
        attempt(w,"NATURAL",State.UNCHECKED,Mark.APOTH_MINIBOSS,Count.EMPTY,false).finish(true,false);
        attempt(w,"NATURAL",State.UNCHECKED,Mark.APOTH_MINIBOSS,Count.EMPTY,false).finish(false,true);
        attempt(w,null,State.UNCHECKED,Mark.APOTH_BOSS,Count.EMPTY,false).finish(true,false);
        attempt(w,"COMMAND",State.UNCHECKED,Mark.NONE,Count.EMPTY,false).finish(true,false);
        attempt(w,"REINFORCEMENT",State.UNCHECKED,Mark.NONE,Count.EMPTY,true).finish(false,true);
        attempt(w,"PATROL",State.OPEN,Mark.NONE,Count.EMPTY,false).finish(false,false);
        boolean deny=rules.mode()==Mode.ENFORCE;
        attempt(w,"SPAWNER",State.UNCHECKED,Mark.NONE,new Count(3,7,4,20),false).finish(!deny,deny);
        attempt(w,"EVENT",State.LIVING,Mark.NONE,Count.EMPTY,false).finish(!deny,deny);
        return w;
    }
    @Test void boundedCylinderAndLifetime(){
        var w=sample(R);
        assertTrue(w.accepts(100,CENTER));
        assertFalse(w.accepts(99,CENTER));
        assertTrue(w.accepts(2499,new Point(29,81,22)));
        assertFalse(w.accepts(2500,CENTER));
        assertFalse(w.accepts(101,new Point(29,81,23)));
        assertEquals(2500,w.report(4000,preview(State.DARK,R)).until());
    }
    @Test void laterCancellationAndUnverifiedTransfersCannotBeCalledSuccessfulNaturalSpawns(){
        var report=cases(R).report(500,preview(State.LIVING,R));
        assertFalse(report.runtimeAcceptancePassed());
        var row=report.rows().stream().filter(r->r.key().stage()==Stage.JOIN&&r.key().source()==Source.NATURAL)
                .findFirst().orElseThrow();
        assertEquals(2,row.seen());assertEquals(1,row.present());assertEquals(1,row.cancelled());
        assertEquals(0,row.pending());assertFalse(row.key().deny());
        assertEquals(2,report.rows().stream().filter(r->r.key().deny()).mapToInt(Row::cancelled).sum());
        assertFalse(report.rows().stream().anyMatch(r->r.key().source()==Source.UNVERIFIED&&r.key().deny()));
    }
    @Test void incompleteTickAndDuplicateConfirmationAreNotSuccessful(){
        var w=sample(R);
        var tally=attempt(w,"NATURAL",State.OPEN,Mark.NONE,Count.EMPTY,false);
        assertEquals(1,w.report(110,preview(State.OPEN,R)).rows().get(0).pending());
        tally.finish(false,false);
        assertEquals(1,w.report(111,preview(State.OPEN,R)).rows().get(0).missing());
        assertThrows(IllegalStateException.class,()->tally.finish(true,false));
    }
    @Test void overflowRemainsVisibleAndAnExistingBucketCanContinue(){
        var w=sample(R);
        for(int i=0;i<MAX_KEYS+2;i++)w.record(position("test:m"+i,Stage.POSITION),null);
        w.record(position("test:m0",Stage.POSITION),null);
        var r=w.report(300,preview(State.OPEN,R));
        assertEquals(2,r.dropped());assertEquals(MAX_KEYS,r.rows().size());
        assertEquals(2,r.rows().get(0).seen());
    }
    @Test void distinctObserversShareAnAdmissionNotTheirWindowOrExport(){
        var windows=new CityWindows();var a=new UUID(0,1);var b=new UUID(0,2);
        var p=new CityPressure<Object>();
        assertTrue(windows.begin(a,100,sample(R)));assertTrue(windows.begin(b,100,sample(R)));
        assertTrue(windows.watching(100,CENTER));assertFalse(windows.watching(2500,CENTER));
        var next=new Object();p.reserve(110,next,CENTER,Source.CAGE);
        for(var w:windows.all())attempt(w,"SPAWNER",State.DARK,Mark.NONE,Count.EMPTY,false).finish(true,false);
        assertEquals(1,p.count(110,Source.CAGE,new CityPressure.Live<>(CENTER)).dimension());
        assertTrue(windows.begin(a,115,sample(R)));
        assertTrue(windows.get(a).report(120,preview(State.DARK,R)).rows().isEmpty());
        var report=windows.get(b).report(120,preview(State.DARK,R));
        assertEquals(1,report.rows().get(0).present());
        assertFalse(new Gson().toJson(report).contains(b.toString()));
        assertEquals(report.windowId(),windows.get(b).report(125,preview(State.DARK,R)).windowId());
        assertNotEquals(report.windowId(),windows.get(a).report(125,preview(State.DARK,R)).windowId());
        assertNull(new CityWindows().get(a));
    }
    @Test void onlyTheFirstActualOverlappingJoinCanBeComparedAcrossWindows(){
        var windows=new CityWindows();
        var one=sample(R);var two=sample(R);
        assertTrue(windows.begin(new UUID(0,1),100,one));
        assertNull(windows.overlap(110,CENTER));
        assertTrue(windows.begin(new UUID(0,2),100,two));
        assertNull(windows.overlap(110,new Point(-3,82,22)));
        assertNull(windows.overlap(2500,CENTER));
        var event=windows.overlap(110,CENTER);
        assertNotNull(event);
        assertNotEquals(event,windows.overlap(110,CENTER));
        var k=new Key(Stage.JOIN,Status.OK,Zone.BUILDING,"minecraft:zombie",Mark.NONE,
                "NATURAL",Source.NATURAL,CityFormation.Role.FRONT,Band.BUILDING,Reason.PASS,false,false,false,false,null,true);
        var e=new Evidence(110,CENTER,State.DARK,Count.EMPTY,CityFormation.Stock.EMPTY,false,Load.EMPTY);
        var tally=one.record(k,e,event);
        assertSame(tally,one.record(k,e,windows.overlap(110,CENTER)));
        assertNull(tally.row(k).witness().outcome());
        tally.finish(false,false,true);tally.finish(true,false);
        assertEquals(new Witness(event,Outcome.DEPARTED),tally.row(k).witness());
        assertEquals(1,tally.row(k).present());
        two.record(k,e).finish(true,false);
        var later=two.record(k,e,event);later.finish(true,false);
        assertNull(later.row(k).witness());
        assertThrows(IllegalArgumentException.class,()->one.record(position("minecraft:zombie",Stage.POSITION),null,event));
    }
    @Test void activeWindowsSurviveOverflowAndExpiredSlotsRecycle(){
        var windows=new CityWindows();
        for(int i=0;i<CityWindows.MAX;i++)assertTrue(windows.begin(new UUID(1,i),100,sample(R)));
        assertFalse(windows.begin(null,2499,sample(R)));assertNull(windows.get(null));
        var next=new CityTrace("lostcities:lostcity",2500,R,CityFormation.Policy.defaults(),CityFarm.Limits.defaults(),preview(State.DARK,R));
        assertTrue(windows.begin(null,2500,next));
        assertEquals(CityWindows.MAX,windows.all().size());assertSame(next,windows.get(null));
    }
    @Test void onlyAConfirmedEarlyLeaveIsRecordedAsDeparted(){
        var w=sample(R);
        var t=attempt(w,"SPAWNER",State.DARK,Mark.NONE,Count.EMPTY,false);t.finish(false,false,true);
        attempt(w,"SPAWNER",State.DARK,Mark.NONE,Count.EMPTY,false).finish(false,true,false);
        attempt(w,"SPAWNER",State.DARK,Mark.NONE,Count.EMPTY,false).finish(false,false,false);
        var r=w.report(110,preview(State.DARK,R)).rows().get(0);
        assertEquals(1,r.departed());assertEquals(1,r.cancelled());assertEquals(1,r.missing());assertEquals(0,r.pending());
        assertThrows(IllegalStateException.class,()->t.finish(false,false,true));
    }
    static CityTrace farmSample(){
        var w=sample(R);var cage=new Point(4,71,22);
        for(int i=0;i<5;i++){
            var n=new Count(0,1,0,i);
            var traffic=new CityFarm.Traffic(i,i,i);
            var v=CityFarm.gate(R.mode(),decide(R,Band.BUILDING,Source.CAGE,false,n),Source.CAGE,CityFarm.Limits.defaults(),cage,traffic);
            var key=new Key(Stage.JOIN,Status.OK,Zone.BUILDING,"minecraft:zombie",Mark.NONE,"SPAWNER",
                    Source.CAGE,CityFormation.Role.FRONT,v.band(),v.reason(),false,v.deny(),v.wouldDeny(),false,cage,false);
            w.record(key,new Evidence(110+i,CENTER,State.DARK,n,CityFormation.Stock.EMPTY,false,
                    new Load(traffic,1,i))).finish(false,v.deny(),!v.deny());
        }
        return w;
    }
    static void writeSamples(Path dir) throws Exception {
        var windows=new CityWindows();
        for(int i=0;i<2;i++){
            var p=preview(State.DARK,R);
            var pos=new Point(-3,71+6*i,22);
            var initial=new Preview(pos,p.status(),p.zone(),p.room(),p.band(),p.localLimit(),p.natural(),p.stock(),p.forecast(),p.load());
            windows.begin(new UUID(0,i),100,new CityTrace("lostcities:lostcity",100,R,CityFormation.Policy.defaults(),CityFarm.Limits.defaults(),initial));
        }
        var token=windows.overlap(110,CENTER);
        for(var w:windows.all()){
            var k=new Key(Stage.JOIN,Status.OK,Zone.BUILDING,"minecraft:zombie",Mark.NONE,
                    "NATURAL",Source.NATURAL,CityFormation.Role.FRONT,Band.BUILDING,Reason.PASS,false,false,false,false,null,true);
            var e=new Evidence(110,CENTER,State.DARK,Count.EMPTY,CityFormation.Stock.EMPTY,false,Load.EMPTY);
            w.record(k,e,token).finish(true,false);
            w.record(k,e).finish(false,true);
            var p=preview(State.DARK,R);
            var current=new Preview(w.center,p.status(),p.zone(),p.room(),p.band(),p.localLimit(),p.natural(),p.stock(),p.forecast(),p.load());
            Files.writeString(dir.resolve("spawn-overlap-"+w.center.y()+".json"),new Gson().toJson(w.report(130,current)));
        }
        var night=sample(R);
        night.frame(new CityNight.Frame(100,12999,CityNight.Range.CLOSE,true,true,false,11));
        night.frame(new CityNight.Frame(120,13000,CityNight.Range.IN_RANGE,true,true,false,0));
        for(var step:CityNight.Step.values())night.night.phase(step,Zone.BUILDING,14000,121,CENTER,()->0);
        night.night.phase(CityNight.Step.TYPE_FAIL,Zone.STREET,14000,122,CENTER,()->2);
        night.night.phase(CityNight.Step.SEARCH,Zone.OUTSIDE,14000,123,CENTER,()->0);
        night.night.phase(CityNight.Step.MOB_PASS,Zone.CELLAR,0,124,CENTER,()->0);
        attempt(night,"NATURAL",State.DARK,Mark.NONE,Count.EMPTY,false).finish(true,false);
        for(boolean deny:List.of(true,false)){
            var counts=deny?new Count(7,7,0,0):Count.EMPTY;
            var k=new Key(Stage.JOIN,Status.OK,Zone.BUILDING,"minecraft:zombie",Mark.APOTH_MINIBOSS,
                    "NATURAL",Source.NATURAL,CityFormation.Role.FRONT,Band.BUILDING,deny?Reason.LOCAL:Reason.PASS,
                    false,deny,deny,false,null,true);
            night.record(k,new Evidence(130,CENTER,State.DARK,counts,CityFormation.Stock.EMPTY,false,Load.EMPTY))
                    .finish(!deny,deny);
        }
        Files.writeString(dir.resolve("spawn-night.json"),new Gson().toJson(night.report(139,preview(State.DARK,R))));
        Files.writeString(dir.resolve("spawn-farm.json"),new Gson().toJson(farmSample().report(120,preview(State.DARK,R))));
        var group=sample(R);
        group.record(new Key(Stage.BOSS_REJECTED,Status.OK,Zone.BUILDING,"minecraft:stray",Mark.APOTH_BOSS,
                "APOTH_NATURAL",Source.NATURAL,CityFormation.Role.RANGED,Band.BUILDING,Reason.ELITE,false,true,true,false,null,false),
                new Evidence(110,CENTER,State.UNCHECKED,new Count(2,2,0,0),new CityFormation.Stock(1,1,0,0,0,1),false,Load.EMPTY));
        group.record(new Key(Stage.JOIN,Status.OK,Zone.BUILDING,"mutantmonsters:creeper_minion",Mark.NONE,
                "MUTANT_MINION",Source.SUMMON,CityFormation.Role.BLAST,Band.BUILDING,Reason.ROLE,false,true,true,false,null,false),
                new Evidence(111,CENTER,State.DARK,new Count(1,1,1,1),new CityFormation.Stock(0,0,0,1,0,0),false,Load.EMPTY)).finish(false,true);
        group.record(new Key(Stage.JOIN,Status.OK,Zone.BUILDING,"minecraft:slime",Mark.NONE,
                "SLIME_SPLIT",Source.SUMMON,CityFormation.Role.FRONT,Band.BUILDING,Reason.PASS,false,false,false,false,null,false),
                new Evidence(112,CENTER,State.DARK,Count.EMPTY,CityFormation.Stock.EMPTY,false,Load.EMPTY)).finish(true,false);
        Files.writeString(dir.resolve("spawn-formation.json"),new Gson().toJson(group.report(120,preview(State.DARK,R))));
        for(var state:List.of(State.LIVING,State.LIT)){
            var p=preview(state,R);
            var w=new CityTrace("lostcities:lostcity",100,R,CityFormation.Policy.defaults(),CityFarm.Limits.defaults(),p);
            boolean protectedSite=state==State.LIVING;
            var event=UUID.randomUUID();
            attempt(w,"SPAWNER",state,Mark.NONE,Count.EMPTY,false,event).finish(!protectedSite,protectedSite);
            if(!protectedSite){
                var second=new CityTrace("lostcities:lostcity",102,R,CityFormation.Policy.defaults(),CityFarm.Limits.defaults(),p);
                attempt(second,"SPAWNER",state,Mark.NONE,Count.EMPTY,false,event).finish(true,false);
                Files.writeString(dir.resolve("spawn-shared.json"),new Gson().toJson(second.report(612,p)));
            }
            Files.writeString(dir.resolve("spawn-control-"+state+".json"),new Gson().toJson(w.report(600,p)));
        }
        for(String name:List.of("enforce","observe","empty","pending")){
            var rules=name.equals("observe")?CityDangerTest.mode(Mode.OBSERVE):R;
            var w=switch(name){case "pending","empty"->sample(rules);default->cases(rules);};
            if(name.equals("pending"))attempt(w,"SPAWNER",State.LIVING,Mark.NONE,Count.EMPTY,false);
            var report=w.report(110,preview(State.LIVING,rules));
            Files.writeString(dir.resolve("spawn-"+name+".json"),new Gson().toJson(report));
        }
    }
}
