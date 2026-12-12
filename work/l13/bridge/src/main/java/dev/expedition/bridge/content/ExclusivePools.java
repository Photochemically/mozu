package dev.expedition.bridge.content;

import com.google.gson.JsonObject;
import dev.expedition.bridge.domain.NaturalEntryPlan.Type;
import java.util.*;

/** Themed subsets reference existing catalog entries. They never remove a map from ordinary doors. */
public final class ExclusivePools {
    private ExclusivePools(){}
    public static Map<Type,List<String>> read(JsonObject settings) {
        if(!settings.has("exclusive_pools"))return Map.of(); // Older disabled test packs.
        var root=settings.getAsJsonObject("exclusive_pools");
        if(!root.keySet().equals(Set.of("ember","echo")))throw new IllegalArgumentException("Expected ember and echo pools");
        var pools=new EnumMap<Type,List<String>>(Type.class);
        for(var key:root.keySet()){
            var ids=new ArrayList<String>();
            for(var value:root.getAsJsonArray(key)) {
                if(!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString() || value.getAsString().isBlank())
                    throw new IllegalArgumentException("Invalid dungeon ID in "+key);
                ids.add(value.getAsString());
            }
            pools.put(Type.valueOf(key.toUpperCase(Locale.ROOT)),List.copyOf(ids));
        }
        return Map.copyOf(pools);
    }
}
