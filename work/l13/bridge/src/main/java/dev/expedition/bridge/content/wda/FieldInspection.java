package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.portal.GoldPortalService;
import dev.expedition.bridge.worldgen.TowerRouting;
import java.io.*;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.block.state.BlockState;
import org.dimdev.dimdoors.world.ModDimensions;

/** Explicit single-portal observation. No chunk tickets, inventory access, offer creation or POI mutations. */
public final class FieldInspection {
    private FieldInspection(){}
    static BlockPos pos(FieldTrace.Point p){return new BlockPos(p.x(),p.y(),p.z());}
    static boolean matches(FieldMarkers.Mark mark,BlockState state){
        if(!mark.block().equals(BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString()))return false;
        if(mark.slave().isEmpty())return true;
        return state.getValues().entrySet().stream().anyMatch(e->e.getKey().getName().equals("multiblockslave")
                &&mark.slave().equals(e.getValue().toString()));
    }
    private static final class Tally {
        int expected,matched,unloaded,changed;
        void add(Boolean ok){
            expected++;
            if(ok==null)unloaded++;
            else if(ok)matched++;
            else changed++;
        }
    }
    public static JsonObject capture(MinecraftServer server,PortalRecord portal){
        var out=new JsonObject();
        out.addProperty("schema",1);
        out.addProperty("runtimeAcceptancePassed",false);
        try {
            out.add("source",TowerRouting.fieldSource(server,portal));
            var trace=portal.fieldTrace();
            if(trace==null)return status(out,"NO_RECEIPT");
            trace.validate(portal);
            out.add("trace",new Gson().toJsonTree(trace));
            if(portal.phase()!=PortalRecord.Phase.READY)return status(out,"NOT_READY");
            if(!GoldPortalService.nativeIdentityMatches(server,portal))return status(out,"POCKET_MISMATCH");
            var world=server.getLevel(ModDimensions.DUNGEON);
            if(world==null)return status(out,"NO_LEVEL");
            var rows=new JsonArray();
            for(var plot:trace.plots())rows.add(inspect(world,trace,plot));
            out.add("sites",rows);
            if(trace.resident()!=null)out.add("career",career(world,trace,portal));
            if(ResidentTrace.applies(portal.selection()))
                out.add("residents",ResidentInspection.capture(world,portal));
            return status(out,"OBSERVED");
        }catch(RuntimeException|IOException invalid){
            out.addProperty("errorType",invalid.getClass().getSimpleName());
            return status(out,"UNAVAILABLE");
        }
    }
    private static JsonObject status(JsonObject out,String name){
        out.addProperty("status",name);
        return out;
    }
    private static JsonObject inspect(ServerLevel world,FieldTrace trace,FieldTrace.Plot plot)throws IOException{
        var site=plot.template();
        var bytes=BicResources.read(world.getServer(),site.resource(),site.hash());
        var marks=FieldMarkers.read(NbtIo.readCompressed(new ByteArrayInputStream(bytes)),plot);
        var counts=new EnumMap<FieldMarkers.Role,Tally>(FieldMarkers.Role.class);
        var out=new JsonObject();
        out.addProperty("id",site.id());
        var gaps=new JsonArray();
        boolean station=false;
        for(var m:marks){
            var p=pos(m.at());
            if(m.role()==FieldMarkers.Role.STATION&&m.at().equals(trace.station()))station=true;
            if(m.role()==FieldMarkers.Role.MEMORIAL)out.addProperty("stone",m.block());
            var chunk=world.getChunkSource().getChunkNow(p.getX()>>4,p.getZ()>>4);
            Boolean ok=null;
            if(chunk!=null){
                ok=matches(m,chunk.getBlockState(p));
                if(ok&&m.role()!=FieldMarkers.Role.SHELL&&m.role()!=FieldMarkers.Role.MEMORIAL){
                    var be=chunk.getBlockEntities().get(p);
                    ok=be!=null&&!be.isRemoved();
                }
            }
            counts.computeIfAbsent(m.role(),role->new Tally()).add(ok);
            if(!Boolean.TRUE.equals(ok)&&gaps.size()<12){
                var gap=new JsonObject();
                gap.addProperty("role",m.role().name());
                gap.addProperty("expected",m.block());
                gap.add("at",new Gson().toJsonTree(m.at()));
                gap.addProperty("reason",ok==null?"UNLOADED":"CHANGED");
                gaps.add(gap);
            }
        }
        if(site.house()&&!station)throw new IllegalArgumentException("Claim outside template station");
        out.add("markers",new Gson().toJsonTree(counts));
        out.add("examples",gaps);
        return out;
    }
    private static JsonObject career(ServerLevel world,FieldTrace trace,PortalRecord portal){
        var out=new JsonObject();
        var job=portal.selection().field();
        var expected=BuiltInRegistries.VILLAGER_PROFESSION.getOptional(ResourceLocation.parse("immersiveengineering:"+job)).orElseThrow();
        var station=pos(trace.station());
        if(world.getChunkSource().getChunkNow(station.getX()>>4,station.getZ()>>4)==null)
            out.addProperty("poi","UNLOADED");
        else {
            var pois=world.getPoiManager();
            var type=pois.getType(station);
            if(type.isEmpty()||!expected.heldJobSite().test(type.get()))out.addProperty("poi","WRONG_OR_MISSING");
            else{
                int free=pois.getFreeTickets(station),capacity=type.get().value().maxTickets();
                out.addProperty("free",free);out.addProperty("capacity",capacity);
                out.addProperty("poi",free>=0&&free<capacity?"OCCUPIED":"UNCLAIMED");
            }
        }
        var entity=world.getEntity(trace.resident());
        if(entity==null)return status(out,"NOT_SEEN");
        if(!(entity instanceof Villager v)||!v.isAlive())return status(out,"NOT_LIVING_VILLAGER");
        var p=v.blockPosition();
        out.addProperty("insideHouse",trace.plots().get(0).bounds().contains(p.getX(),p.getY(),p.getZ()));
        out.addProperty("insidePocket",portal.destination().bounds().contains(p.getX(),p.getY(),p.getZ()));
        out.add("position",new Gson().toJsonTree(new int[]{p.getX(),p.getY(),p.getZ()}));
        out.addProperty("profession",BuiltInRegistries.VILLAGER_PROFESSION.getKey(v.getVillagerData().getProfession()).toString());
        out.addProperty("persistent",v.isPersistenceRequired());
        out.addProperty("bound",v.getBrain().getMemory(MemoryModuleType.JOB_SITE)
                .filter(GlobalPos.of(world.dimension(),station)::equals).isPresent());
        out.addProperty("tagged",v.getTags().contains(FieldOffers.RESIDENT));
        var offers=((FieldOffers)v).expedition$existingOffers();
        out.addProperty("offers",offers==null?-1:offers.size());
        out.addProperty("used",FieldOffers.used(v));
        out.addProperty("trades",v.getPersistentData().getInt(FieldOffers.TRADES));
        if(v.getPersistentData().contains(FieldOffers.LAST_TRADE))out.addProperty("lastTrade",v.getPersistentData().getLong(FieldOffers.LAST_TRADE));
        out.addProperty("refills",v.getPersistentData().getInt(FieldOffers.REFILLS));
        if(v.getPersistentData().contains(FieldOffers.LAST))out.addProperty("lastRefill",v.getPersistentData().getLong(FieldOffers.LAST));
        return status(out,"SEEN");
    }
}
