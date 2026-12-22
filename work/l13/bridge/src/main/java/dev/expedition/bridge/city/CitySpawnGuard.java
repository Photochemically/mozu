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
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraft.world.level.BaseSpawner;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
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
    private volatile boolean observing;

    // Reuse the existing vanilla probes. A closed watch never performs a
    // dimension lookup, terrain read, player scan or per-attempt allocation.
    public static void observe(ServerLevel level,MobCategory category,BlockPos at,CityNight.Step step){
        if(category!=MobCategory.MONSTER||!INSTANCE.observing||!level.getServer().isSameThread())return;
        var s=INSTANCE.sessions.get(level);
        if(s==null||!s.watching(level,at))return;
        try {
            long tick=now(level),time=level.getDayTime();
            var p=point(at);
            var zone=s.sample(level,at).zone(p.y());
            for(var w:s.windows.all())if(w.accepts(tick,p))
                w.night.phase(step,zone,time,tick,p,()->light(level,at));
        } catch(RuntimeException|LinkageError e){s.warn(e);}
    }
    private static int light(ServerLevel level,BlockPos at){
        if(level.isOutsideBuildHeight(at))return -1;
        var chunk=level.getChunkSource().getChunkNow(at.getX()>>4,at.getZ()>>4);
        return chunk!=null&&chunk.isLightCorrect()?level.getBrightness(LightLayer.BLOCK,at):-1;
    }
    static CityNight.Frame frame(ServerLevel level,Point center){
        var at=pos(center);
        double d=Double.POSITIVE_INFINITY;
        for(var p:level.players())if(p.isAlive()&&!p.isSpectator())
            d=Math.min(d,p.distanceToSqr(center.x()+0.5,center.y(),center.z()+0.5));
        return new CityNight.Frame(now(level),Math.floorMod(level.getDayTime(),24000),CityNight.range(d),
                level.isPositionEntityTicking(at),level.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING),
                level.getDifficulty()==net.minecraft.world.Difficulty.PEACEFUL,light(level,at));
    }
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
        return sessions.computeIfAbsent(level,k->new Session(CityConfig.rules(),CityConfig.formation(),CityConfig.farm()));
    }
    private record Stamp(long tick,CityPlan.Sample sample) {}
    private record Site(CityPlan.Status status,CityPlan.Zone zone,CityRoom.State room){
        Band band(){return CityDanger.band(zone,room);}
    }
    private record Check(Site site,Point point,Unit unit,Mark mark,Count counts,Stock stock,boolean exempt,Verdict verdict,Point cage,Load load) {}
    private record Arrival(Mob mob,EntityJoinLevelEvent event,Tally tally) {}
    private static final class Session {
        final Rules rules;
        final Policy formation;
        final CityFarm.Limits farm;
        final CityWindows windows=new CityWindows();
        long quickStops,roomScans,populationScans,visited,deckReads,reused,columnsHit,columnsMiss,capped;
        final IdentityHashMap<Mob,Check> approved=new IdentityHashMap<>();
        final Set<Mob> supporting=Collections.newSetFromMap(new IdentityHashMap<>());
        final CityOrigins<Mob> origins=new CityOrigins<>();
        final CityPressure<Mob> pressure=new CityPressure<>();
        final List<Arrival> arrivals=new ArrayList<>();
        final Map<Long,Stamp> columns=new LinkedHashMap<>(128,0.75f,true){
            @Override protected boolean removeEldestEntry(Map.Entry<Long,Stamp> e){return size()>1024;}
        };
        boolean warned;
        Session(Rules rules,Policy formation,CityFarm.Limits farm){
            this.rules=rules;this.formation=formation;this.farm=farm;
        }
        String workload(){
            return "本维度本次加载累计 · 规划命中 "+columnsHit+"，查询 "+columnsMiss+"，查房 "+roomScans
                    +"，敌怪扫描 "+populationScans+" 次，共 "+visited+" 只次，楼板读取 "+deckReads
                    +"，达街区扫描上限 "+capped+"，提前拦截 "+quickStops+"，骑乘复用 "+reused+"。含管理员预判，不代表耗时。";
        }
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
            if(cached!=null&&time>=cached.tick&&time-cached.tick<200){columnsHit++;return cached.sample;}
            columnsMiss++;
            var sample=CityFootprint.survey(level,x,z);
            if(sample.status()==CityPlan.Status.OK||sample.status()==CityPlan.Status.NO_PROFILE
                    ||sample.status()==CityPlan.Status.NO_API)columns.put(key,new Stamp(time,sample));
            return sample;
        }
        Site site(ServerLevel level,BlockPos p,boolean room) {
            var sample=sample(level,p);
            var zone=sample.zone(p.getY());
            var result=new Site(sample.status(),zone,CityRoom.State.UNCHECKED);
            return room?checkRoom(level,p,result):result;
        }
        Site checkRoom(ServerLevel level,BlockPos p,Site site){
            // No flood fill for ordinary dark-floor spawns. Never cache living
            // claims: a light, door, bed, cage or mob may change within a tick.
            if(site.zone.urban()&&level.getBrightness(LightLayer.BLOCK,p)>=CityRoom.MIN_LIGHT){
                roomScans++;
                var state=CityRoom.scan(p.getX(),p.getZ(),new CityBlocks(level,p)).state();
                return new Site(site.status,site.zone,state);
            }
            return site;
        }
        private record Census(CityPressure.Window window,Stock stock,int separated){
            Load load(Source source){return new Load(window.traffic(),separated,window.across(source));}
        }
        private Census census(ServerLevel level,Point at,Point cage,boolean detailed) {
            var floors=farm.separateFloors()?new CityFloors(new CityBlocks(level,pos(at))::deck):null;
            var live=new CityPressure.Live<Mob>(at,floors);
            var box=new AABB(pos(at)).inflate(CityPressure.DISTRICT,CityPressure.DISTRICT_Y,CityPressure.DISTRICT);
            populationScans++;
            int limit=CityPressure.scanLimit(rules,detailed);
            var nearby=new ArrayList<Mob>();
            // Only count qualifying feet inside the cylinder toward the cutoff.
            // Wide bounding boxes at corners and other floors must not stop the scan.
            level.getEntities(net.minecraft.world.level.entity.EntityTypeTest.forClass(Mob.class),box,
                    e->e.isAlive()&&hostile(e)&&at.district(point(e.blockPosition())),nearby,limit);
            if(nearby.size()>=limit)capped++;
            visited+=nearby.size();
            for(var m:nearby)live.add(m,point(m.blockPosition()),unit(m,mark(m)));
            var window=pressure.window(now(level),live,cage);
            if(floors!=null)deckReads+=floors.reads();
            return new Census(window,live.stock(),live.separated());
        }
        Preview preview(ServerLevel level,BlockPos at){
            var site=site(level,at,true);
            var band=site.band();var here=point(at);
            var nearby=site.zone.urban()?census(level,here,null,true):null;
            var forecast=new EnumMap<Source,Reason>(Source.class);
            Count natural=Count.EMPTY;
            var load=nearby==null?Load.EMPTY:nearby.load(Source.NATURAL);
            for(var source:Source.values())if(source.managed()){
                var counts=nearby==null?Count.EMPTY:nearby.window.forSource(source);
                if(source==Source.NATURAL)natural=counts;
                var base=decide(rules,band,source,false,counts);
                forecast.put(source,CityFarm.gate(rules.mode(),base,source,farm,null,load.cages()).reason());
            }
            return new Preview(here,site.status,site.zone,site.room,band,rules.local(band),natural,
                    nearby==null?Stock.EMPTY:nearby.stock,forecast,load);
        }
        boolean watching(ServerLevel level,BlockPos p){
            long tick=now(level);
            return windows.active(tick)&&windows.watching(tick,point(p));
        }
        void stage(ServerLevel level,Mob mob,String raw,Stage stage,Point cage) {
            var p=mob.blockPosition();
            if(!watching(level,p))return;
            var site=site(level,p,false);
            var key=new Key(stage,site.status,site.zone,id(mob),mark(mob),raw,Source.of(raw),
                    null,null,null,false,false,false,false,cage,CityNight.night(level.getDayTime()));
            var here=point(p);
            for(var w:windows.all())if(w.accepts(now(level),here))w.record(key,null);
        }
        Check evaluate(ServerLevel level,Mob mob,String raw,BlockPos p,boolean exempt,Check preceding,Point cage,Site known){
            var here=point(p);
            var source=Source.of(raw);
            var site=preceding!=null?preceding.site:known!=null?checkRoom(level,p,known):site(level,p,!exempt);
            Band band=site.band();
            if(band==Band.OUTSIDE&&!watching(level,p))return null;
            var marker="APOTH_NATURAL".equals(raw)?Mark.APOTH_BOSS:mark(mob);
            var candidate=unit(mob,marker);
            Count counts=Count.EMPTY;
            Stock stock=Stock.EMPTY;
            Load load=Load.EMPTY;
            if(!exempt&&band!=Band.OUTSIDE&&band!=Band.SHELTER){
                if(preceding==null){
                    var nearby=census(level,here,cage,windows.watching(now(level),here));
                    counts=nearby.window.forSource(source);
                    stock=nearby.stock;
                    load=nearby.load(source);
                }else{
                    // Same root position and invocation. No live query is reused across add calls.
                    reused++;
                    counts=CityPressure.afterCompanion(preceding.counts);
                    stock=preceding.stock.include(preceding.unit,true);
                    load=preceding.load;
                }
            }
            boolean foreign=source==Source.NATURAL&&level.dimension().equals(net.minecraft.world.level.Level.OVERWORLD)
                    &&!id(mob).startsWith("minecraft:");
            var base=decide(rules,band,source,exempt,counts);
            var limited=CityFarm.gate(rules.mode(),base,source,farm,cage,load.cages());
            var verdict=check(rules.mode(),limited,formation,stock,candidate,foreign);
            return new Check(site,here,candidate,marker,counts,stock,exempt,verdict,cage,load);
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
            var first=evaluate(level,root,raw,p,false,null,null,null);
            if(first==null)return true;
            if(first.verdict.deny()){
                log(level,root,raw,null,first);
                return false;
            }
            if(rider!=null){
                var second=evaluate(level,rider,"APOTH_NATURAL",p,false,first,null,null);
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
        void join(ServerLevel level,Mob mob,String raw,Point cage,EntityJoinLevelEvent event) {
            var result=approved.remove(mob);
            if(event.isCanceled()||result==null||!("APOTH_NATURAL".equals(raw)||"APOTH_MOUNT".equals(raw))){
                boolean exempt=event.isCanceled()||!Source.of(raw).managed()||excluded(mob,Source.of(raw));
                boolean watched=watching(level,mob.blockPosition());
                if(exempt&&!watched)return;
                // An active window still receives the full ordered reason. Without
                // a window, avoid room traversal and scanning all neighbouring mobs
                // when the rolling window alone proves rejection in an active city.
                Site known=null;
                if(!watched){
                    known=site(level,mob.blockPosition(),false);
                    if(!known.zone.urban())return;
                    if(pressure.saturated(now(level),point(mob.blockPosition()),Source.of(raw),cage,rules,farm)){
                        quickStops++;
                        event.setCanceled(true);
                        return;
                    }
                }
                result=evaluate(level,mob,raw,mob.blockPosition(),exempt,null,cage,known);
            }
            if(result==null)return;
            if(result.verdict.deny())event.setCanceled(true);
            else if(!result.exempt&&result.verdict.band()!=Band.OUTSIDE){
                pressure.reserve(now(level),mob,result.point,Source.of(raw),result.unit,result.cage);
                if(result.mark==Mark.APOTH_MINIBOSS)supporting.add(mob);
            }
            log(level,mob,raw,event,result);
        }
        private void log(ServerLevel level,Mob mob,String raw,EntityJoinLevelEvent event,Check result){
            if(!windows.watching(now(level),result.point))return;
            boolean preflight=event==null;
            var v=result.verdict;
            boolean tagged=Source.of(raw)==Source.CAGE&&mob.getType()==EntityType.ZOMBIE&&mob.getTags().contains("L12C");
            UUID shared=!preflight&&!result.exempt&&v.band()!=Band.OUTSIDE
                    ?windows.overlap(now(level),result.point):null;
            var evidence=new Evidence(now(level),result.point,result.site.room,result.counts,result.stock,result.exempt,
                    result.load,tagged?UUID.randomUUID():null);
            for(var w:windows.all()){
                if(!w.accepts(now(level),result.point))continue;
                var key=new Key(preflight?Stage.BOSS_REJECTED:Stage.JOIN,result.site.status,result.site.zone,id(mob),
                        result.mark,raw==null?"UNVERIFIED":raw,Source.of(raw),result.unit.role(),v.band(),v.reason(),
                        !preflight&&event.isCanceled()&&!v.deny(),v.deny(),v.wouldDeny(),tagged&&w.center.equals(result.point),result.cage,CityNight.night(level.getDayTime()));
                var row=w.record(key,evidence,shared);
                if(!preflight&&row!=null)arrivals.add(new Arrival(mob,event,row));
            }
        }
        void finish(ServerLevel level) {
            origins.clear();
            supporting.clear();
            approved.clear();
            for(var a:arrivals)a.tally.finish(level.getEntity(a.mob.getUUID())==a.mob,a.event.isCanceled(),pressure.departed(a.mob));
            pressure.settle(now(level),m->level.getEntity(m.getUUID())==m);
            arrivals.clear();
            if(windows.active(now(level)))for(var w:windows.all())if(w.due(now(level))){
                try{w.frame(frame(level,w.center));}
                catch(RuntimeException|LinkageError e){warn(e);}
            }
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

    // Read the exact owner provided by Forge, never search the world for a nearby cage.
    private static Point cage(ServerLevel level,BaseSpawner logic){
        if(logic!=null&&logic.getSpawnerBlockEntity() instanceof SpawnerBlockEntity tile
                &&!tile.isRemoved()&&tile.getLevel()==level&&tile.getSpawner()==logic)return point(tile.getBlockPos());
        return null;
    }
    private void tag(MobSpawnEvent event,MobSpawnType type,Stage stage,boolean denied,BaseSpawner logic) {
        var access=event.getLevel();
        // Apotheosis light overrides pass a LyingLevel, never use its light
        // for the actual room. Do not treat worldgen regions as live worlds.
        if(!(access instanceof ServerLevel)&&!(type==MobSpawnType.SPAWNER&&access.getClass().getName()
                .equals("dev.shadowsoffire.apotheosis.spawn.spawner.LyingLevel")))return;
        var level=access.getLevel();
        if(!level.getServer().isSameThread()||event.getEntity().level()!=level||!hostile(event.getEntity()))return;
        var s=session(level);
        if(s==null||s.rules.mode()==Mode.OFF)return;
        Point origin=null;
        if(type==MobSpawnType.SPAWNER&&logic!=null){
            try{origin=cage(level,logic);}
            catch(RuntimeException|LinkageError e){s.warn(e);}
        }
        s.origins.mark(now(level),event.getEntity(),type.name(),denied,origin);
        try {s.stage(level,event.getEntity(),type.name(),stage,origin);}
        catch(RuntimeException|LinkageError e){s.warn(e);}
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public void position(MobSpawnEvent.PositionCheck event) {
        boolean denied=event.getResult()==net.minecraftforge.eventbus.api.Event.Result.DENY;
        tag(event,event.getSpawnType(),denied?Stage.POSITION_DENIED:Stage.POSITION,denied,event.getSpawner());
    }
    @SubscribeEvent(priority=EventPriority.LOWEST,receiveCanceled=true)
    public void initialize(MobSpawnEvent.FinalizeSpawn event) {
        // Cancelling finalizeSpawn alone only skips vanilla setup. Forge's
        // spawnCancelled flag is separate; miniboss replacements may skip setup.
        boolean stop=event.getEntity().isSpawnCancelled();
        tag(event,event.getSpawnType(),stop?Stage.SPAWN_STOPPED:Stage.FINALIZE,stop,event.getSpawner());
    }
    // Delayed miniboss conversion creates its support at LOWEST. Reject the
    // parent first so a denied parent cannot leave its entourage behind.
    @SubscribeEvent(priority=EventPriority.LOW,receiveCanceled=true)
    public void joining(EntityJoinLevelEvent event) {
        if(!(event.getLevel() instanceof ServerLevel level)||!level.getServer().isSameThread()
                ||!(event.getEntity() instanceof Mob mob)||!hostile(mob))return;
        var s=session(level);
        if(s==null||s.rules.mode()==Mode.OFF)return;
        var proof=s.origins.consume(now(level),mob,event.loadedFromDisk());
        if(event.loadedFromDisk()||mob.level()!=level||mob.isAddedToWorld())return;
        try {s.join(level,mob,proof==null?null:proof.type(),proof==null?null:proof.cage(),event);}
        catch(RuntimeException|LinkageError e){s.warn(e);}
    }
    @SubscribeEvent public void leaving(EntityLeaveLevelEvent event) {
        if(event.getLevel() instanceof ServerLevel level&&level.getServer().isSameThread()&&event.getEntity() instanceof Mob mob){
            var s=sessions.get(level);
            if(s!=null)s.pressure.leave(mob);
        }
    }
    @SubscribeEvent public void end(TickEvent.ServerTickEvent event) {
        if(event.phase!=TickEvent.Phase.END)return;
        boolean active=false;
        for(var e:sessions.entrySet()){
            if(e.getKey().getServer()==event.getServer())e.getValue().finish(e.getKey());
            if(e.getValue().windows.active(now(e.getKey())))active=true;
        }
        observing=active;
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
    @SubscribeEvent public void stopped(ServerStoppedEvent event) {sessions.clear();observing=false;}

    Policy formation(ServerLevel level){return session(level).formation;}
    Rules settings(ServerLevel level){return session(level).rules;}
    String workload(ServerLevel level){
        var s=session(level);
        return s==null||s.rules.mode()==Mode.OFF?"此维度未启用城市限额。":s.workload();
    }
    Preview begin(ServerLevel level,BlockPos p,UUID owner) {
        var s=session(level);
        if(s==null||s.rules.mode()==Mode.OFF)return null;
        var initial=s.preview(level,p);
        if(!s.windows.begin(owner,now(level),new CityTrace(dimension(level),now(level),s.rules,s.formation,s.farm,initial)))
            throw new CityWindows.Full();
        observing=true;
        return initial;
    }
    Report report(ServerLevel level,UUID owner) {
        var s=session(level);
        var w=s==null?null:s.windows.get(owner);
        return w==null?null:w.report(now(level),s.preview(level,pos(w.center)));
    }
    Preview preview(ServerLevel level,BlockPos p) {
        var s=session(level);
        return s==null?null:s.preview(level,p);
    }
}
