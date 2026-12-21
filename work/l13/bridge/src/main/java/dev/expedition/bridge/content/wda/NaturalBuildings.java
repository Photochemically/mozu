package dev.expedition.bridge.content.wda;

import com.google.gson.JsonObject;
import dev.expedition.bridge.content.wda.BuildingDiscovery.Stamp;
import dev.expedition.bridge.content.wda.BuildingDiscovery.NativeSource;
import net.minecraft.world.level.block.entity.BrushableBlockEntity;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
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

/** Explicit opt-in. Reloaded observations stay paused. The promotion hook only takes immutable facts from the chunk being built. */
public final class NaturalBuildings {
    private record Session(ServerLevel level,BuildingDiscovery run){}
    private static volatile Session current;

    public static String command(ServerLevel level,String op,String filter) throws Exception {
        var server=level.getServer();
        if(!server.isSameThread())throw new IllegalStateException("需在服务端主线程执行");
        DevelopmentWorldGate.require(server.getWorldPath(LevelResource.ROOT));
        var host=level.dimension().location().toString();
        if(!Cargo.vanilla(host))throw new IllegalArgumentException("仅限原版三维度");
        if(op.equals("audit"))return ExteriorIntegrity.summary(level);
        var old=current;
        if(old!=null && old.level.getServer()==server && old.run.observing() && old.level!=level)
            throw new IllegalStateException("请先回到正在观测的维度暂停或停止");
        var db=DiscoveryJournal.open(level,op.equals("survey") || op.equals("settle") || op.equals("balance"));
        var run=db==null?null:db.unfinished();
        if(op.equals("status") || op.equals("stop") || op.equals("pause") || op.equals("resume")){
            if(run==null)return old!=null && old.level==level?old.run.summary():"此维度尚无待处理的建筑试验";
            current=new Session(level,run);
            if(op.equals("stop"))run.end("operator");
            if(op.equals("pause"))run.pause();
            if(op.equals("resume")){
                // An unreadable payment ledger must not be mistaken for a new world.
                var ledger=ExteriorFill.read(level);
                if(ledger==null){
                    var root=server.getWorldPath(LevelResource.ROOT);
                    ExteriorLedger.requireNew(net.minecraft.world.level.dimension.DimensionType.getStorageFolder(level.dimension(),root));
                }
                run.reconcile(ledger);
                ExteriorIntegrity.requireConsistent(level,ledger,run.id);
                run.resume();
            }
            return run.summary();
        }
        var mode=switch(op){
            case "survey" -> Mode.SURVEY;
            case "settle","balance" -> Mode.SETTLE;
            default -> throw new IllegalArgumentException("未知观测模式");
        };
        var next=new BuildingDiscovery(host,mode,filter);
        next.witnessed=true;
        next.balanced=op.equals("balance");
        next.scale=next.balanced?4:0;
        if(next.balanced && !filter.equals("all"))throw new IllegalArgumentException("个人补给限额需观测所有来源");
        db.start(next);
        current=new Session(level,next);
        return next.summary()+" 只观察之后生成的新区块，重启后暂停，可确认续办。";
    }

