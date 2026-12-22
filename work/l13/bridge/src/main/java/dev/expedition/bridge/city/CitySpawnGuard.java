package dev.expedition.bridge.city;

import dev.expedition.bridge.ExpeditionBridge;
import dev.expedition.bridge.content.wda.CityFootprint;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.raid.Raider;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.MobSpawnEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import static dev.expedition.bridge.city.CityDanger.*;
import static dev.expedition.bridge.city.CityPressure.Point;
import static dev.expedition.bridge.city.CityTrace.*;

/** L12 owns only freshly observed arrivals in ticking city chunks. Never read
 * persisted spawn type as proof of a new spawn, load terrain or despawn a mob. */
public final class CitySpawnGuard {
    public static final CitySpawnGuard INSTANCE=new CitySpawnGuard();
    private CitySpawnGuard(){}
    private final Map<ServerLevel,Session> sessions=new IdentityHashMap<>();
    private static long now(ServerLevel level){return level.getServer().getTickCount();}
    private static String dimension(ServerLevel level){return level.dimension().location().toString();}
    private static Point point(BlockPos p){return new Point(p.getX(),p.getY(),p.getZ());}
    private static BlockPos pos(Point p){return new BlockPos(p.x(),p.y(),p.z());}
    static boolean hostile(Mob mob){
        return !(mob instanceof TamableAnimal pet&&pet.isTame())
                &&(mob instanceof Enemy||mob.getType().getCategory()==MobCategory.MONSTER);
    }
    private static boolean excluded(Mob mob,Source source){
        // Protect progression and wave accounting. Vexes and reinforcements remain managed.
        return mob.getType()==EntityType.WITHER||mob.getType()==EntityType.ENDER_DRAGON
                ||mob instanceof Raider raid&&(raid.hasActiveRaid()||source==Source.EVENT)
                ||mob.isPassenger()||mob.isVehicle();
    }
    private static Mark mark(Mob mob){
        var nbt=mob.getPersistentData();
        return nbt.getBoolean("apoth.boss")?Mark.APOTH_BOSS:
                !nbt.getString("apoth.miniboss").isEmpty()?Mark.APOTH_MINIBOSS:Mark.NONE;
    }
    private Session session(ServerLevel level){
        if(!level.getServer().isSameThread()||!CityPlan.accepts(dimension(level)))return null;
        return sessions.computeIfAbsent(level,k->new Session(CityConfig.rules()));
    }
    private record Stamp(long tick,CityPlan.Sample sample) {}
    private record Site(CityPlan.Status status,CityPlan.Zone zone,CityRoom.State room){
        Band band(){return CityDanger.band(zone,room);}
    }
    private record Arrival(Mob mob,EntityJoinLevelEvent event,Tally tally) {}
    private static final class Session {
        final Rules rules;
        final CityOrigins<Mob> origins=new CityOrigins<>();
        final CityPressure<Mob> pressure=new CityPressure<>();
        final List<Arrival> arrivals=new ArrayList<>();
        final Map<Long,Stamp> columns=new LinkedHashMap<>(128,0.75f,true){
            @Override protected boolean removeEldestEntry(Map.Entry<Long,Stamp> e){return size()>1024;}
        };
        CityTrace trace;
        boolean warned;
        Session(Rules rules){this.rules=rules;}
        void warn(Throwable error) {
            if(!warned){
                warned=true;
                ExpeditionBridge.LOGGER.warn("L12 cannot verify this city site; leaving spawn to existing rules",error);
            }
        }
        private CityPlan.Sample sample(ServerLevel level,BlockPos p) {
            if(level.isOutsideBuildHeight(p)||!level.getWorldBorder().isWithinBounds(p))
                return CityPlan.Sample.miss(CityPlan.Status.OUT_OF_BOUNDS);
            int x=p.getX()>>4,z=p.getZ()>>4;
            long key=ChunkPos.asLong(x,z),time=now(level);
            // JoinLevel may also run during chunk promotion. Never wait for it.
            if(!level.isPositionEntityTicking(p)||!level.areEntitiesLoaded(key)
                    ||level.getChunkSource().getChunkNow(x,z)==null)
                return CityPlan.Sample.miss(CityPlan.Status.UNLOADED);
            var cached=columns.get(key);
            if(cached!=null&&time>=cached.tick&&time-cached.tick<200)return cached.sample;
            var sample=CityFootprint.survey(level,x,z);
            if(sample.status()==CityPlan.Status.OK||sample.status()==CityPlan.Status.NO_PROFILE
                    ||sample.status()==CityPlan.Status.NO_API)columns.put(key,new Stamp(time,sample));
            return sample;
        }
        Site site(ServerLevel level,BlockPos p,boolean room) {
            var sample=sample(level,p);
            var zone=sample.zone(p.getY());
            var state=CityRoom.State.UNCHECKED;
            // No flood fill for ordinary dark-floor spawns. Never cache living
            // claims: a light, door, bed, cage or mob may change within a tick.
            if(room&&zone.urban()&&level.getBrightness(LightLayer.BLOCK,p)>=CityRoom.MIN_LIGHT)
                state=CityRoom.scan(p.getX(),p.getZ(),new CityBlocks(level,p)).state();
            return new Site(sample.status(),zone,state);
        }
        private CityPressure.Live<Mob> live(ServerLevel level,Point at) {
            var live=new CityPressure.Live<Mob>(at);
            var box=new AABB(pos(at)).inflate(CityPressure.DISTRICT,CityPressure.DISTRICT_Y,CityPressure.DISTRICT);
            for(var m:level.getEntitiesOfClass(Mob.class,box,e->e.isAlive()&&hostile(e)))
                live.add(m,point(m.blockPosition()));
            return live;
        }
        Preview preview(ServerLevel level,BlockPos at){
            var site=site(level,at,true);
            var band=site.band();var here=point(at);
            var nearby=site.zone.urban()?live(level,here):new CityPressure.Live<Mob>(here);
            var forecast=new EnumMap<Source,Reason>(Source.class);
            Count natural=Count.EMPTY;
            for(var source:Source.values())if(source.managed()){
                var counts=site.zone.urban()?pressure.count(now(level),source,nearby):Count.EMPTY;
                if(source==Source.NATURAL)natural=counts;
                forecast.put(source,decide(rules,band,source,false,counts).reason());
            }
            return new Preview(here,site.status,site.zone,site.room,band,rules.local(band),natural,forecast);
        }
        boolean watching(ServerLevel level,BlockPos p){return trace!=null&&trace.accepts(now(level),point(p));}
        void stage(ServerLevel level,Mob mob,String raw,Stage stage) {
            var p=mob.blockPosition();
            if(!watching(level,p))return;
            var site=site(level,p,false);
            trace.record(new Key(stage,site.status,site.zone,BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).toString(),
                    mark(mob),raw,Source.of(raw),null,null,false,false,false,false),null);
        }
        void join(ServerLevel level,Mob mob,String raw,EntityJoinLevelEvent event) {
            var p=mob.blockPosition();var here=point(p);
            boolean watch=watching(level,p),prior=event.isCanceled();
            var source=Source.of(raw);
            boolean exempt=prior||!source.managed()||excluded(mob,source);
            if(exempt&&!watch)return;
            var site=site(level,p,!exempt);
            Band band=site.band();
            if(band==Band.OUTSIDE&&!watch)return;
            long time=now(level);
            Count counts=exempt||band==Band.OUTSIDE||band==Band.SHELTER?Count.EMPTY:
                    pressure.count(time,source,live(level,here));
            var verdict=decide(rules,band,source,exempt,counts);
            if(verdict.deny())event.setCanceled(true);
            else if(!exempt&&band!=Band.OUTSIDE)pressure.reserve(time,mob,here,source);
            if(watch){
                var key=new Key(Stage.JOIN,site.status,site.zone,BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).toString(),
                        mark(mob),raw==null?"UNVERIFIED":raw,source,band,verdict.reason(),prior,verdict.deny(),verdict.wouldDeny(),
                        source==Source.CAGE&&mob.getType()==EntityType.ZOMBIE&&trace.center.equals(here)
                                &&mob.getTags().contains("L12C"));
                var row=trace.record(key,new Evidence(time,here,site.room,counts,exempt));
                if(row!=null)arrivals.add(new Arrival(mob,event,row));
            }
        }
        void finish(ServerLevel level) {
            origins.clear();
            pressure.settle(now(level),m->level.getEntity(m.getUUID())==m);
            for(var a:arrivals)a.tally.finish(level.getEntity(a.mob.getUUID())==a.mob,a.event.isCanceled());
            arrivals.clear();
        }
    }

    private void tag(MobSpawnEvent event,MobSpawnType type,Stage stage,boolean denied) {
        if(!(event.getLevel() instanceof ServerLevel level)||!level.getServer().isSameThread()
                ||!hostile(event.getEntity()))return;
        var s=session(level);
        if(s==null||s.rules.mode()==Mode.OFF)return;
        s.origins.mark(now(level),event.getEntity(),type.name(),denied);
        try {s.stage(level,event.getEntity(),type.name(),stage);}
        catch(RuntimeException|LinkageError e){s.warn(e);}
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public void position(MobSpawnEvent.PositionCheck event) {
        boolean denied=event.getResult()==net.minecraftforge.eventbus.api.Event.Result.DENY;
        tag(event,event.getSpawnType(),denied?Stage.POSITION_DENIED:Stage.POSITION,denied);
    }
    @SubscribeEvent(priority=EventPriority.LOWEST,receiveCanceled=true)
    public void initialize(MobSpawnEvent.FinalizeSpawn event) {
        // Cancelling finalizeSpawn alone only skips vanilla setup. Forge's
        // spawnCancelled flag is separate; miniboss replacements may skip setup.
        boolean stop=event.getEntity().isSpawnCancelled();
        tag(event,event.getSpawnType(),stop?Stage.SPAWN_STOPPED:Stage.FINALIZE,stop);
    }
    @SubscribeEvent(priority=EventPriority.LOWEST,receiveCanceled=true)
    public void joining(EntityJoinLevelEvent event) {
        if(!(event.getLevel() instanceof ServerLevel level)||!level.getServer().isSameThread()
                ||!(event.getEntity() instanceof Mob mob)||!hostile(mob))return;
        var s=session(level);
        if(s==null||s.rules.mode()==Mode.OFF)return;
        String raw=s.origins.take(now(level),mob,event.loadedFromDisk());
        if(event.loadedFromDisk()||mob.level()!=level||mob.isAddedToWorld())return;
        try {s.join(level,mob,raw,event);}
        catch(RuntimeException|LinkageError e){s.warn(e);}
    }
    @SubscribeEvent public void end(TickEvent.ServerTickEvent event) {
        if(event.phase!=TickEvent.Phase.END)return;
        sessions.forEach((level,s)->{if(level.getServer()==event.getServer())s.finish(level);});
    }
    @SubscribeEvent public void chunk(net.minecraftforge.event.level.ChunkEvent.Unload event) {
        if(event.getLevel() instanceof ServerLevel level&&level.getServer().isSameThread()){
            var s=sessions.get(level);
            if(s!=null)s.columns.remove(event.getChunk().getPos().toLong());
        }
    }
    @SubscribeEvent public void unload(LevelEvent.Unload event) {
        if(event.getLevel() instanceof ServerLevel level&&level.getServer().isSameThread())sessions.remove(level);
    }
    @SubscribeEvent public void stopped(ServerStoppedEvent event) {sessions.clear();}

    Rules settings(ServerLevel level){return session(level).rules;}
    Preview begin(ServerLevel level,BlockPos p) {
        var s=session(level);
        if(s==null||s.rules.mode()==Mode.OFF)return null;
        var initial=s.preview(level,p);
        s.trace=new CityTrace(dimension(level),now(level),s.rules,initial);
        return initial;
    }
    Report report(ServerLevel level) {
        var s=session(level);
        if(s==null||s.trace==null)return null;
        return s.trace.report(now(level),s.preview(level,pos(s.trace.center)));
    }
    Preview preview(ServerLevel level,BlockPos p) {
        var s=session(level);
        return s==null?null:s.preview(level,p);
    }
}
