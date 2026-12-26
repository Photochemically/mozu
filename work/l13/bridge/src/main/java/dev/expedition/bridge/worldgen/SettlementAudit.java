package dev.expedition.bridge.worldgen;

import com.google.gson.*;
import dev.expedition.bridge.domain.NaturalEntryPlan;
import java.util.*;
import net.minecraft.world.level.ChunkPos;

/** Bounded and session-local. Neither worldgen workers nor snapshot readers keep live world objects. */
final class SettlementAudit {
    record Shift(int x,int z,Integer targetX,Integer targetZ,int attempts){}
    record Protected(int x,int z,String structure){}
    record Buffer(int x,int z,int neighborX,int neighborZ,String structure){}
    private final Map<Long,Buffer> buffer=new LinkedHashMap<>();
    synchronized void buffer(long chunk,int x,int z,String structure){
        put(buffer,chunk,new Buffer(ChunkPos.getX(chunk),ChunkPos.getZ(chunk),x,z,structure),256);
    }
    record FarmerEvent(UUID id,long time,String event,int x,int y,int z,String lastDamage,String actor){}
    // Diagnostic history only. Join can be cancelled, so record the first actual tick instead.
    private final Map<FarmSite,ArrayDeque<FarmerEvent>> farmers=new LinkedHashMap<>();
    synchronized void farmer(FarmSite site,UUID id,long tick,String event,net.minecraft.core.BlockPos pos){
        farmer(site,id,tick,event,pos,null,null);
    }
    synchronized void farmer(FarmSite site,UUID id,long tick,String event,net.minecraft.core.BlockPos pos,String lastDamage,String actor){
        var rows=farmers.get(site);
        if(rows==null){
            rows=new ArrayDeque<>();
            put(farmers,site,rows,128);
        }
        if(rows.size()==8)rows.removeFirst();
        rows.addLast(new FarmerEvent(id,tick,event,pos.getX(),pos.getY(),pos.getZ(),lastDamage,actor));
    }
    synchronized List<FarmerEvent> events(FarmSite site){
        var rows=farmers.get(site);
        return rows==null?List.of():List.copyOf(rows);
    }
    record Protection(int trampling,int naturalHostiles,int blockedTargets,int releasedTargets,int stoppedMelee,int sparedBlocks){
        Protection(int crops,int spawns,int blocked,int released){this(crops,spawns,blocked,released,0,0);}
        Protection(int crops,int spawns){this(crops,spawns,0,0);}
    }
    synchronized void target(FarmSite site,boolean released){
        var old=prevented(site);
        int blocked=old.blockedTargets(),cleared=old.releasedTargets();
        if(released&&cleared<Integer.MAX_VALUE)cleared++;
        if(!released&&blocked<Integer.MAX_VALUE)blocked++;
        put(protection,site,new Protection(old.trampling(),old.naturalHostiles(),blocked,cleared,old.stoppedMelee(),old.sparedBlocks()),128);
    }
    private final Map<FarmSite,Protection> protection=new LinkedHashMap<>();
    synchronized Protection prevented(FarmSite site){return protection.getOrDefault(site,new Protection(0,0));}
    synchronized void prevented(FarmSite site,boolean soil){
        var old=prevented(site);
        int crops=old.trampling(),spawns=old.naturalHostiles();
        if(soil&&crops<Integer.MAX_VALUE)crops++;
        if(!soil&&spawns<Integer.MAX_VALUE)spawns++;
        put(protection,site,new Protection(crops,spawns,old.blockedTargets(),old.releasedTargets(),old.stoppedMelee(),old.sparedBlocks()),128);
    }
    synchronized void defended(FarmSite site,boolean melee){
        var old=prevented(site);
        int hits=old.stoppedMelee(),blocks=old.sparedBlocks();
        if(melee&&hits<Integer.MAX_VALUE)hits++;
        if(!melee&&blocks<Integer.MAX_VALUE)blocks++;
        put(protection,site,new Protection(old.trampling(),old.naturalHostiles(),old.blockedTargets(),
                old.releasedTargets(),hits,blocks),128);
    }
    private final Map<Long,Shift> farms=new LinkedHashMap<>();
    private final Map<Long,Protected> protectedChunks=new LinkedHashMap<>();
    private record Observation(SettlementSite.Land land,SettlementSite.Evidence evidence){}
    private final Map<UUID,Observation> land=new LinkedHashMap<>();
    private static <K,V> void put(Map<K,V> map,K key,V v,int limit){
        map.put(key,v);
        if(map.size()>limit)map.remove(map.keySet().iterator().next());
    }
    synchronized void farm(ChunkPos from,ChunkPos to,int attempts){
        put(farms,from.toLong(),new Shift(from.x,from.z,to==null?null:to.x,to==null?null:to.z,attempts),64);
    }
    synchronized void preserved(long packed,String structure){
        put(protectedChunks,packed,new Protected(ChunkPos.getX(packed),ChunkPos.getZ(packed),structure),256);
    }
    SettlementSite.Land observed(UUID id){var value=land.get(id);return value==null?null:value.land();}
    void observe(NaturalEntryPlan.Candidate c,SettlementSite.Land value){
        put(land,c.id(),new Observation(value,null),2048);
    }
    void probes(NaturalEntryPlan.Candidate c,SettlementSite.Evidence result){
        land.computeIfPresent(c.id(),(id,old)->new Observation(old.land(),result));
    }
    void annotate(JsonObject row,NaturalEntryPlan.Candidate c){
        row.addProperty("wildTicket",NaturalEntryPlan.wildernessTicket(c));
        var kind=land.get(c.id());
        if(kind!=null){
            row.addProperty("land",kind.land().name());
            if(kind.evidence()!=null)row.add("probes",new Gson().toJsonTree(kind.evidence()));
        }
    }
    synchronized JsonObject snapshot(){
        var out=new JsonObject();
        out.addProperty("version",2);
        out.addProperty("padRadius",NaturalEntryPlan.PAD_RADIUS);
        out.addProperty("infillLimit",NaturalEntryPlan.INFILL_LIMIT);
        out.addProperty("infillChecks",NaturalEntryPlan.INFILL_CHECKS);
        out.addProperty("wildRadius",NaturalEntryPlan.WILD_RADIUS);
        out.addProperty("wildLimit",NaturalEntryPlan.WILD_LIMIT);
        out.addProperty("wildDivisor",NaturalEntryPlan.WILD_DIVISOR);
        var gson=new Gson();
        out.add("farmConflicts",gson.toJsonTree(farms.values()));
        out.add("buffers",gson.toJsonTree(buffer.values()));
        out.add("preserved",gson.toJsonTree(protectedChunks.values()));
        return out;
    }
}
