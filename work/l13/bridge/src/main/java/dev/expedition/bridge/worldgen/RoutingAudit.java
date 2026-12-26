package dev.expedition.bridge.worldgen;

import com.google.gson.*;
import dev.expedition.bridge.city.SkylineHooks;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.portal.EntranceInspection;
import dev.expedition.bridge.storage.ExpeditionSavedData;
import java.nio.charset.StandardCharsets;
import java.util.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;

/** Session-only evidence for an isolated pair. No chunk, player or block entity references retained. */
final class RoutingAudit {
    static final int HISTORY=8192,RADIUS=8;
    private final RoutingPair pair;
    private final DungeonCatalog catalog;
    private final NaturalEntryPlan.Policy policy;
    private final LinkedHashSet<Long> fresh=new LinkedHashSet<>();
    // A protochunk can have finished its structures before the A/B markers
    // were installed and only reach FULL much later. Never infer one from the other.
    private final LinkedHashSet<Long> starts=new LinkedHashSet<>();
    synchronized void generating(long key){
        starts.add(key);
        if(starts.size()>HISTORY)starts.remove(starts.iterator().next());
    }
    synchronized boolean witnessed(long key){return starts.contains(key);}
    private final LinkedHashMap<UUID,String> decisions=new LinkedHashMap<>();
    private long offered,removed;
    private static final class PoolCounts {
        long draws,input,output,vanilla;
        final Map<String,Long> careers=new TreeMap<>();
    }
    private final Map<String,PoolCounts> pools=new TreeMap<>();
    synchronized void housing(String key,VillageHousing.Draw<?> draw){
        if(!VillageHousing.pool(key))throw new IllegalArgumentException("Unexpected housing pool");
        careers(draw.count(),draw.original()-draw.pieces().size());
        var row=pools.computeIfAbsent(key,k->new PoolCounts());
        row.draws++;
        row.input+=draw.original();
        row.output+=draw.pieces().size();
        row.vanilla+=draw.vanilla();
        draw.offered().forEach((name,count)->row.careers.merge(name,count.longValue(),Long::sum));
    }
    private final UUID session=UUID.randomUUID();

    RoutingAudit(RoutingPair pair,DungeonCatalog catalog,NaturalEntryPlan.Policy policy){
        this.pair=pair;this.catalog=catalog;this.policy=policy;
    }
    DungeonCatalog catalog(){return catalog;}
    boolean routed(){return pair.routed();}
    boolean settlements(){return pair.settlements();}
    final SettlementCensus census=new SettlementCensus();
    final SettlementAudit districts=new SettlementAudit();
    synchronized void careers(int candidates,int filtered){
        if(candidates<0||filtered!=(routed()?candidates:0))throw new IllegalArgumentException("Invalid career filter");
        offered+=candidates;removed+=filtered;
    }
    synchronized void fresh(long chunk){
        fresh.add(chunk);
        if(fresh.size()>HISTORY)fresh.remove(fresh.iterator().next());
    }
    synchronized boolean recent(long chunk){return fresh.contains(chunk);}
    void note(NaturalEntryPlan.Candidate candidate,String reason){
        if(routed()&&settlements()&&candidate.dimension().equals("minecraft:overworld"))
            census.note(candidate.id(),reason,districts.observed(candidate.id()));
        decisions.put(candidate.id(),reason);
        if(decisions.size()>1024)decisions.remove(decisions.keySet().iterator().next());
    }

    static JsonObject proposal(DungeonCatalog catalog,NaturalEntryPlan plan,NaturalEntryPlan.Candidate c,PortalRecord record){
        var row=new JsonObject();
        row.addProperty("id",c.id().toString());
        row.addProperty("x",c.x());row.addProperty("z",c.z());
        row.addProperty("door",c.type().name());
        var options=plan.surfaceOptions(c);
        var pads=plan.policy().settlements()?plan.settlementPads(c):List.<NaturalEntryPlan.Candidate>of();
        if(plan.policy().settlements()){
            var codes=new JsonArray();
            for(var pad:pads)codes.add(NaturalEntryPlan.padCode(pad));
            row.add("pads",codes);
        }
        row.addProperty("spaced",!options.isEmpty());
        row.addProperty("alternates",Math.max(0,options.size()-1));
        var type=c.type();
        int tier=type.naturalTier(c.contentSeed());
        if(type.kind!=PortalKind.GOLD){
            var choice=catalog.select(type.kind,tier,c.contentSeed());
            row.addProperty("predictedTier",choice.tier());
            row.addProperty("predictedMap",choice.content().target());
            if(choice.hasHouse())row.addProperty("job",choice.field());
        }
        if(record!=null){
            var at=record.entrance();
            boolean match=record.id().equals(c.id()) && record.door()==type && c.dimension().equals(at.dimension())
                    && record.tier()==tier && c.contentSeed()==record.seed()
                    && (options.stream().anyMatch(o->o.x()==at.x()&&o.z()==at.z())
                        ||pads.stream().anyMatch(o->o.x()==at.x()&&o.z()==at.z()));
            if(record.selection()!=null){
                var choice=record.selection();
                match&=type.kind!=PortalKind.GOLD && choice.tier()==row.get("predictedTier").getAsInt()
                        && choice.content().target().equals(row.get("predictedMap").getAsString())
                        && choice.hasHouse()==row.has("job") && (!choice.hasHouse()||choice.field().equals(row.get("job").getAsString()));
            }
            row.addProperty("matches",match);
            row.addProperty("placedX",at.x());row.addProperty("placedY",at.y());row.addProperty("placedZ",at.z());
            row.addProperty("phase",record.phase().name());
        }
        return row;
    }

