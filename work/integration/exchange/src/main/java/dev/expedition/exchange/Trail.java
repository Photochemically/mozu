package dev.expedition.exchange;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.*;
import java.util.function.Predicate;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

/** Derive the next action from live advancement records. No new gates or progress saved here. */
final class Trail {
    private Trail() {}

    static List<List<String>> missing(List<List<String>> groups,Predicate<String> done) {
        return groups.stream().filter(group->group.stream().noneMatch(done)).toList();
    }
    static List<List<String>> remaining(String[][] requirements,Set<String> completed) {
        return missing(Arrays.stream(requirements).map(a->List.copyOf(Arrays.asList(a))).toList(),completed::contains);
    }

    // Only describe simple inventory predicates. Never reduce a tagged/NBT item to an ordinary stack.
    static List<List<Catalog.Bundle>> items(JsonObject criterion) {
        try {
            if(!"minecraft:inventory_changed".equals(criterion.get("trigger").getAsString()))return List.of();
            var conditions=criterion.getAsJsonObject("conditions");
            if(extra(conditions,Set.of("items")))return List.of();
            var rows=conditions.getAsJsonArray("items");
            if(rows==null || rows.size()>4)return List.of();
            var groups=new ArrayList<List<Catalog.Bundle>>();
            for(JsonElement test:rows){
                var entry=test.getAsJsonObject();
                if(extra(entry,Set.of("items","count")))return List.of();
                var options=entry.getAsJsonArray("items");
                if(options==null || options.size()==0 || options.size()>6)return List.of();
                int n=1;
                if(entry.has("count") && !entry.get("count").isJsonNull()){
                    var count=entry.get("count").getAsJsonObject();
                    if(extra(count,Set.of("min")) || !count.has("min"))return List.of();
                    n=Catalog.integer(count,"min",64);
                }
                var choices=new ArrayList<Catalog.Bundle>();
                for(var option:options){
                    String id=option.getAsString();
                    if(!id.matches("[a-z0-9_]+:[a-z0-9_./-]+"))return List.of();
                    choices.add(new Catalog.Bundle(id,n));
                }
                choices.sort(Comparator.comparing(Catalog.Bundle::item));
                groups.add(List.copyOf(choices));
            }
            return List.copyOf(groups);
        } catch(RuntimeException malformed){return List.of();}
    }
    private static boolean extra(JsonObject obj,Set<String> accepted) {
        return obj.entrySet().stream().anyMatch(e->!accepted.contains(e.getKey()) && !e.getValue().isJsonNull());
    }
    record Route(String id,int total,List<List<String>> pending) {
        int achieved() { return total-pending.size(); }
        boolean finished() { return total>0 && pending.isEmpty(); }

        // Compare fractions without rounding. Keep the author's order for unstarted routes.
        boolean aheadOf(Route other) {
            if(other==null)return true;
            if(total==0 || other.total==0)return total>other.total;
            long difference=(long)achieved()*other.total-(long)other.achieved()*total;
            if(difference!=0)return difference>0;
            return achieved()>0 && pending.size()<other.pending.size();
        }
    }
    static Route route(ServerPlayer player,String id) {
        var adv=player.server.getAdvancements().getAdvancement(ResourceLocation.parse(id));
        if(adv==null)return new Route(id,0,List.of());
        var progress=player.getAdvancements().getOrStartProgress(adv);
        var completed=new HashSet<String>();
        progress.getCompletedCriteria().forEach(completed::add);
        return new Route(id,adv.getRequirements().length,remaining(adv.getRequirements(),completed));
    }
    static Route preferred(List<List<Route>> groups) {
        Route best=null;
        for(var group:groups){
            if(group.stream().anyMatch(Route::finished))continue;
            for(var route:group)if(route.aheadOf(best))best=route;
        }
        return best;
    }
    static List<List<Route>> routes(ServerPlayer player,Catalog.Node node) {
        return node.requirements().stream().map(group->group.stream().map(id->route(player,id)).toList()).toList();
    }
    static MutableComponent describe(ServerPlayer player,Route route,boolean full) {
        var adv=player.server.getAdvancements().getAdvancement(ResourceLocation.parse(route.id()));
        if(adv==null || route.total()==0)return Component.literal("进度未加载 · "+route.id());
        if(adv.getDisplay()==null)return Component.literal(route.id());
        var line=Component.empty().append(adv.getDisplay().getTitle());
        if(route.finished())return line.append(" · 已达成");
        if(route.total()>1)line.append(" "+route.achieved()+"/"+route.total());
        // Each separate inventory trigger can be earned at a different time.
        // Only predicates inside the same trigger require simultaneous possession.
        int special=0;
        for(var group:route.pending()) {
            var criterion=group.size()==1?adv.getCriteria().get(group.get(0)):null;
            List<List<Catalog.Bundle>> needed=List.of();
            if(criterion!=null && criterion.getTrigger()!=null) {
                try {needed=items(criterion.serializeToJson().getAsJsonObject());}
                catch(RuntimeException custom){ /* show the author's text below */ }
            }
            if(needed.isEmpty()) { special++; continue; }
            line.append(full?"\n    ":" · ").append(needed.size()>1?"同时持有 ":"取得 ");
            for(int i=0;i<needed.size();i++){
                if(i>0)line.append(" 和 ");
                var alternatives=needed.get(i);
                boolean bracket=needed.size()>1 && alternatives.size()>1;
                if(bracket)line.append("（");
                for(int j=0;j<alternatives.size();j++){
                    if(j>0)line.append(" 或 ");
                    line.append(Exchange.offerLabel(alternatives.get(j)));
                }
                if(bracket)line.append("）");
            }
            if(!full)return line;
        }
        if(special>0) {
            line.append(full?"\n    ":" · ");
            if(route.total()>1)line.append("另有 "+special+" 项特殊条件，详见进度 · ");
            line.append(adv.getDisplay().getDescription());
        }
        return line;
    }
}