    public static JsonObject snapshot(MinecraftServer server){
        var s=current;
        return s!=null && s.level.getServer()==server?s.run.report():null;
    }
    // Keep deserialized, paused journals available to native save hooks before
    // the operator selects one. Never attach a session or run discovery here.
    private record Parked(MinecraftServer server,List<BuildingDiscovery> runs){}
    private static volatile Parked parked;
    @SubscribeEvent public void started(net.minecraftforge.event.server.ServerStartedEvent event){
        var server=event.getServer();
        var root=server.getWorldPath(LevelResource.ROOT);
        try{DevelopmentWorldGate.require(root);}catch(java.io.IOException|RuntimeException absent){return;}
        var surveys=new java.util.ArrayList<BuildingDiscovery>();
        for(var level:server.getAllLevels())try{
            if(!Cargo.vanilla(level.dimension().location().toString()))continue;
            var file=net.minecraft.world.level.dimension.DimensionType.getStorageFolder(level.dimension(),root)
                    .resolve("data").resolve(DiscoveryJournal.NAME+".dat");
            if(!java.nio.file.Files.isRegularFile(file,java.nio.file.LinkOption.NOFOLLOW_LINKS))continue;
            var db=DiscoveryJournal.open(level,false);var run=db==null?null:db.unfinished();
            if(run!=null&&run.witnessed&&run.paused())surveys.add(run);
        }catch(RuntimeException|LinkageError invalid){/* never repair or replace an unreadable journal */}
        if(!surveys.isEmpty())parked=new Parked(server,List.copyOf(surveys));
    }
    @SubscribeEvent public void stopped(ServerStoppedEvent event){
        var p=parked;if(p!=null&&p.server==event.getServer())parked=null;
        var s=current;
        if(s!=null && s.level.getServer()==event.getServer())current=null;
    }
    @SubscribeEvent public void tick(TickEvent.ServerTickEvent event){
        var s=current;
        if(s==null || !s.run.observing() || event.phase!=TickEvent.Phase.END || event.getServer()!=s.level.getServer())return;
        s.run.transfers.clear();s.run.sensors.clear();s.run.freight.endTick();
        var server=event.getServer();
        if(server.getLevel(s.level.dimension())!=s.level){s.run.end("dimension");return;}
        if(server.getTickCount()%100==0){
            try{DevelopmentWorldGate.require(server.getWorldPath(LevelResource.ROOT));}
            catch(Exception missing){s.run.end("marker");return;}
        }
        s.run.tick(s.level.getGameTime(),stamp->{
            try{DevelopmentWorldGate.require(server.getWorldPath(LevelResource.ROOT));}
            catch(Exception missing){
                s.run.end("marker");
                throw new BuildingDiscovery.Reject(BuildingDiscovery.Reason.WAITING,"隔离标记失效");
            }
            return BuildingScan.discover(s.level,s.run,stamp);
        });
    }

    private static boolean inspecting(Session s,net.minecraftforge.event.level.ChunkEvent event){
        return s!=null && s.run.observing() && event.getLevel()==s.level && s.level.getServer().isSameThread()
                && event.getChunk() instanceof LevelChunk;
    }
    private static FreightChunks passage(net.minecraftforge.event.level.ChunkEvent event){
        if(!(event.getLevel() instanceof ServerLevel level)||!(event.getChunk() instanceof LevelChunk))return null;
        var d=tracking(level);return d==null||d.rewards.receipts.empty()&&d.freight.basins.water.ready.isEmpty()?null:d.freight.chunks;
    }
    private static String host(net.minecraftforge.event.level.ChunkEvent event){
        return ((ServerLevel)event.getLevel()).dimension().location().toString();
    }
    @SubscribeEvent public void loaded(net.minecraftforge.event.level.ChunkEvent.Load event){
        var pass=passage(event);
        if(pass!=null)pass.arrive(host(event),event.getChunk().getPos().toLong(),event.getChunk());
        var s=current;
        if(inspecting(s,event))s.run.reloaded(event.getChunk().getPos().toLong());
    }
    @SubscribeEvent(priority=net.minecraftforge.eventbus.api.EventPriority.LOWEST)
    public void unloading(net.minecraftforge.event.level.ChunkEvent.Unload event){
        var pass=passage(event);
        if(pass!=null)pass.leave(host(event),event.getChunk().getPos().toLong(),event.getChunk());
        var s=current;if(!inspecting(s,event))return;
        try{s.run.unloading((LevelChunk)event.getChunk(),s.level);}
        catch(RuntimeException | LinkageError error){s.run.reloaded(event.getChunk().getPos().toLong());}
    }
    @SubscribeEvent(priority=net.minecraftforge.eventbus.api.EventPriority.LOWEST)
    public void serialized(net.minecraftforge.event.level.ChunkDataEvent.Save event){
        var pass=passage(event);
        if(pass!=null)pass.save(host(event),event.getChunk().getPos().toLong(),event.getChunk(),event.getData());
        var s=current;if(!inspecting(s,event))return;
        var key=event.getChunk().getPos().toLong();
        try{
            if(s.run.detached.awaiting(key))s.run.detached.serialized(key,event.getData());
            else s.run.reloaded(key);
        }
        catch(RuntimeException | LinkageError error){s.run.reloaded(key);}
    }

