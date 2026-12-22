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
        return new Preview(CENTER,Status.OK,Zone.BUILDING,room,b,rules.local(b),Count.EMPTY,CityFormation.Stock.EMPTY,forecasts);
    }
    static CityTrace sample(Rules rules) {
        return new CityTrace("lostcities:lostcity",100,rules,CityFormation.Policy.defaults(),preview(State.DARK,rules));
    }
    static Key position(String id,Stage stage) {
        return new Key(stage,Status.OK,Zone.STREET,id,Mark.NONE,"NATURAL",Source.NATURAL,null,null,null,false,false,false,false);
    }
    static Tally attempt(CityTrace trace,String raw,State room,Mark mark,Count counts,boolean prior) {
        var source=Source.of(raw);
        var b=band(Zone.BUILDING,room);
        boolean exempt=prior||!source.managed();
        var v=decide(trace.rules,b,source,exempt,counts);
        return trace.record(new Key(Stage.JOIN,Status.OK,Zone.BUILDING,"minecraft:zombie",mark,
                raw==null?"UNVERIFIED":raw,source,CityFormation.Role.FRONT,b,v.reason(),prior,v.deny(),v.wouldDeny(),source==Source.CAGE),
                new Evidence(110,CENTER,room,counts,CityFormation.Stock.EMPTY,exempt));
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
    static void writeSamples(Path dir) throws Exception {
        var group=sample(R);
        group.record(new Key(Stage.BOSS_REJECTED,Status.OK,Zone.BUILDING,"minecraft:stray",Mark.APOTH_BOSS,
                "APOTH_NATURAL",Source.NATURAL,CityFormation.Role.RANGED,Band.BUILDING,Reason.ELITE,false,true,true,false),
                new Evidence(110,CENTER,State.UNCHECKED,new Count(2,2,0,0),new CityFormation.Stock(1,1,0,0,0,1),false));
        group.record(new Key(Stage.JOIN,Status.OK,Zone.BUILDING,"mutantmonsters:creeper_minion",Mark.NONE,
                "MUTANT_MINION",Source.SUMMON,CityFormation.Role.BLAST,Band.BUILDING,Reason.ROLE,false,true,true,false),
                new Evidence(111,CENTER,State.DARK,new Count(1,1,1,1),new CityFormation.Stock(0,0,0,1,0,0),false)).finish(false,true);
        group.record(new Key(Stage.JOIN,Status.OK,Zone.BUILDING,"minecraft:slime",Mark.NONE,
                "SLIME_SPLIT",Source.SUMMON,CityFormation.Role.FRONT,Band.BUILDING,Reason.PASS,false,false,false,false),
                new Evidence(112,CENTER,State.DARK,Count.EMPTY,CityFormation.Stock.EMPTY,false)).finish(true,false);
        Files.writeString(dir.resolve("spawn-formation.json"),new Gson().toJson(group.report(120,preview(State.DARK,R))));
        for(var state:List.of(State.LIVING,State.LIT)){
            var p=preview(state,R);
            var w=new CityTrace("lostcities:lostcity",100,R,CityFormation.Policy.defaults(),p);
            boolean protectedSite=state==State.LIVING;
            attempt(w,"SPAWNER",state,Mark.NONE,Count.EMPTY,false).finish(!protectedSite,protectedSite);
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
