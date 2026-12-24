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
    enum Mode {
        OBSERVE, REDIRECT, OBSERVE_SITES, REDIRECT_SITES, CATALOG, CATALOG_V2, CATALOG_V3, CATALOG_V4, CATALOG_V5, CATALOG_V11;
        boolean production(){return this==CATALOG||this==CATALOG_V2||this==CATALOG_V3||this==CATALOG_V4||this==CATALOG_V5||this==CATALOG_V11;}
        boolean includes(TowerRoutes route) {
            if(this==CATALOG_V11)return switch(route){
                case DARK, LOOKOUT, SPRUCE, LEAF, MAIN, SAND, CARAVAN, HOUNDS, PUMPKIN, FIREWELL -> true;
            };
            if(production())return dev.expedition.bridge.domain.ExternalSiteBatch.includes(route,this!=CATALOG)
                    || (this==CATALOG_V3||this==CATALOG_V4||this==CATALOG_V5)&&route==TowerRoutes.HOUNDS
                    || (this==CATALOG_V4||this==CATALOG_V5)&&route==TowerRoutes.LOOKOUT
                    || this==CATALOG_V5&&route==TowerRoutes.DARK;
            return switch(route) {
                case DARK, LOOKOUT, SPRUCE, LEAF, MAIN, SAND -> true;
                case CARAVAN, HOUNDS, PUMPKIN, FIREWELL -> this==OBSERVE_SITES || this==REDIRECT_SITES;
            };
        }
        boolean redirects(){return this==REDIRECT || this==REDIRECT_SITES || production();}
    }
    static final int HISTORY=16;
    private static final class Counter {
        long valid,denied,fieldStarts;
        final ArrayDeque<Long> recent=new ArrayDeque<>();
        void sample(int x,int z) {
            valid++;
            if(recent.size()==HISTORY)recent.removeFirst();
            recent.addLast(((long)x<<32)|(z&0xffffffffL));
        }
    }
    private final Mode mode;
    private final Set<TowerRoutes> ready;
    private final Map<String,Counter> counts=new TreeMap<>();
    private final Map<String,Counter> wda=new TreeMap<>();
    private final Map<String,Counter> fields=new TreeMap<>();
    private final boolean comparison;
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
                        case "observe_sites" -> Mode.OBSERVE_SITES;
                        case "redirect_sites" -> Mode.REDIRECT_SITES;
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
        this(mode,ready,false);
    }

    TowerTrial(Mode mode,Set<TowerRoutes> ready,boolean comparison) {
        this.comparison=comparison;
        this.mode=Objects.requireNonNull(mode);
        this.ready=Set.copyOf(ready);
        for(var route:TowerRoutes.values())if(mode.includes(route))for(var id:route.sources)counts.put(id,new Counter());
    }

    // Only called for valid starts, just before vanilla would write them. No I/O on worldgen workers.
    synchronized boolean beforeWrite(String dimension,String id,int x,int z) {
        if(comparison && !expired && "minecraft:overworld".equals(dimension) && id.startsWith("born_in_chaos_v1:")){
            boolean farm="born_in_chaos_v1:farm".equals(id);
            if(farm || dev.expedition.bridge.domain.FieldTemplates.grave(dimension,"born_in_chaos_v1",id.substring(id.indexOf(':')+1))){
                var row=fields.computeIfAbsent(id,k->new Counter());
                row.sample(x,z);
                if(!farm && mode.redirects()){row.denied++;return true;}
                return false;
            }
        }
        var route=TowerRoutes.find(dimension,id);
        if(expired || route==null || !mode.includes(route))return false;
        var count=counts.get(id);
        count.sample(x,z);
        if(!mode.redirects() || !ready.contains(route))return false;
        count.denied++;
        return true;
    }

    // Count the actual decision from the world-specific policy. Legacy trials only observe WDA.
    synchronized void observeWda(String path,int x,int z,boolean consumed,boolean fields) {
        if(expired || mode==Mode.REDIRECT || mode==Mode.OBSERVE)return;
        var count=wda.computeIfAbsent(path,k->new Counter());
        count.sample(x,z);
        if(fields)count.fieldStarts++;
        if(consumed)count.denied++;
    }

    boolean catalog(){return mode.production();}
    boolean trappedCatalog(){return mode==Mode.CATALOG_V2||houndCatalog();}
    boolean houndCatalog(){return mode==Mode.CATALOG_V3||fleetCatalog();}
    boolean fleetCatalog(){return mode==Mode.CATALOG_V4||darkCatalog();}
    boolean darkCatalog(){return mode==Mode.CATALOG_V5||pumpkinCatalog();}
    boolean pumpkinCatalog(){return mode==Mode.CATALOG_V11;}

    synchronized void expire(){expired=true;}
    synchronized boolean expired(){return expired;}

    synchronized TowerRoutes deniedRoute(String dimension,String id) {
        var route=TowerRoutes.find(dimension,id);
        return !catalog() && !expired && route!=null && mode.includes(route) && counts.get(id).denied>0?route:null;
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
            addCounts(row,count);
            sources.add(id,row);
        });
        out.add("sources",sources);
        if(comparison){
            var sites=new JsonObject();
            fields.forEach((id,count)->{
                var row=new JsonObject();
                row.addProperty("functionalExemption",id.equals("born_in_chaos_v1:farm"));
                addCounts(row,count);
                sites.add(id,row);
            });
            out.add("fieldSites",sites);
        }
        if(mode!=Mode.REDIRECT && mode!=Mode.OBSERVE) {
            var records=new JsonObject();
            wda.forEach((path,count)->{
                var row=new JsonObject();
                row.addProperty("fieldStarts",count.fieldStarts);
                row.addProperty("functionalExemption",count.fieldStarts==0
                        && dev.expedition.bridge.domain.NaturalGenerationRules.functionalWda(path));
                addCounts(row,count);
                records.add("dungeons_arise:"+path,row);
            });
            out.add("wda",records);
        }
        return out;
    }

    private static void addCounts(JsonObject row,Counter count) {
        row.addProperty("validStarts",count.valid);
        row.addProperty("suppressedStarts",count.denied);
        var examples=new JsonArray();
        for(long point:count.recent) {
            var pair=new JsonArray();
            pair.add((int)(point>>32));pair.add((int)point);
            examples.add(pair);
        }
        row.add("lastStartChunks",examples);
    }
}