    // Only physical drops already attributed to this session can follow the
    // player to another dimension. Generation and menu offers stay host-only.
    static Freight freight(){
        var s=current;
        return s!=null && s.level.getServer().isSameThread() && s.run.observing()?s.run.freight:null;
    }
    // A paused run accepts no events. It can still serialize proof for a
    // stopped belt when the player saves immediately after auto pause.
    static BuildingDiscovery saving(ServerLevel level){
        var s=current;
        return s!=null && level.getServer()==s.level.getServer() && level.getServer().isSameThread()
                && s.run.running() && Cargo.vanilla(level.dimension().location().toString())?s.run:null;
    }
    static BuildingDiscovery pendingSave(ServerLevel level,String run){
        var d=saving(level);
        if(run==null||d!=null&&d.id.equals(run))return d;
        var p=parked;
        if(p==null||p.server!=level.getServer()||!p.server.isSameThread()
                ||!Cargo.vanilla(level.dimension().location().toString()))return null;
        return pausedForSave(p.runs,run);
    }
    static BuildingDiscovery pausedForSave(List<BuildingDiscovery> runs,String run){
        BuildingDiscovery found=null;
        for(var candidate:runs)if(candidate.id.equals(run)){
            if(found!=null||!candidate.running()||!candidate.paused()||!candidate.witnessed)return null;
            found=candidate;
        }
        return found;
    }
    static BuildingDiscovery tracking(ServerLevel level){
        var s=current;
        return s!=null && level.getServer()==s.level.getServer() && level.getServer().isSameThread()
                && s.run.observing() && Cargo.vanilla(level.dimension().location().toString())?s.run:null;
    }
    static BuildingDiscovery active(ServerLevel level){
        var s=current;
        return s!=null && s.level==level && s.run.observing() && level.getServer().isSameThread()?s.run:null;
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
    static String packedKind(String id){
        return switch(id){
            case "minecraft:chest" -> "chest";
            case "minecraft:trapped_chest" -> "trapped";
            case "minecraft:barrel" -> "barrel";
            case "minecraft:dropper" -> "dropper";
            case "minecraft:hopper" -> "hopper";
            case "immersiveengineering:crate" -> "crate";
            case "immersiveengineering:reinforced_crate" -> "reinforced";
            default -> "unsupported";
        };
    }
    private static void note(List<NativeSource> observations,String id,CompoundTag tag){
        var source=NativeSource.of(id,tag.getString("LootTable"));
        if(source!=null)observations.add(source);
    }
    public static void promoted(ServerLevel level,ProtoChunk proto){
        var s=current;
        if(s==null || s.level!=level || !level.getServer().isSameThread() || !s.run.observing()
                || proto instanceof ImposterProtoChunk)return;
        var run=s.run;
        if(!run.canCapture()){run.rejectChunk();return;}
        // Only the proto constructor has the original vehicle list. No world lookups,
        // inventory reads, chunk requests or writes here, including for packed entries.
        try{
            var live=proto.getBlockEntities();var packed=proto.getBlockEntityNbts();
            if((long)live.size()+packed.size()+proto.getEntities().size()>2048){run.rejectChunk();return;}
            var stamps=new ArrayList<Stamp>();
            var nativeOnly=new ArrayList<NativeSource>();
            for(var e:live.entrySet()){
                var block=e.getValue();
                if(block.getClass()==BrushableBlockEntity.class){
                    note(nativeOnly,"minecraft:brushable_block",block.saveWithoutMetadata());continue;
                }
                if(block.getClass()==DispenserBlockEntity.class){
                    note(nativeOnly,"minecraft:dispenser",block.saveWithoutMetadata());continue;
                }
                if(!(block instanceof RandomizableContainerBlockEntity box))continue;
                String kind=ExteriorFill.kind(box);
                if(!kind.equals("unsupported"))block(stamps,run.host,e.getKey(),kind,box.saveWithoutMetadata());
            }
            for(var e:packed.entrySet()){
                if(live.containsKey(e.getKey()))continue;
                var n=e.getValue();
                note(nativeOnly,n.getString("id"),n);
                block(stamps,run.host,e.getKey(),packedKind(n.getString("id")),n);
            }
            for(var entity:proto.getEntities())cart(stamps,run.host,entity);
            run.capture(proto.getPos().toLong(),stamps,level.getGameTime(),nativeOnly);
        }catch(RuntimeException | LinkageError error){run.rejectChunk();}
    }
}
