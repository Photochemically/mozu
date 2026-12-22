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
import net.minecraft.world.item.Items;
import static dev.expedition.bridge.city.CityFormation.*;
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
                &&(mob instanceof Enemy||mob.getType().getCategory()==MobCategory.MONSTER
                   ||mob instanceof TamableAnimal&&CityDirect.MINION.equals(id(mob)));
    }
    private static boolean excluded(Mob mob,Source source){
        // Protect progression and wave accounting. Vexes and reinforcements remain managed.
        return mob.getType()==EntityType.WITHER||mob.getType()==EntityType.ENDER_DRAGON
                ||mob instanceof Raider raid&&(raid.hasActiveRaid()||source==Source.EVENT)
                ||mob.isPassenger()||mob.isVehicle();
    }
    static String id(Mob mob){return BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).toString();}
    static Mark marker(net.minecraft.nbt.CompoundTag nbt){
        // Apotheosis 7.4.8 stores an ID at finalize, then true at initBoss.
        return nbt.getBoolean("apoth.boss")?Mark.APOTH_BOSS:
                nbt.getBoolean("apoth.miniboss")||!nbt.getString("apoth.miniboss").isBlank()?Mark.APOTH_MINIBOSS:Mark.NONE;
    }
    private static Mark mark(Mob mob){return marker(mob.getPersistentData());}
    static Unit classify(String id,boolean ranged,Mark mark,String pending){
        // The two locked overworld archer templates equip at LOWEST, after admission.
        boolean deferredBow=mark==Mark.APOTH_MINIBOSS&&("minecraft:skeleton".equals(id)||"minecraft:stray".equals(id))
                &&("apotheosis:overworld/honeyed_archer".equals(pending)||"apotheosis:overworld/undead_knight".equals(pending));
        return new Unit(role(id,ranged||deferredBow),mark!=Mark.NONE);
    }
    private static Unit unit(Mob mob,Mark mark){
        boolean ranged=mob instanceof net.minecraft.world.entity.monster.RangedAttackMob
                &&(mob.isHolding(Items.BOW)||mob.isHolding(Items.CROSSBOW)||mob.isHolding(Items.TRIDENT));
        return classify(id(mob),ranged,mark,mark==Mark.APOTH_MINIBOSS?mob.getPersistentData().getString("apoth.miniboss"):"");
    }
    private Session session(ServerLevel level){
        if(!level.getServer().isSameThread()||!CityPlan.accepts(dimension(level)))return null;
        return sessions.computeIfAbsent(level,k->new Session(CityConfig.rules(),CityConfig.formation()));
    }
    private record Stamp(long tick,CityPlan.Sample sample) {}
    private record Site(CityPlan.Status status,CityPlan.Zone zone,CityRoom.State room){
        Band band(){return CityDanger.band(zone,room);}
    }
    private record Check(Site site,Point point,Unit unit,Mark mark,Count counts,Stock stock,boolean exempt,Verdict verdict) {}
    private record Arrival(Mob mob,EntityJoinLevelEvent event,Tally tally) {}
    private static final class Session {
        final Rules rules;
        final Policy formation;
        final IdentityHashMap<Mob,Check> approved=new IdentityHashMap<>();
        final Set<Mob> supporting=Collections.newSetFromMap(new IdentityHashMap<>());
        final CityOrigins<Mob> origins=new CityOrigins<>();
        final CityPressure<Mob> pressure=new CityPressure<>();
        final List<Arrival> arrivals=new ArrayList<>();
        final Map<Long,Stamp> columns=new LinkedHashMap<>(128,0.75f,true){
            @Override protected boolean removeEldestEntry(Map.Entry<Long,Stamp> e){return size()>1024;}
        };
        CityTrace trace;
        boolean warned;
        Session(Rules rules,Policy formation){this.rules=rules;this.formation=formation;}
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
                live.add(m,point(m.blockPosition()),unit(m,mark(m)));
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
            return new Preview(here,site.status,site.zone,site.room,band,rules.local(band),natural,nearby.stock(),forecast);
        }
        boolean watching(ServerLevel level,BlockPos p){return trace!=null&&trace.accepts(now(level),point(p));}
        void stage(ServerLevel level,Mob mob,String raw,Stage stage) {
            var p=mob.blockPosition();
            if(!watching(level,p))return;
            var site=site(level,p,false);
            trace.record(new Key(stage,site.status,site.zone,BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).toString(),
                    mark(mob),raw,Source.of(raw),null,null,null,false,false,false,false),null);
        }
        Check evaluate(ServerLevel level,Mob mob,String raw,BlockPos p,boolean exempt,Unit preceding){
            var here=point(p);
            var source=Source.of(raw);
            var site=site(level,p,!exempt);
            Band band=site.band();
            if(band==Band.OUTSIDE&&!watching(level,p))return null;
            var marker="APOTH_NATURAL".equals(raw)?Mark.APOTH_BOSS:mark(mob);
            var candidate=unit(mob,marker);
            boolean skip=exempt||band==Band.OUTSIDE||band==Band.SHELTER;
            var nearby=skip?new CityPressure.Live<Mob>(here):live(level,here);
            Count counts=skip?Count.EMPTY:pressure.count(now(level),source,nearby);
            Stock stock=nearby.stock();
            if(!skip&&preceding!=null){
                counts=CityPressure.afterCompanion(counts);
                stock=stock.include(preceding,true);
            }
            boolean foreign=source==Source.NATURAL&&level.dimension().equals(net.minecraft.world.level.Level.OVERWORLD)
                    &&!id(mob).startsWith("minecraft:");
            var verdict=check(rules.mode(),decide(rules,band,source,exempt,counts),
                    formation,stock,candidate,foreign);
            return new Check(site,here,candidate,marker,counts,stock,exempt,verdict);
        }
        // In 7.4.8 a mounted boss returns the vehicle from createBoss. Test
        // both slots before either add, then use the same decision exactly once.
        boolean natural(ServerLevel level,Mob root){
            Mob rider=null;
            if(root.isVehicle()){
                if(root.getPassengers().size()!=1||!(root.getFirstPassenger() instanceof Mob passenger)
                        ||!hostile(passenger)||mark(passenger)!=Mark.APOTH_BOSS)return true;
                rider=passenger;
            }
            String raw=rider==null?"APOTH_NATURAL":"APOTH_MOUNT";
            var p=root.blockPosition();
            var first=evaluate(level,root,raw,p,false,null);
            if(first==null)return true;
            if(first.verdict.deny()){
                log(level,root,raw,null,first);
                return false;
            }
            if(rider!=null){
                var second=evaluate(level,rider,"APOTH_NATURAL",p,false,first.unit);
                if(second==null)return true;
                if(second.verdict.deny()){
                    log(level,rider,"APOTH_NATURAL",null,second);
                    return false;
                }
                approved.put(rider,second);
                origins.mark(now(level),rider,"APOTH_NATURAL",false);
            }
            approved.put(root,first);
            origins.mark(now(level),root,raw,false);
            return true;
        }
        void join(ServerLevel level,Mob mob,String raw,EntityJoinLevelEvent event) {
            var result=approved.remove(mob);
            if(event.isCanceled()||result==null||!("APOTH_NATURAL".equals(raw)||"APOTH_MOUNT".equals(raw))){
                boolean exempt=event.isCanceled()||!Source.of(raw).managed()||excluded(mob,Source.of(raw));
                if(exempt&&!watching(level,mob.blockPosition()))return;
                result=evaluate(level,mob,raw,mob.blockPosition(),exempt,null);
            }
            if(result==null)return;
            if(result.verdict.deny())event.setCanceled(true);
            else if(!result.exempt&&result.verdict.band()!=Band.OUTSIDE){
                pressure.reserve(now(level),mob,result.point,Source.of(raw),result.unit);
                if(result.mark==Mark.APOTH_MINIBOSS)supporting.add(mob);
            }
            log(level,mob,raw,event,result);
        }
        private void log(ServerLevel level,Mob mob,String raw,EntityJoinLevelEvent event,Check result){
            if(trace==null||!trace.accepts(now(level),result.point))return;
            boolean preflight=event==null;
            var v=result.verdict;
            var key=new Key(preflight?Stage.BOSS_REJECTED:Stage.JOIN,result.site.status,result.site.zone,id(mob),
                    result.mark,raw==null?"UNVERIFIED":raw,Source.of(raw),result.unit.role(),v.band(),v.reason(),
                    !preflight&&event.isCanceled()&&!v.deny(),v.deny(),v.wouldDeny(),Source.of(raw)==Source.CAGE
                            &&mob.getType()==EntityType.ZOMBIE&&trace.center.equals(result.point)
                            &&mob.getTags().contains("L12C"));
            var row=trace.record(key,new Evidence(now(level),result.point,result.site.room,result.counts,result.stock,result.exempt));
            if(!preflight&&row!=null)arrivals.add(new Arrival(mob,event,row));
        }
        void finish(ServerLevel level) {
            origins.clear();
            supporting.clear();
            approved.clear();
            pressure.settle(now(level),m->level.getEntity(m.getUUID())==m);
            for(var a:arrivals)a.tally.finish(level.getEntity(a.mob.getUUID())==a.mob,a.event.isCanceled());
            arrivals.clear();
        }
    }

    // These method-specific calls prove newly constructed mobs; a persistent
    // tag alone must never turn a transfer or load into a fresh admission.
    static boolean direct(ServerLevel level,Mob mob,String raw,Mob parent){
        var s=INSTANCE.session(level);
        if(s==null||s.rules.mode()==Mode.OFF||mob.isAddedToWorld()||mob.level()!=level||!hostile(mob))return true;
        if("APOTH_SUPPORT".equals(raw)&&!s.supporting.contains(parent))return true;
        if("APOTH_NATURAL".equals(raw)){
            try {
                return s.natural(level,mob);
            } catch(RuntimeException|LinkageError e){s.warn(e);return true;}
        }
        s.origins.mark(now(level),mob,raw,false);
        return true;
    }

    private void tag(MobSpawnEvent event,MobSpawnType type,Stage stage,boolean denied) {
        var access=event.getLevel();
        // Apotheosis light overrides pass a LyingLevel, never use its light
        // for the actual room. Do not treat worldgen regions as live worlds.
        if(!(access instanceof ServerLevel)&&!(type==MobSpawnType.SPAWNER&&access.getClass().getName()
                .equals("dev.shadowsoffire.apotheosis.spawn.spawner.LyingLevel")))return;
        var level=access.getLevel();
        if(!level.getServer().isSameThread()||event.getEntity().level()!=level||!hostile(event.getEntity()))return;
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
    // Delayed miniboss conversion creates its support at LOWEST. Reject the
    // parent first so a denied parent cannot leave its entourage behind.
    @SubscribeEvent(priority=EventPriority.LOW,receiveCanceled=true)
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

    Policy formation(ServerLevel level){return session(level).formation;}
    Rules settings(ServerLevel level){return session(level).rules;}
    Preview begin(ServerLevel level,BlockPos p) {
        var s=session(level);
        if(s==null||s.rules.mode()==Mode.OFF)return null;
        var initial=s.preview(level,p);
        s.trace=new CityTrace(dimension(level),now(level),s.rules,s.formation,initial);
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
