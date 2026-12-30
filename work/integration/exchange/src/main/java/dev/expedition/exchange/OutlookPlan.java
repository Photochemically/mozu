package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.TravelRecord.Focus;
import static dev.expedition.exchange.GoalBook.Stage;
import static dev.expedition.exchange.Claims.Status;

/** Only counts and an already public rumor leave the survey. No locations or unidentified names. */
record OutlookPlan(List<Route> routes,int unplaced,int anomalies,int stories,boolean book,boolean uncertain) {
    enum Why {
        FINISH("一件旧物差最后一项"), RECENT("可追上趟的新线索"), CONTINUE("接着上趟的重点"),
        CLOSE("只差一步"), REVISIT("有线索可再查"), DISCOVER("听到新传闻"), OBSERVE("可留意异闻"), CHECK("先查收队时的样品");
        final String label;
        Why(String label){this.label=label;}
    }
    record Route(Mode mode,int missing,int revisit,int patterns,int relicSteps,int finalSteps,
                 int seen,int unseen,int recent,Focus preferred,boolean check,String rumor,List<String> steps){
        Route {steps=List.copyOf(steps);}
        int known(){return revisit+seen;}
        int novel(){return missing+unseen;}
        boolean revisitPossible(){return known()>0;}
        boolean newPossible(){return novel()>0;}
        Focus packingFocus(){
            if(finalSteps>0)return Focus.RELICS;
            if(preferred!=Focus.ALL)return preferred;
            if(relicSteps>0 && mode!=Mode.PATH)return Focus.RELICS;
            if(patterns>0 && (mode==Mode.RUIN || mode==Mode.DIVE))return Focus.POTTERY;
            if(missing+revisit>0)return Focus.SITES;
            return seen+unseen>0?Focus.WILD:Focus.ALL;
        }
        Why why(){
            if(check)return Why.CHECK;
            if(finalSteps>0)return Why.FINISH;
            if(recent>0)return Why.RECENT;
            if(preferred!=Focus.ALL)return Why.CONTINUE;
            if(!steps.isEmpty())return Why.CLOSE;
            if(revisitPossible())return Why.REVISIT;
            return missing>0?Why.DISCOVER:Why.OBSERVE;
        }
    }
    OutlookPlan {routes=List.copyOf(routes);}
    List<Route> revisits(){return routes.stream().filter(Route::revisitPossible).toList();}
    List<Route> newPlaces(){
        return routes.stream().filter(Route::newPossible)
            .sorted(Comparator.comparingInt(Route::missing).reversed()
                .thenComparing(Comparator.comparingInt(Route::unseen).reversed())).toList();
    }
    boolean limbo(){return anomalies+stories>0;}
    static OutlookPlan build(OutlookResearch home,OutlookHistory last,GoalSurvey survey,GoalLimbo limbo,boolean powders){
        var routes=new ArrayList<Route>();
        for(var mode:Mode.values()){
            var row=route(mode,home,last,survey.study(mode),powders);
            if(row.revisitPossible() || row.newPossible())routes.add(row);
        }
        // A concrete last step or a fresh lead beats the previous preference. Break ties in favor of a change.
        routes.sort(Comparator.comparing(Route::why)
            .thenComparing(Comparator.comparingInt(Route::finalSteps).reversed())
            .thenComparing(Comparator.comparingInt(Route::recent).reversed())
            .thenComparing(Comparator.comparingInt(Route::known).reversed())
            .thenComparing(r->r.mode()==last.previous())
            .thenComparing(Comparator.comparingInt(Route::novel).reversed()));
        int loose=0;
        if(survey.journal()!=null)for(var id:survey.present()){
            if(survey.journal().rank(id)==Bestiary.Rank.STUDIED)continue;
            if(Arrays.stream(Mode.values()).noneMatch(m->survey.roster().local(m,id)))loose++;
        }
        int anomalies=0,stories=0;
        boolean book=false,bad=home.uncertain() || last.uncertain();
        if(limbo!=null){
            book=limbo.book()==Status.READY;
            bad|=!limbo.valid() || limbo.book()==Status.INVALID || limbo.tide()==GoalLimbo.BAD
                || limbo.echoes()==GoalLimbo.BAD || limbo.ruins()==GoalLimbo.BAD || limbo.rare()==GoalLimbo.BAD;
            if(limbo.valid())anomalies+=limbo.missing();
            if(limbo.tide()>=0)anomalies+=limbo.missingTides();
            if(limbo.echoes()>=0)stories+=LimboShore.Pair.values().length-limbo.echoes();
            if(limbo.ruins()>=0)stories+=Integer.bitCount(LimboArchive.REGULAR)-limbo.ruins();
            if(limbo.rare()>=0)stories+=Integer.bitCount(LimboArchive.RARE)-limbo.rare();
        }
        return new OutlookPlan(routes,loose,anomalies,stories,book,bad);
    }
    private static Route route(Mode mode,OutlookResearch home,OutlookHistory last,GoalRoster.Study animals,boolean powders){
        var book=home.remaining();
        int missing=0,revisit=0,patterns=0,steps=0,ends=0,recent=0,locations=0;
        String rumor="";
        if(book!=null){
            for(var stop:book.at(mode)){
                if(stop.stage()==Stage.PAUSED || !stop.needsWork())continue;
                if(!stop.stamped())locations++;
                patterns+=stop.missing();
                if(stop.known()==null){
                    missing++;
                    if(rumor.isEmpty())rumor=stop.rumor();
                }else{
                    revisit++;
                    if(last.leads().contains(stop.known().key()))recent++;
                }
            }
            for(var r:book.related(mode))if(r.state()==Status.LOCKED){
                for(var n:r.needs())if(n.mode()==mode && !n.paused()){
                    steps++;
                    if(r.needs().size()==1)ends++;
                }
            }
        }
        for(var seen:animals.revisit())if(last.first().contains(seen.id()))recent++;
        boolean focus=switch(last.focus()){
            case SITES -> locations>0;
            case POTTERY -> patterns>0;
            case RELICS -> steps>0;
            case WILD -> animals.open()>0;
            default -> false;
        };
        return new Route(mode,missing,revisit,patterns,steps,ends,animals.revisit().size(),animals.unknown(),
            recent,focus?last.focus():Focus.ALL,home.checkFirst().contains(mode),rumor,home.steps().stream()
                .filter(s->s.routes().contains(mode) && (!s.powder() || powders)).map(OutlookResearch.Step::label).toList());
    }
}
