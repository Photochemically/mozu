package dev.expedition.bridge.worldgen;

import com.google.gson.*;
import dev.expedition.bridge.diagnostics.DevelopmentWorldGate;
import dev.expedition.bridge.domain.TowerRoutes;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Explicit per-save test, independent of production entrance generation. No chunk, entity or server references. */
final class TowerTrial {
    static final String FILE="expedition-tower-routing.json";
    enum Mode { OBSERVE, REDIRECT }
    static final int HISTORY=16;
    private static final class Counter {
        long valid,denied;
        final ArrayDeque<Long> recent=new ArrayDeque<>();
    }
    private final Mode mode;
    private final Set<TowerRoutes> ready;
    private final Map<String,Counter> counts=new TreeMap<>();
    private boolean expired;

    static Mode read(Path root) throws IOException {
        Path file=root.resolve(FILE);
        if(!Files.exists(file,LinkOption.NOFOLLOW_LINKS))return null;
        DevelopmentWorldGate.require(root);
        if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS) || Files.size(file)>1024)
            throw new IllegalArgumentException("Invalid tower trial file");
        byte[] bytes;
        try(var in=Files.newInputStream(file,LinkOption.NOFOLLOW_LINKS)){bytes=in.readNBytes(1025);}
        if(bytes.length>1024)throw new IllegalArgumentException("Oversize tower trial");
        // Never allow a duplicate field to turn an observation run into a redirect.
        try(var reader=new JsonReader(new StringReader(new String(bytes,StandardCharsets.UTF_8)))) {
            boolean schema=false;
            Mode mode=null;
            reader.beginObject();
            while(reader.hasNext()) {
                var name=reader.nextName();
                if(!schema && "schema".equals(name) && reader.peek()==JsonToken.NUMBER && "1".equals(reader.nextString()))
                    schema=true;
                else if(mode==null && "mode".equals(name) && reader.peek()==JsonToken.STRING)
                    mode=switch(reader.nextString()){
                        case "observe" -> Mode.OBSERVE;
                        case "redirect" -> Mode.REDIRECT;
                        default -> throw new IllegalArgumentException("Unknown tower trial mode");
                    };
                else throw new IllegalArgumentException("Invalid tower trial field "+name);
            }
            reader.endObject();
            if(!schema || mode==null || reader.peek()!=JsonToken.END_DOCUMENT)
                throw new IllegalArgumentException("Invalid tower trial schema");
            return mode;
        }
    }

    TowerTrial(Mode mode,Set<TowerRoutes> ready) {
        this.mode=Objects.requireNonNull(mode);
        this.ready=Set.copyOf(ready);
        for(var route:TowerRoutes.values())for(var id:route.sources)counts.put(id,new Counter());
    }

    // Only called for valid starts, just before vanilla would write them. No I/O on worldgen workers.
    synchronized boolean beforeWrite(String dimension,String id,int x,int z) {
        var route=TowerRoutes.find(dimension,id);
        if(expired || route==null)return false;
        var count=counts.get(id);
        count.valid++;
        if(count.recent.size()==HISTORY)count.recent.removeFirst();
        count.recent.addLast(((long)x<<32)|(z&0xffffffffL));
        if(mode!=Mode.REDIRECT || !ready.contains(route))return false;
        count.denied++;
        return true;
    }

    synchronized void expire(){expired=true;}

    synchronized TowerRoutes deniedRoute(String dimension,String id) {
        var route=TowerRoutes.find(dimension,id);
        return !expired && route!=null && counts.get(id).denied>0?route:null;
    }

    synchronized JsonObject snapshot() {
        var out=new JsonObject();
        out.addProperty("mode",mode.name());
        out.addProperty("expired",expired);
        var sources=new JsonObject();
        counts.forEach((id,count)->{
            var route=TowerRoutes.find("minecraft:overworld",id);
            var row=new JsonObject();
            row.addProperty("preflight",ready.contains(route));
            row.addProperty("gate",route.gate);
            row.addProperty("target",route.destination.target());
            row.addProperty("validStarts",count.valid);
            row.addProperty("suppressedStarts",count.denied);
            var examples=new JsonArray();
            for(long point:count.recent) {
                var pair=new JsonArray();
                pair.add((int)(point>>32));pair.add((int)point);
                examples.add(pair);
            }
            row.add("lastStartChunks",examples);
            sources.add(id,row);
        });
        out.add("sources",sources);
        return out;
    }
}
