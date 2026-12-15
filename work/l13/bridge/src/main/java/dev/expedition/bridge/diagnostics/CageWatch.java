package dev.expedition.bridge.diagnostics;

import com.google.gson.*;
import dev.expedition.bridge.domain.PortalRecord;
import dev.expedition.bridge.content.wda.CagePredicate;
import dev.expedition.bridge.content.wda.TowerCages;
import dev.expedition.bridge.portal.GoldPortalService;
import dev.expedition.bridge.storage.ExpeditionSavedData;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraftforge.event.OnDatapackSyncEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.MobSpawnEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.*;
import org.dimdev.dimdoors.world.ModDimensions;
import java.util.*;
import static dev.expedition.bridge.diagnostics.CageTrace.*;

/** Server-thread-only, opt-in diagnostics. Never find a source by scanning near a spawned mob. */
public final class CageWatch {
    private static CageWatch window;
    private final ServerLevel level;
    private final CageTrace trace;
    private final PendingByIdentity<Entity,Pending> pending=new PendingByIdentity<>();
    private PlacementCall check;

    private static final class Pending {
        final Cage cage;
        final String type;
        EntityJoinLevelEvent join;
        Pending(Cage cage,String type){this.cage=cage;this.type=type;}
    }

    private CageWatch(ServerLevel level,PortalRecord portal) {
        this.level=level;
        trace=new CageTrace(portal.id(),portal.destination().bounds(),level.getGameTime());
    }

    static String start(CommandSourceStack source) throws Exception {
        var player=source.getPlayerOrException();
        var level=player.serverLevel();
        if(level.dimension()!=ModDimensions.DUNGEON)throw new IllegalStateException("请先进入地牢口袋");
        if(window!=null && window.trace.running())throw new IllegalStateException("已有观测，请先停止并导出");
        var portal=ExpeditionSavedData.get(level.getServer()).records().stream()
                .filter(p->p.phase()==PortalRecord.Phase.READY && p.effectiveTier()>=1
                        && GoldPortalService.inside(p,player) && GoldPortalService.nativeIdentityMatches(level.getServer(),p))
                .findFirst().orElseThrow(()->new IllegalStateException("请站在已就绪的受管探索实例内"));
        window=new CageWatch(level,portal);
        return "已开始观测本实例刷怪笼，最多 6000 刻。靠近目标笼后用 /expedition test cages status 查看。实例 "+portal.id();
    }

    static String status(MinecraftServer server,boolean stop) {
        var w=window;
        if(w==null || w.level.getServer()!=server)throw new IllegalStateException("本次存档会话没有刷怪笼观测");
        if(stop)w.close("operator");
        return (w.trace.running()?"观测中":"已停止")+"，观察到 "+w.trace.size()+" 个笼，尝试 "+w.trace.attempts()
                +" 次。导出 /expedition audit snapshot "+w.trace.instance;
    }

    static JsonElement snapshot(MinecraftServer server,UUID portal) {
        var w=window;
        return w!=null && w.level.getServer()==server && w.trace.matches(portal)
                ?w.trace.snapshot(w.level.getGameTime()):JsonNull.INSTANCE;
    }

    private static Pos point(BlockPos p){return new Pos(p.getX(),p.getY(),p.getZ());}
    private static String id(EntityType<?> type){return BuiltInRegistries.ENTITY_TYPE.getKey(type).toString();}

    private static Cage source(Object logic) {
        var w=window;
        if(w==null || !w.trace.running() || !w.level.getServer().isSameThread() || !(logic instanceof BaseSpawner s))
            return null;
        var tile=s.getSpawnerBlockEntity();
        if(!(tile instanceof SpawnerBlockEntity cage) || tile.isRemoved() || tile.getLevel()!=w.level
                || cage.getSpawner()!=s)return null;
        return w.trace.source(point(tile.getBlockPos()),s.getClass().getName());
    }

    public static void activation(Object source,Level level,boolean active) {
        if(window==null || window.level!=level)return;
        var c=source(source);
        if(c!=null)c.activation(level.getGameTime(),active);
    }

    public static void current(Object source,Level level,SpawnData next) {
        if(window==null || window.level!=level || next==null)return;
        var c=source(source);
        if(c!=null)c.observe(next.getEntityToSpawn().getString("id"),next.getCustomSpawnRules().isPresent());
    }

    public static void attempt(Object source) {
        var c=source(source);
        if(c!=null)c.attempt();
    }

