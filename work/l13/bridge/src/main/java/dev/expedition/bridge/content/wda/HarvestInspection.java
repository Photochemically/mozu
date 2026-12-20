package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import dev.expedition.bridge.domain.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import java.util.function.Function;

/** One read per receipt example, only for a single explicit audit. Never load chunks or revisit containers. */
final class HarvestInspection {
    private HarvestInspection() {}

    static void append(JsonObject loot,PortalRecord portal,ServerLevel level) {
        if(!loot.has("structureMaterials"))return;
        var sources=loot.getAsJsonObject("structureMaterials");
        if(!sources.has("harvest"))return;
        var samples=inspect(sources.getAsJsonObject("harvest"),portal.destination().bounds(),p->{
            var chunk=level.getChunkSource().getChunkNow(p.getX()>>4,p.getZ()>>4);
            return chunk==null?null:BuiltInRegistries.BLOCK.getKey(chunk.getBlockState(p).getBlock()).toString();
        });
        // Keep observations separate. A legitimate mining action changes the sample, never the receipt.
        loot.add("harvestInspection",samples);
    }
    static JsonObject inspect(JsonObject harvest,BlockBounds bounds,Function<BlockPos,String> readLoaded) {
        var out=new JsonObject();var rows=new JsonArray();
        int matches=0,unloaded=0,changed=0,outside=0;
        for(var entry:harvest.getAsJsonArray("groups")) {
            var group=entry.getAsJsonObject();
            for(var raw:group.getAsJsonArray("examples")) {
                if(rows.size()>=2*HarvestBudget.Kind.values().length)
                    throw new IllegalArgumentException("Too many harvest samples");
                var row=raw.getAsJsonObject().deepCopy();
                String expected=group.get(row.get("decision").getAsString().equals("replace")?"replacement":"id").getAsString();
                row.addProperty("source",group.get("id").getAsString());
                row.addProperty("expected",expected);
                int x=row.get("x").getAsInt(),y=row.get("y").getAsInt(),z=row.get("z").getAsInt();
                String status;
                if(!bounds.contains(x,y,z)) {status="outside";outside++;}
                else {
                    String actual=readLoaded.apply(new BlockPos(x,y,z));
                    if(actual==null) {status="unloaded";unloaded++;}
                    else {
                        row.addProperty("actual",actual);
                        if(actual.equals(expected)) {status="match";matches++;}
                        else {status="changed";changed++;}
                    }
                }
                row.addProperty("status",status);rows.add(row);
            }
        }
        out.addProperty("matches",matches);out.addProperty("unloaded",unloaded);
        out.addProperty("changed",changed);out.addProperty("outside",outside);
        out.add("samples",rows);
        return out;
    }
}