    JsonObject context(ServerLevel level){
        var out=new JsonObject();
        out.addProperty("schema",1);out.addProperty("session",session.toString());
        out.addProperty("pair",pair.id().toString());out.addProperty("side",routed()?"routed":"control");
        out.addProperty("seedGroup",UUID.nameUUIDFromBytes(("city-layout/"+level.getSeed()).getBytes(StandardCharsets.UTF_8)).toString());
        return out;
    }
    JsonObject snapshot(ServerLevel level,ChunkPos center){
        var out=context(level);
        out.addProperty("cityPreset",SkylineHooks.active(level));
        out.addProperty("centerX",center.x);out.addProperty("centerZ",center.z);out.addProperty("radius",RADIUS);
        out.addProperty("maps",catalog.entries().size());
        synchronized(this){
            out.addProperty("careerOffers",offered);out.addProperty("careerFiltered",removed);
            out.add("housingPools",new Gson().toJsonTree(pools));
        }
        var data=ExpeditionSavedData.get(level.getServer());
        var pinned=data.naturalPolicy();
        var requested=pair.settlements()&&SkylineHooks.active(level)?policy.forSettlements():policy;
        var plan=new NaturalEntryPlan(level.getSeed(),pinned==null?requested:pinned);
        out.add("policy",new Gson().toJsonTree(plan.policy()));
        if(!plan.policy().settlements())out.getAsJsonObject("policy").remove("settlements");
        if(pair.settlements()){
            var area=districts.snapshot();
            if(routed()&&plan.policy().settlements())area.add("census",census.snapshot());
            var previews=TowerRouting.previews(level.getServer());
            if(previews!=null)area.add("villagePreviews",new Gson().toJsonTree(previews.stats()));
            out.add("settlements",area);
        }
        out.addProperty("startEvidence",1);
        var samples=new JsonArray();
        var registry=level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        for(int x=center.x-RADIUS;x<=center.x+RADIUS;x++)for(int z=center.z-RADIUS;z<=center.z+RADIUS;z++){
            var chunk=level.getChunkSource().getChunkNow(x,z);
            if(chunk==null)continue;
            var item=new JsonObject();
            item.addProperty("x",x);item.addProperty("z",z);
            long key=ChunkPos.asLong(x,z);
            item.addProperty("fresh",recent(key));
            item.addProperty("startsThisSession",witnessed(key));
            var starts=new JsonArray();
            var villages=new JsonArray();
            var farms=new JsonArray();
            int careers=0;
            for(var entry:chunk.getAllStarts().entrySet()){
                var start=entry.getValue();
                if(!start.isValid()||!chunk.getPos().equals(start.getChunkPos()))continue;
                var id=registry.getKey(entry.getKey());
                if(id==null)continue;
                starts.add(id.toString());
                if(id.getNamespace().equals("minecraft")&&id.getPath().startsWith("village_")){
                    var detail=new JsonObject();
                    var houses=new JsonArray();
                    int vanilla=0;
                    for(var piece:start.getPieces())if(piece instanceof PoolElementStructurePiece part
                            && part.getElement() instanceof CareerPiece career){
                        if(VillageHousing.vanillaHouse(career.expedition$templateKey()))vanilla++;
                        if(career.expedition$isCareer()){
                            careers++;
                            var house=new JsonObject();
                            house.addProperty("name",VillageHousing.career(career.expedition$templateKey()));
                            house.add("origin",FarmInspection.point(part.getPosition()));
                            houses.add(house);
                        }
                    }
                    detail.addProperty("id",id.toString());
                    detail.addProperty("pieces",start.getPieces().size());
                    detail.addProperty("vanillaHouses",vanilla);
                    detail.add("careers",houses);
                    villages.add(detail);
                }
                if("born_in_chaos_v1:farm".equals(id.toString()))
                    for(var piece:start.getPieces())if(piece instanceof PoolElementStructurePiece part
                            && part.getElement() instanceof CareerPiece element
                            && "born_in_chaos_v1:mini_ferma".equals(element.expedition$templateKey()))
                        farms.add(FarmInspection.capture(level,part.getPosition(),part.getRotation()));
            }
            if(pair.settlements())item.add("land",SettlementSite.describe(level,chunk));
            item.add("starts",starts);
            item.addProperty("careerPieces",careers);
            if(!villages.isEmpty())item.add("villages",villages);
            if(!farms.isEmpty())item.add("farms",farms);
            var slots=new JsonArray();
            for(var c:plan.chunk(x,z)){
                var record=data.get(c.id());
                var row=proposal(catalog,plan,c,record);
                if(plan.policy().settlements())districts.annotate(row,c);
                row.addProperty("attempted",data.naturalAttempted(c.id()));
                row.addProperty("pendingChunk",data.naturalPending(c.dimension(),key));
                row.addProperty("decision",decisions.getOrDefault(c.id(),"UNOBSERVED"));
                if(record!=null)row.addProperty("physical",EntranceInspection.inspect(level,record).state().name());
                slots.add(row);
            }
            item.add("slots",slots);samples.add(item);
        }
        out.add("chunks",samples);
        return out;
    }
}