    public static void reset(Object source) {
        var c=source(source);
        if(c!=null)c.resets++;
    }

    /** Called at the actual spawner predicate call site. The original is invoked exactly once. */
    public static boolean placement(Object source,EntityType<?> type,ServerLevelAccessor world,MobSpawnType reason,
                                    BlockPos pos,RandomSource random) {
        var c=source(source);
        var scope=TowerCages.resolve(source,type,world,reason,pos);
        if(c==null || reason!=MobSpawnType.SPAWNER)
            return CagePredicate.evaluate(scope,()->SpawnPlacements.checkSpawnRules(type,world,reason,pos,random));
        var w=window;
        var prior=w.check;
        var observation=new PlacementCall(type,world,pos,random);
        w.check=observation;
        boolean allowed;
        try {
            allowed=CagePredicate.evaluate(scope,()->SpawnPlacements.checkSpawnRules(type,world,reason,pos,random));
        } finally {
            w.check=prior;
        }
        if(scope!=null && scope.adapted())c.count(id(type),Result.BIOME_ADAPTED);
        if(scope!=null && scope.full())c.count(id(type),Result.INSTANCE_LIMIT);
        // Read the real light only in an already-loaded chunk. A modified cage can test synthetic light.
        boolean loaded=w.level.hasChunkAt(pos);
        c.check(id(type),observation.original(),allowed,point(pos),
                loaded?w.level.getBrightness(LightLayer.BLOCK,pos):-1,
                loaded?w.level.getBrightness(LightLayer.SKY,pos):-1);
        return allowed;
    }

    public static void position(BaseSpawner source,Mob mob,MobSpawnType reason,boolean accepted) {
        if(window==null || reason!=MobSpawnType.SPAWNER || mob.level()!=window.level)return;
        var c=source(source);
        if(c==null)return;
        var type=id(mob.getType());
        c.count(type,accepted?Result.POSITION_PASS:Result.POSITION_REJECT);
        if(accepted)window.pending.put(mob,new Pending(c,type));
    }

    public static void addition(ServerLevel level,Entity entity,boolean added) {
        var w=window;
        if(w==null || w.level!=level || !level.getServer().isSameThread())return;
        var p=w.pending.take(entity);
        if(p!=null)w.finish(entity,p,added);
    }

    private void finish(Entity entity,Pending p,Boolean added) {
        var result=CageTrace.addition(added,trace.inside(point(entity.blockPosition())),
                p.join!=null && p.join.isCanceled(),entity instanceof Mob mob && mob.isSpawnCancelled());
        p.cage.count(p.type,result);
        if(result==Result.ADDED_INSIDE)p.cage.lastSpawn=entity.getUUID();
    }

    private void flush() {
        pending.finishTick((mob,p)->finish(mob,p,null));
    }

    private void close(String reason) {
        flush();
        trace.stop(level.getGameTime(),reason);
    }

    public static final class CageSpawnEvents {
        @SubscribeEvent(priority=EventPriority.HIGHEST)
        public void placement(MobSpawnEvent.SpawnPlacementCheck event) {
            var w=window;
            if(w==null || !w.level.getServer().isSameThread())return;
            var c=w.check;
            if(c!=null && event.getSpawnType()==MobSpawnType.SPAWNER)
                c.capture(event.getEntityType(),event.getLevel(),event.getPos(),event.getRandom(),event.getDefaultResult());
        }

        @SubscribeEvent(priority=EventPriority.LOWEST,receiveCanceled=true)
        public void joining(EntityJoinLevelEvent event) {
            var w=window;
            if(w==null || event.getLevel()!=w.level || !w.level.getServer().isSameThread() || event.loadedFromDisk())return;
            var p=w.pending.get(event.getEntity());
            if(p!=null)p.join=event;
        }

        @SubscribeEvent public void tick(TickEvent.LevelTickEvent event) {
            var w=window;
            if(w==null || event.level!=w.level || !w.trace.running() || event.phase!=TickEvent.Phase.END)return;
            w.flush();
            if(w.level.getGameTime()-w.trace.start>=MAX_TICKS)w.close("timeout");
        }

        @SubscribeEvent public void reload(OnDatapackSyncEvent event) {
            var w=window;
            if(w!=null && event.getPlayer()==null && event.getPlayerList().getServer()==w.level.getServer())w.close("datapack_reload");
        }

        @SubscribeEvent public void stopped(ServerStoppedEvent event) {
            if(window!=null && event.getServer()==window.level.getServer())window=null;
        }
    }
}
