package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import dev.expedition.bridge.domain.*;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.properties.BedPart;
import org.dimdev.dimdoors.world.ModDimensions;

/** Inspect only admitted UUIDs and recorded coordinates. Never create an offer, open loot, or load a chunk. */
final class ResidentInspection {
    private ResidentInspection(){}
    private static final Gson JSON=new Gson();
    private static String profession(Villager v){
        return BuiltInRegistries.VILLAGER_PROFESSION.getKey(v.getVillagerData().getProfession()).toString();
    }
    private static String occupation(ServerLevel level,Villager v,BlockPos at){
        if(level.getChunkSource().getChunkNow(at.getX()>>4,at.getZ()>>4)==null)return "UNLOADED";
        var manager=level.getPoiManager();
        var type=manager.getType(at);
        if(type.isEmpty()||!v.getVillagerData().getProfession().heldJobSite().test(type.get()))return "MISMATCH";
        int free=manager.getFreeTickets(at);
        return free>=0&&free<type.get().value().maxTickets()?"OCCUPIED":"FREE";
    }
    // Retain the job at the two events. A job acquired after a sale cannot retroactively validate it.
    static void rememberJob(Villager v,String key){
        var tag=v.getPersistentData();
        tag.remove(key+"_at");tag.remove(key+"_profession");
        if(!(v.level() instanceof ServerLevel level)||!level.dimension().equals(ModDimensions.DUNGEON))return;
        var job=v.getBrain().getMemory(MemoryModuleType.JOB_SITE).orElse(null);
        if(job==null||!level.dimension().equals(job.dimension())||!"OCCUPIED".equals(occupation(level,v,job.pos())))return;
        tag.putIntArray(key+"_at",ResidentPlacement.point(job.pos()).xyz());
        tag.putString(key+"_profession",profession(v));
    }
    static JsonObject capture(ServerLevel level,PortalRecord p){
        var out=new JsonObject();
        var trace=p.residentTrace();
        if(trace==null){out.addProperty("status","NO_RECEIPT");return out;}
        trace.validate(p);
        out.addProperty("status","OBSERVED");
        out.addProperty("dayTime",level.getDayTime());
        out.addProperty("fixedSky",level.dimensionType().hasFixedTime());
        out.add("trace",JSON.toJsonTree(trace));
        var sites=new JsonArray();
        for(var site:trace.sites())sites.add(site(level,site));
        out.add("sites",sites);
        var people=new JsonArray();
        for(var person:trace.people())people.add(person(level,p,person));
        out.add("people",people);
        return out;
    }
    static boolean equivalent(String expected,String actual){
        return expected.equals(actual)||expected.endsWith("cauldron")&&actual.startsWith("minecraft:")&&
                Set.of("minecraft:cauldron","minecraft:water_cauldron","minecraft:powder_snow_cauldron",
                    "minecraft:lava_cauldron").contains(actual);
    }
    private static JsonObject status(JsonObject row,String state){row.addProperty("status",state);return row;}
    private static JsonObject site(ServerLevel level,ResidentTrace.Site site){
        var at=FieldInspection.pos(site.at());
        var row=new JsonObject();
        row.add("at",JSON.toJsonTree(site.at()));
        var kind=ResidentTrace.kind(site.block());
        row.addProperty("kind",kind.name());
        var chunk=level.getChunkSource().getChunkNow(at.getX()>>4,at.getZ()>>4);
        if(chunk==null)return status(row,"UNLOADED");
        var state=chunk.getBlockState(at);
        var block=BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
        row.addProperty("block",block);
        if(!equivalent(site.block(),block))return status(row,"CHANGED");
        if(state.hasBlockEntity()&&!chunk.getBlockEntities().containsKey(at))return status(row,"NO_BLOCK_ENTITY");
        if(kind==ResidentTrace.Kind.BED){
            if(state.getValue(BedBlock.PART)!=BedPart.HEAD)return status(row,"CHANGED");
            var foot=at.relative(state.getValue(BedBlock.FACING).getOpposite());
            var other=level.getChunkSource().getChunkNow(foot.getX()>>4,foot.getZ()>>4);
            if(other==null)return status(row,"UNLOADED");
            var half=other.getBlockState(foot);
            if(!half.is(state.getBlock())||half.getValue(BedBlock.PART)!=BedPart.FOOT||
                    half.getValue(BedBlock.FACING)!=state.getValue(BedBlock.FACING))return status(row,"CHANGED");
        }
        if(kind==ResidentTrace.Kind.UTILITY)return status(row,"PRESENT");
        var pois=level.getPoiManager();
        var type=pois.getType(at);
        var nativeType=net.minecraft.world.entity.ai.village.poi.PoiTypes.forState(state);
        if(type.isEmpty()||!type.equals(nativeType))return status(row,"POI_MISMATCH");
        row.addProperty("poi",type.get().unwrapKey().orElseThrow().location().toString());
        int free=pois.getFreeTickets(at),capacity=type.get().value().maxTickets();
        row.addProperty("free",free);row.addProperty("capacity",capacity);
        if(free<0||free>capacity)return status(row,"INVALID_TICKETS");
        return status(row,free<capacity?"OCCUPIED":"FREE");
    }
    private static void memory(JsonObject row,String name,GlobalPos value,ServerLevel level,PortalRecord p){
        if(value==null){row.addProperty(name,"NONE");return;}
        if(!value.dimension().equals(level.dimension())){row.addProperty(name,"FOREIGN");return;}
        var at=value.pos();
        if(!p.destination().bounds().contains(at.getX(),at.getY(),at.getZ())){row.addProperty(name,"OUTSIDE");return;}
        var point=ResidentPlacement.point(at);
        row.add(name+"At",JSON.toJsonTree(point));
        String source=p.residentTrace().sites().stream().anyMatch(s->s.at().equals(point))?"BODY":
                point.equals(p.fieldTrace().station())?"ANNEX":"OTHER";
        row.addProperty(name,source);
    }
    private static void activity(JsonObject row,Villager v,String name,String countKey,String key){
        var tag=v.getPersistentData();
        row.addProperty(name,tag.getInt(countKey));row.addProperty(name+"Time",tag.getLong(key));
        var at=tag.getIntArray(key+"_at");
        if(at.length==3){
            row.add(name+"At",JSON.toJsonTree(new FieldTrace.Point(at[0],at[1],at[2])));
            row.addProperty(name+"Profession",tag.getString(key+"_profession"));
        }
    }
    private static JsonObject person(ServerLevel level,PortalRecord p,ResidentTrace.Person person){
        var row=new JsonObject();
        row.addProperty("id",person.id().toString());
        var e=level.getEntity(person.id());
        if(e==null)return status(row,"NOT_SEEN");
        if(!(e instanceof Villager v)||!v.isAlive())return status(row,"NOT_LIVING_VILLAGER");
        var tag=v.getPersistentData();
        if(!v.getTags().contains(FieldOffers.NATIVE)||v.getTags().contains(FieldOffers.RESIDENT)
                ||!tag.hasUUID(FieldOffers.PORTAL)||!p.id().equals(tag.getUUID(FieldOffers.PORTAL))
                ||!tag.hasUUID(FieldOffers.RUN)||!p.residentTrace().run().equals(tag.getUUID(FieldOffers.RUN)))
            return status(row,"FOREIGN_RESIDENT");
        var at=v.blockPosition();
        if(!p.destination().bounds().contains(at.getX(),at.getY(),at.getZ()))return status(row,"OUTSIDE");
        row.add("position",JSON.toJsonTree(ResidentPlacement.point(at)));
        row.addProperty("profession",profession(v));
        row.addProperty("baby",v.isBaby());row.addProperty("noAi",v.isNoAi());
        var job=v.getBrain().getMemory(MemoryModuleType.JOB_SITE).orElse(null);
        memory(row,"job",job,level,p);
        memory(row,"potential",v.getBrain().getMemory(MemoryModuleType.POTENTIAL_JOB_SITE).orElse(null),level,p);
        memory(row,"home",v.getBrain().getMemory(MemoryModuleType.HOME).orElse(null),level,p);
        if(row.has("jobAt"))row.addProperty("occupation",occupation(level,v,job.pos()));
        var offers=((FieldOffers)v).expedition$existingOffers();
        row.addProperty("offers",offers==null?-1:offers.size());
        row.addProperty("used",FieldOffers.used(v));
        row.addProperty("available",offers==null?-1:offers.stream().filter(o->!o.isOutOfStock()).count());
        activity(row,v,"trades",FieldOffers.TRADES,FieldOffers.LAST_TRADE);
        activity(row,v,"refills",FieldOffers.REFILLS,FieldOffers.LAST);
        return status(row,"SEEN");
    }
}
