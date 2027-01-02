package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.FirstSteps.Good.*;
import static dev.expedition.exchange.TravelRecord.Focus;

/** Stateless decisions shared by the start, journey and return pages. No new journal or timers. */
final class SurvivalFlow {
    private SurvivalFlow(){}
    enum Home { POCKET, TRIP, CAMP, CLAIM, CRAFT, DOOR, FREE }
    static Home home(boolean inside,boolean live,Trail.Route camp,Trail.Route craft,
                     boolean canClaim,boolean hasDoor,boolean entered){
        if(inside)return Home.POCKET;
        if(live)return Home.TRIP;
        if(canClaim)return Home.CLAIM;
        if(camp.total()>0 && !camp.finished())return Home.CAMP;
        if(craft.total()>0 && !craft.finished())return Home.CRAFT;
        return hasDoor && !entered?Home.DOOR:Home.FREE;
    }
    static boolean recorded(Trail.Route route,String key){
        return route.total()>0 && route.pending().stream().noneMatch(row->row.contains(key));
    }
    static String craftStatus(FirstSteps.Bag bag,Trail.Route hand){
        var list=new StringJoiner(" · ");
        if(!recorded(hand,"fiber"))list.add(bag.has(FIBER)?"纤维在手，待登记":"待取工业大麻纤维");
        if(!recorded(hand,"alloy"))list.add(bag.has(ALLOY)?"合金在手，待登记":"待取安山合金");
        return list.length()>0?list.toString():"工坊起步已记";
    }
    static String readyKit(Claims.Status field,Claims.Status craft){
        if(field==Claims.Status.READY)return "field";
        return craft==Claims.Status.READY?"craft":"";
    }
    static boolean showReward(String focus,String id,Claims.Status state,String chosen,String pick){
        if(state==Claims.Status.INVALID)return false;
        return (focus.isEmpty() || focus.equals(id)) && (state!=Claims.Status.CLAIMED || pick.equals(chosen));
    }
    enum Gate { OPEN, PENDING, REMINDER, STALE }
    static Gate gate(boolean pending,ReturnOrder reminder,String revision){
        if(pending)return Gate.PENDING;
        if(revision==null)return reminder==null?Gate.OPEN:Gate.REMINDER;
        return reminder!=null && reminder.revision().toString().equals(revision)?Gate.OPEN:Gate.STALE;
    }
    static String replace(String path,Focus focus,ReturnOrder order){
        return path+" start"+(focus==Focus.ALL?"":" "+focus.key())+" replace "+order.revision();
    }
    static boolean matches(JourneyBook trip,String expected){
        return trip!=null && (expected==null || trip.key().toString().equals(expected));
    }

    enum After { REVIEW, GAINS, SORT, BAG, LOG }
    record Return(int gains,int losses,boolean uncertain){
        After next(boolean haul,boolean early){
            if(uncertain)return After.REVIEW;
            if(gains>0 && haul)return early?After.GAINS:After.SORT;
            return early?After.BAG:After.LOG;
        }
        String summary(){
            return gains==0 && losses==0?"净数量无变化":"净增 "+gains+" 种 · 净减 "+losses+" 种";
        }
    }
    static Return review(JourneyBook book){
        if(book.end()==null)throw new IllegalArgumentException("Missing inventory snapshot");
        var changes=book.changes();
        int gains=(int)changes.stream().filter(c->c.delta()>0).count();
        return new Return(gains,changes.size()-gains,book.start().deaths()!=book.end().deaths()
            || book.start().skipped()!=0 || book.end().skipped()!=0);
    }
}