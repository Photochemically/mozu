package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.Claims.Status;

/** Only orders optional suggestions. No progression or payment depends on this order. */
final class Growth {
    private Growth(){}
    record Milestone(Catalog.Node node,Trail.Route route,boolean started,int priority){}
    static int priority(Catalog.Stage stage,String key){
        // Existing characters need not go back for introductory chores.
        return (switch(stage){
            case START -> List.of("craft","field","works","master");
            case EARLY -> List.of("field","craft","works","master");
            case MID -> List.of("works","master","field","craft");
            case LATE -> List.of("master","works","field","craft");
        }).indexOf(key);
    }
    static Milestone consider(Milestone best,Catalog.Stage stage,Catalog.Node node,List<List<Trail.Route>> groups){
        var route=Trail.preferred(groups);
        if(route==null || route.total()==0)return best;
        // A completed mandatory group is progress even if its companion group has not started.
        boolean started=route.achieved()>0 || groups.stream().anyMatch(g->g.stream().anyMatch(Trail.Route::finished));
        int rank=priority(stage,node.id());
        if(best!=null){
            if(best.started && !started)return best;
            if(best.started==started && best.priority<=rank)return best;
        }
        return new Milestone(node,route,started,rank);
    }
    static Trail.Route task(Catalog.Stage stage,List<Trail.Route> paths,Milestone next) {
        // Optional unfinished journal entries stay available in /mozu path.
        if(stage!=Catalog.Stage.START)return null;
        if(next!=null && next.started)return null;
        return FieldPath.preferred(paths,null);
    }
    static String remaining(List<List<Trail.Route>> groups){
        long left=groups.stream().filter(g->g.stream().noneMatch(Trail.Route::finished)).count();
        if(left==0)return "条件已齐";
        if(groups.size()>1)return "还差 "+left+" 组";
        return groups.get(0).size()>1?"任选一条":"尚未达成";
    }
    static String label(Status status){
        return switch(status){
            case READY -> "选补给";
            case CLAIMED -> "补给已领";
            case INVALID -> "记录异常，已暂停";
            default -> "查条件";
        };
    }
    static String continuation(String key,boolean mid,boolean master,boolean trip){
        return switch(key){
            case "works" -> mid?"path mid":"rewards works";
            case "master" -> master?"path master":"rewards master";
            case "field" -> trip?"trip":"rewards field";
            default -> "rewards "+key;
        };
    }
}
