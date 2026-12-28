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
    static MutableComponent next(ServerPlayer player,String id) {
        var adv=player.server.getAdvancements().getAdvancement(ResourceLocation.parse(id));
        if(adv==null || adv.getDisplay()==null)return Component.literal("进度未加载");
        var line=Component.empty().append(adv.getDisplay().getTitle());
        var progress=player.getAdvancements().getOrStartProgress(adv);
        var completed=new HashSet<String>();
        progress.getCompletedCriteria().forEach(completed::add);
        var pending=remaining(adv.getRequirements(),completed);
        int n=adv.getRequirements().length;
        if(n>1)line.append(" "+(n-pending.size())+"/"+n);
        if(pending.isEmpty())return line;
        // One concrete next step. The order does not constrain advancement completion.
        for(var group:pending) {
            if(group.size()!=1)continue;
            var criterion=adv.getCriteria().get(group.get(0));
            if(criterion==null || criterion.getTrigger()==null)continue;
            List<List<Catalog.Bundle>> needed;
            try {needed=items(criterion.serializeToJson().getAsJsonObject());}
            catch(RuntimeException custom){continue;}
            if(needed.isEmpty())continue;
            line.append(needed.size()>1?" · 同时持有 ":" · 取得 ");
            for(int i=0;i<needed.size();i++){
                if(i>0)line.append(" 和 ");
                var alternatives=needed.get(i);
                for(int j=0;j<alternatives.size();j++){
                    if(j>0)line.append(" 或 ");
                    line.append(Exchange.offerLabel(alternatives.get(j)));
                }
            }
            return line;
        }
        return line.append(" · ").append(adv.getDisplay().getDescription());
    }
}
