package dev.expedition.bridge.content.wda;

import com.google.gson.JsonObject;
import dev.expedition.bridge.content.wda.BuildingDiscovery.Stamp;
import dev.expedition.bridge.content.wda.ExteriorLedger.*;
import dev.expedition.bridge.diagnostics.DevelopmentWorldGate;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import java.util.*;

/** Session-only opt-in. The promotion hook only takes immutable facts from the chunk being built. */
public final class NaturalBuildings {
    private record Session(ServerLevel level,BuildingDiscovery run){}
    private static volatile Session current;

    public static String command(ServerLevel level,String op,String filter) throws Exception {
        var server=level.getServer();
        if(!server.isSameThread())throw new IllegalStateException("需在服务端主线程执行");
        DevelopmentWorldGate.require(server.getWorldPath(LevelResource.ROOT));
        var old=current;
        if(op.equals("status") || op.equals("stop")){
            if(old==null || old.level.getServer()!=server)return "尚未开启本轮建筑试验";
            if(op.equals("stop"))old.run.end("operator");
            return old.run.summary();
        }
        if(old!=null && old.run.running())throw new IllegalStateException("请先停止现有建筑试验，已签发的预算不会随停止而删除");
        var host=level.dimension().location().toString();
        if(!Cargo.vanilla(host))throw new IllegalArgumentException("仅限原版三维度");
        var mode=switch(op){
            case "survey" -> Mode.SURVEY;
            case "settle" -> Mode.SETTLE;
            default -> throw new IllegalArgumentException("未知观测模式");
        };
        current=new Session(level,new BuildingDiscovery(host,mode,filter));
        return current.run.summary()+" 只观察之后生成的新区块，重启后停止。";
    }

    public static JsonObject snapshot(MinecraftServer server){
        var s=current;
        return s!=null && s.level.getServer()==server?s.run.report():null;
    }
    @SubscribeEvent public void stopped(ServerStoppedEvent event){
        var s=current;
        if(s!=null && s.level.getServer()==event.getServer())current=null;
    }
    @SubscribeEvent public void tick(TickEvent.ServerTickEvent event){
        var s=current;
        if(s==null || !s.run.running() || event.phase!=TickEvent.Phase.END || event.getServer()!=s.level.getServer())return;
        var server=event.getServer();
        if(server.getLevel(s.level.dimension())!=s.level){s.run.end("dimension");return;}
        s.run.tick(s.level.getGameTime(),stamp->{
            try{DevelopmentWorldGate.require(server.getWorldPath(LevelResource.ROOT));}
            catch(Exception missing){
                s.run.end("marker");
                throw new BuildingDiscovery.Reject(BuildingDiscovery.Reason.WAITING,"隔离标记失效");
            }
            return BuildingScan.discover(s.level,s.run,stamp);
        });
    }

    static void block(List<Stamp> stamps,String host,BlockPos pos,String kind,CompoundTag n){
        if(!n.contains("LootTable",Tag.TAG_STRING))return;
        var site=new Site(host,"b:"+pos.asLong(),kind,n.getString("LootTable"),n.getLong("LootTableSeed"));
        if(site.rule()!=null)stamps.add(new Stamp(site,pos.asLong()));
    }
    static void cart(List<Stamp> stamps,String host,CompoundTag n){
        if(!"minecraft:chest_minecart".equals(n.getString("id"))
                || !"minecraft:chests/abandoned_mineshaft".equals(n.getString("LootTable")))return;
        var coords=n.getList("Pos",Tag.TAG_DOUBLE);
        if(!n.hasUUID("UUID") || coords.size()!=3 || !Double.isFinite(coords.getDouble(0))
                || !Double.isFinite(coords.getDouble(1)) || !Double.isFinite(coords.getDouble(2)))
            throw new IllegalArgumentException("Invalid generated vehicle");
        var pos=BlockPos.containing(coords.getDouble(0),coords.getDouble(1),coords.getDouble(2));
        var site=new Site(host,"c:"+n.getUUID("UUID"),"cart",n.getString("LootTable"),n.getLong("LootTableSeed"));
        if(site.rule()!=null)stamps.add(new Stamp(site,pos.asLong()));
    }
    private static String packedKind(String id){
        return switch(id){
            case "minecraft:chest" -> "chest";
            case "minecraft:trapped_chest" -> "trapped";
            case "minecraft:barrel" -> "barrel";
            case "immersiveengineering:crate" -> "crate";
            case "immersiveengineering:reinforced_crate" -> "reinforced";
            default -> "unsupported";
        };
    }
    public static void promoted(ServerLevel level,ProtoChunk proto){
        var s=current;
        if(s==null || s.level!=level || !level.getServer().isSameThread() || !s.run.running()
                || proto instanceof ImposterProtoChunk)return;
        var run=s.run;
        if(!run.canCapture()){run.rejectChunk();return;}
        // Only the proto constructor has the original vehicle list. No world lookups,
        // inventory reads, chunk requests or writes here, including for packed entries.
        try{
            var live=proto.getBlockEntities();var packed=proto.getBlockEntityNbts();
            if((long)live.size()+packed.size()+proto.getEntities().size()>2048){run.rejectChunk();return;}
            var stamps=new ArrayList<Stamp>();
            for(var e:live.entrySet()){
                if(!(e.getValue() instanceof RandomizableContainerBlockEntity box))continue;
                String kind=ExteriorFill.kind(box);
                if(!kind.equals("unsupported"))block(stamps,run.host,e.getKey(),kind,box.saveWithoutMetadata());
            }
            for(var e:packed.entrySet()){
                if(live.containsKey(e.getKey()))continue;
                var n=e.getValue();
                block(stamps,run.host,e.getKey(),packedKind(n.getString("id")),n);
            }
            for(var entity:proto.getEntities())cart(stamps,run.host,entity);
            run.capture(proto.getPos().toLong(),stamps,level.getGameTime());
        }catch(RuntimeException | LinkageError error){run.rejectChunk();}
    }
}
