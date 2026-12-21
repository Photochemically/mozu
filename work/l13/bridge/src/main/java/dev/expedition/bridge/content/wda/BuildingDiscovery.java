package dev.expedition.bridge.content.wda;

import com.google.gson.JsonObject;
import dev.expedition.bridge.content.wda.ExteriorLedger.*;
import dev.expedition.bridge.domain.ExteriorStructure;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.world.level.ChunkPos;
import java.util.*;

/** One bounded experiment in one dimension. No chunk, entity or inventory references. */
final class BuildingDiscovery {
    static final int MAX_CHUNKS=4096,MAX_SITES=2048,MAX_PER_CHUNK=256;
    private static final int[] WAIT={6,20,40,80,160,240,300,300};
    enum Reason { WAITING, CHANGED, UNSUPPORTED, CONFLICT, LIMIT, ERROR }
    // These sources do not use ordinary container settlement. Count the native roots only.
    enum NativeSource {
        PYRAMID("desert"), WELL(""), OCEAN_COLD("ocean"), OCEAN_WARM("ocean"),
        TRAIL_COMMON(""), TRAIL_RARE(""), TEMPLE("jungle");
        final String family;
        NativeSource(String family){this.family=family;}
        boolean accepts(String host,String filter){
            return "minecraft:overworld".equals(host) && ("all".equals(filter) || family.equals(filter));
        }
        static NativeSource of(String type,String table){
            if("minecraft:dispenser".equals(type) && "minecraft:chests/jungle_temple_dispenser".equals(table))return TEMPLE;
            if(!"minecraft:brushable_block".equals(type))return null;
            return switch(table){
                case "minecraft:archaeology/desert_pyramid" -> PYRAMID;
                case "minecraft:archaeology/desert_well" -> WELL;
                case "minecraft:archaeology/ocean_ruin_cold" -> OCEAN_COLD;
                case "minecraft:archaeology/ocean_ruin_warm" -> OCEAN_WARM;
                case "minecraft:archaeology/trail_ruins_common" -> TRAIL_COMMON;
                case "minecraft:archaeology/trail_ruins_rare" -> TRAIL_RARE;
                default -> null;
            };
        }
    }
    private final EnumMap<NativeSource,Integer> observed=new EnumMap<>(NativeSource.class);
    enum Delay { NO_EVIDENCE, UNLOADED, NOT_READY }
    static final class Reject extends IllegalStateException {
        final Reason reason;
        final Delay delay;
        Reject(Reason reason,String message){super(message);this.reason=reason;this.delay=Delay.NOT_READY;}
        Reject(Delay delay,String message){super(message);this.reason=Reason.WAITING;this.delay=delay;}
    }
    record Stamp(Site site,long position) {
        long chunk(){return ChunkPos.asLong(BlockPos.getX(position)>>4,BlockPos.getZ(position)>>4);}
        String family(){
            if(RoomOrigin.ROOT.equals(site.table()))return "room";
            var vanilla=ExteriorStructure.vanilla(site.table());
            if(vanilla!=null)return vanilla.family();
            var rule=site.rule();
            if(rule!=null && Set.of("rail","city").contains(rule.profile()))return rule.profile();
            return "";
        }
    }
    private record Task(Stamp stamp,int attempt,long at){}
    private record Waiting(Task task,long missing){}
    private final Map<Long,Map<String,Task>> parked=new HashMap<>();
    void reloaded(long key){
        detached.invalidate(key);
        var waiting=parked.remove(key);
        if(waiting!=null){queue.addAll(waiting.values());dirty.run();}
    }
    int parkedCount(){return parked.values().stream().mapToInt(Map::size).sum();}
    private final Map<String,Waiting> deferred=new HashMap<>();
    private int deferredTotal;
    private static final class NeedCoverage extends RuntimeException {
        final long chunk;
        NeedCoverage(long chunk){super(null,null,false,false);this.chunk=chunk;}
    }
    private final Map<Long,List<Stamp>> footprint=new HashMap<>();
    private final Set<String> seen=new HashSet<>(),pending=new HashSet<>();
    private final Queue<Task> queue=new PriorityQueue<>(Comparator.comparingLong(Task::at)
            .thenComparing(t->t.stamp.site.key()));
    final String host,id,filter;
    final Mode mode;
    private boolean running=true;
    private boolean paused;
    // Transient boundary. Reattaching machine slots must not invalidate an
    // unspent first fill saved in the same checkpoint.
    private int resumedAt=-1;
    boolean initialFillAtResume(int through){
        return observing()&&through==resumedAt&&rewards.receipts.onlyRecoverySince(through);
    }
    boolean balanced;
    int scale;
    // Older experiments have no proof of the identity of individual signed groups.
    // Retain their weaker count check, never fabricate retrospective witnesses.
    final LiquidJournal liquids=new LiquidJournal();
    boolean witnessed;
    private record Pin(UUID token,String group,int floor,int order,boolean detached,ListTag decisions) {}
    private final Map<String,Pin> pins=new TreeMap<>();
    private static Pin pin(Entry e){
        var decisions=new ListTag();
        e.supplements.forEach((key,q)->{
            var proof=q.save(key);
            // Preserve exactly the state a restart can recover. Never infer delivery
            // from WRITING, even if the paired observation was saved afterwards.
            proof.put("Result",OpeningGrant.load(e.deliveries.get(key).save()).save());
            decisions.add(proof);
        });
        return new Pin(e.ticket,e.pool.id,e.floor,e.pool.entries.indexOf(e),e.detached,decisions);
    }
    void decision(Entry e){
        if(!running)return;
        var old=pins.get(e.site.key());
        if(!balanced || !e.balanced || old==null || !old.token.equals(e.ticket))
            throw new IllegalStateException("未签发的追加补给");
        pins.put(e.site.key(),pin(e));dirty.run();
    }
    void signed(Pool pool){
        if(!witnessed)return;
        var next=new TreeMap<String,Pin>();
        for(var e:pool.entries){
            String key=e.site.key();
            if(!id.equals(e.discovery) || !pending.contains(key) || mode!=e.mode || e.balanced!=balanced || e.scale!=scale
                    || pins.containsKey(key) || next.put(key,pin(e))!=null)
                throw new IllegalStateException("本批签发凭证不匹配");
        }
        pins.putAll(next);dirty.run();
    }
    private ListTag savePins(){
        var list=new ListTag();
        pins.forEach((key,p)->{
            var n=new CompoundTag();n.putString("Key",key);n.putUUID("Token",p.token);
            n.putString("Group",p.group);n.putInt("Floor",p.floor);n.putInt("Order",p.order);
            n.putBoolean("Detached",p.detached);
            if(!p.decisions.isEmpty())n.put("Decisions",p.decisions.copy());
            list.add(n);
        });
        return list;
    }
    private void readPins(ListTag list){
        witnessed=true;
        check(list.size()==registered && list.size()<=256);
        var tokens=new HashSet<UUID>();var groupsSeen=new HashMap<String,Set<Integer>>();
        for(var raw:list){
            var n=(CompoundTag)raw;
            var p=new Pin(n.getUUID("Token"),n.getString("Group"),n.getInt("Floor"),n.getInt("Order"),n.getBoolean("Detached"),
                    n.getList("Decisions",Tag.TAG_COMPOUND).copy());
            check(p.decisions.size()<=OpeningGrant.MAX && (p.decisions.isEmpty() || balanced));
            String key=n.getString("Key");
            check(!p.group.isEmpty() && p.group.length()<=240 && p.order>=0 && p.order<256 && Math.abs((long)p.floor)<=128
                    && seen.contains(key) && !pending.contains(key) && tokens.add(p.token)
                    && groupsSeen.computeIfAbsent(p.group,k->new HashSet<>()).add(p.order) && pins.put(key,p)==null);
        }
        check(groupsSeen.size()==groups);
        for(var orders:groupsSeen.values())check(Collections.max(orders)==orders.size()-1);
    }
    private int resumes,slices;
    private BuildingPass pass;
    private Task active;
    private Runnable dirty=()->{};
    void onChange(Runnable action){dirty=Objects.requireNonNull(action);}
    boolean paused(){return paused;}
    int epoch(){return resumes;}
    boolean observing(){return running && !paused;}
    void pause(){
        if(!observing())throw new IllegalStateException("没有可暂停的观测");
        if(active!=null)queue.add(active);
        parked.values().forEach(list->queue.addAll(list.values()));parked.clear();
        active=null;pass=null;paused=true;transfers.clear();sensors.clear();freight.pause();detached.clear();dirty.run();
    }
    // A dimension's SavedData files are not an atomic pair. Do not repair an older or
    // partially written account by replaying the observation against surviving boxes.
    void reconcile(ExteriorLedger ledger){
        var originals=new HashSet<Site>();
        for(var list:footprint.values())for(var stamp:list)originals.add(stamp.site);
        int signed=0;var ids=new HashSet<String>();
        if(ledger!=null)for(var e:ledger.entries())if(id.equals(e.discovery)){
            if(e.balanced!=balanced || e.scale!=scale)throw new IllegalStateException("预算模式不一致");
            for(var q:e.supplements.values())q.reconcile(rewards.receipts);
            if(e.mode!=mode || e.pool==null || pending.contains(e.site.key()) || !originals.remove(e.site))
                throw new IllegalStateException("观测与已签发箱位不一致，保留原账，拒绝续办");
            if(witnessed && !pin(e).equals(pins.get(e.site.key())))
                throw new IllegalStateException("逐箱凭证、楼层、分组或个人补给记录已变化，保留原账，拒绝续办");
            signed++;ids.add(e.pool.id);
        }
        if(signed!=registered || ids.size()!=groups)
            throw new IllegalStateException("签发数量与本批账本不一致，可能已撤组，请先核对快照");
    }
    void resume(){
        if(!running || !paused)throw new IllegalStateException("没有可续办的观测");
        resumes=Math.incrementExact(resumes);resumedAt=rewards.receipts.size();freight.stop();paused=false;dirty.run();
    }
    BuildingPass pass(){
        if(active==null)throw new IllegalStateException("不在分批核对中");
        if(pass==null)pass=new BuildingPass();
        return pass;
    }
    List<Stamp> expected(long chunk,String family){
        var all=footprint.get(chunk);
        if(all==null)throw new Reject(Delay.NO_EVIDENCE,"缺少本轮生成证据");
        return all.stream().filter(s->family.equals(s.family())).toList();
    }
    final SideRewards rewards;
    final NativeTransfers transfers=new NativeTransfers();
    final GroundSensors sensors=new GroundSensors();
    final Freight freight=new Freight();
    void rewardChanged(){dirty.run();}
    final DetachedSites detached=new DetachedSites();
    void unloading(net.minecraft.world.level.chunk.LevelChunk c,net.minecraft.server.level.ServerLevel level){
        var stamps=footprint.get(c.getPos().toLong());
        if(stamps!=null)detached.unload(c,level,this,stamps.stream().filter(s->pending.contains(s.site.key())
                && !s.site.kind().equals("cart") && !s.family().equals("room") && !s.family().equals("rail")).toList());
    }
    private String stopped="";
    private int chunks,sites,abandoned,rejectedChunks,attempts,retries,expired,registered,groups;
    private final Map<Delay,Integer> waits=new EnumMap<>(Delay.class);
    private final Map<Reason,Integer> denied=new EnumMap<>(Reason.class);

    BuildingDiscovery(String host,Mode mode){this(host,mode,"all");}
    BuildingDiscovery(String host,Mode mode,String filter){
        this(host,mode,filter,UUID.randomUUID().toString().replace("-","").substring(0,16));
    }
    private BuildingDiscovery(String host,Mode mode,String filter,String id){
        if(!Cargo.vanilla(host) || !ExteriorStructure.discoveryFamily(filter) || !id.matches("[0-9a-f]{16}"))
            throw new IllegalArgumentException("Invalid discovery identity");
        this.filter=filter;
        this.rewards=new SideRewards(host);
        this.host=host;this.mode=mode;
        this.id=id;
    }
    boolean running(){return running;}
    private void stop(String why){
        running=false;stopped=why;paused=false;pass=null;active=null;dirty.run();
        parked.clear();transfers.clear();sensors.clear();freight.stop();detached.clear();footprint.clear();seen.clear();queue.clear();pending.clear();deferred.clear();
    }
    void end(String why){if(running){abandoned=pending.size();stop(why);}}
    void rejectChunk(){rejectedChunks++;dirty.run();}
    boolean canCapture(){return observing() && chunks<MAX_CHUNKS && sites<MAX_SITES;}
    void capture(long chunk,List<Stamp> stamps,long now){capture(chunk,stamps,now,List.of());}
    void capture(long chunk,List<Stamp> stamps,long now,List<NativeSource> nativeSources){
        if(!observing())return;
        if(!filter.equals("all"))stamps=stamps.stream().filter(s->s.family().equals(filter)).toList();
        if(!canCapture() || nativeSources.size()>2048 || stamps.size()>MAX_PER_CHUNK || stamps.size()+sites>MAX_SITES
                || footprint.containsKey(chunk)){rejectChunk();return;}
        var keys=new HashSet<String>();
        for(var stamp:stamps){
            var s=stamp.site;
            if(stamp.chunk()!=chunk || !host.equals(s.host()) || s.rule()==null || stamp.family().isEmpty()
                    || !keys.add(s.key()) || seen.contains(s.key())){
                rejectChunk();return;
            }
        }
        chunks++;sites+=stamps.size();dirty.run();
        for(var origin:nativeSources)if(origin.accepts(host,filter))observed.merge(origin,1,Integer::sum);
        footprint.put(chunk,List.copyOf(stamps));
        // Park on one missing coordinate only. Arrival restarts the membership check,
        // not the retry budget. No chunk loading and no polling while away.
        if(!deferred.isEmpty())deferred.values().removeIf(w->{
            if(w.missing!=chunk)return false;
            queue.add(new Task(w.task.stamp,w.task.attempt,now+WAIT[0]));
            return true;
        });
        for(var stamp:stamps){
            seen.add(stamp.site.key());pending.add(stamp.site.key());
            queue.add(new Task(stamp,0,now+WAIT[0]));
        }
    }
    void requireCoverage(List<Long> coords){
        for(long key:coords)if(!footprint.containsKey(key)){
            if(coords.size()>BuildingPass.SLICE && active!=null)throw new NeedCoverage(key);
            throw new Reject(Delay.NO_EVIDENCE,"尚无完整生成记录");
        }
    }
    void requireChunk(int x,int z){
        if(!footprint.containsKey(ChunkPos.asLong(x,z)))
            throw new Reject(Delay.NO_EVIDENCE,"尚无本轮新生成区块的完整证据");
    }
    void checkChunk(int x,int z,String family,List<Stamp> current){
        requireChunk(x,z);
        var expected=new HashSet<Stamp>();
        for(var s:footprint.get(ChunkPos.asLong(x,z)))if(family.equals(s.family()))expected.add(s);
        for(var s:current)if(family.equals(s.family()) && !expected.remove(s))
            throw new Reject(Reason.CHANGED,"箱位、表、载体或种子不匹配");
        if(!expected.isEmpty())throw new Reject(Reason.CHANGED,"原始箱位已消耗、移走或缺失");
    }
    void requireGroup(Stamp origin,List<Stamp> stamps){
        if(stamps.isEmpty() || !stamps.contains(origin))throw new Reject(Reason.CHANGED,"缺少起始箱");
        var keys=new HashSet<String>();
        for(var s:stamps)if(!keys.add(s.site.key()) || !pending.contains(s.site.key())
                || !footprint.getOrDefault(s.chunk(),List.of()).contains(s))
            throw new Reject(Reason.CHANGED,"存在已处理或无法证实的箱位");
    }
    @FunctionalInterface interface Registrar { List<Stamp> enroll(Stamp stamp) throws ReflectiveOperationException; }
    void tick(long now,Registrar action){
        if(!observing())return;
        while(active!=null || !queue.isEmpty() && queue.peek().at<=now){
            var task=active==null?queue.remove():active;
            if(!pending.contains(task.stamp.site.key()))continue;
            if(detached.contains(task.stamp)){
                // A live member drives registration. Keep the remote member eligible without
                // attempting a lookup or spending an unloaded retry on its behalf.
                parked.computeIfAbsent(task.stamp.chunk(),k->new HashMap<>()).put(task.stamp.site.key(),task);
                active=null;pass=null;dirty.run();return;
            }
            active=task;
            dirty.run();
            attempts++;
            try{
                var confirmed=action.enroll(task.stamp);
                for(var stamp:confirmed){
                    pending.remove(stamp.site.key());deferred.remove(stamp.site.key());
                    var away=parked.get(stamp.chunk());
                    if(away!=null){
                        away.remove(stamp.site.key());
                        if(away.isEmpty())parked.remove(stamp.chunk());
                    }
                }
                groups++;registered+=confirmed.size();
            }catch(NeedCoverage missing){
                attempts--;deferredTotal++;
                deferred.put(task.stamp.site.key(),new Waiting(task,missing.chunk));
                active=null;pass=null;return;
            }catch(BuildingPass.More next){
                attempts--;slices++;return;
            }catch(Reject fail){
                active=null;pass=null;
                if(!running){attempts--;return;}
                if(fail.reason==Reason.WAITING){
                    waits.merge(fail.delay,1,Integer::sum);
                    int attempt=task.attempt+1;
                    if(attempt<WAIT.length){
                        queue.add(new Task(task.stamp,attempt,now+WAIT[attempt]));retries++;return;
                    }
                    expired++;
                }else denied.merge(fail.reason,1,Integer::sum);
                pending.remove(task.stamp.site.key());
            }catch(IllegalArgumentException | IllegalStateException fail){
                pending.remove(task.stamp.site.key());denied.merge(Reason.UNSUPPORTED,1,Integer::sum);
            }catch(ReflectiveOperationException | RuntimeException | LinkageError fail){
                pending.remove(task.stamp.site.key());denied.merge(Reason.ERROR,1,Integer::sum);
            }
            active=null;pass=null;
            return; // one bounded slice or one completed probe per end tick
        }
    }
    // An unfinished pass is always replayed from the first chunk. Previously inspected
    // entities and positions can change while the level is not ticking.
    CompoundTag checkpoint(){
        if(!running)throw new IllegalStateException("Completed discovery");
        var out=new CompoundTag();
        out.putString("Host",host);out.putString("Mode",mode.name());out.putString("Filter",filter);out.putString("Run",id);
        var rows=new ListTag();
        var tasks=new HashMap<String,Task>();
        for(var t:queue)if(pending.contains(t.stamp.site.key()))tasks.put(t.stamp.site.key(),t);
        if(active!=null)tasks.put(active.stamp.site.key(),active);
        parked.values().forEach(tasks::putAll);
        deferred.forEach((key,w)->tasks.put(key,w.task));
        if(!tasks.keySet().equals(pending))throw new IllegalStateException("Lost discovery task");
        var empty=new ArrayList<Long>();
        for(var e:new TreeMap<>(footprint).entrySet()){
            if(e.getValue().isEmpty()){empty.add(e.getKey());continue;}
            for(var s:e.getValue()){
                var n=new CompoundTag();var a=s.site;
                n.putLong("Pos",s.position);n.putString("Kind",a.kind());n.putString("Table",a.table());n.putLong("Seed",a.seed());
                if(a.kind().equals("cart"))n.putString("Vehicle",a.key().substring(2));
                var task=tasks.get(a.key());
                if(task!=null){n.putInt("Attempt",task.attempt);n.putLong("Next",task.at);}
                var waiting=deferred.get(a.key());
                if(waiting!=null)n.putLong("Missing",waiting.missing);
                rows.add(n);
            }
        }
        if(witnessed)out.put("Pins",savePins());
        if(balanced)out.putBoolean("Balanced",true);
        if(scale!=0)out.putInt("Scale",scale);
        if(!liquids.empty())out.put("LiquidJournal",liquids.save());
        if(!rewards.empty())out.put("SideRewards",rewards.save());
        observed.forEach((k,v)->out.putInt("Native_"+k.name(),v));
        out.putLongArray("Empty",empty);out.put("Rows",rows);
        out.putInt("Deferrals",deferredTotal);
        out.putIntArray("Totals",new int[]{chunks,sites,rejectedChunks,attempts,retries,expired,registered,groups,pending.size(),resumes,slices});
        for(var d:Delay.values())out.putInt(d.name(),waits.getOrDefault(d,0));
        for(var r:Reason.values())if(r!=Reason.WAITING)out.putInt(r.name(),denied.getOrDefault(r,0));
        return out;
    }
    private static void check(boolean condition){
        if(!condition)throw new IllegalArgumentException("Invalid discovery checkpoint");
    }
    static BuildingDiscovery restore(CompoundTag n){
        var d=new BuildingDiscovery(n.getString("Host"),Mode.valueOf(n.getString("Mode")),n.getString("Filter"),n.getString("Run"));
        var a=n.getIntArray("Totals");
        check(a.length==11 && Arrays.stream(a).allMatch(i->i>=0));
        var rows=n.getList("Rows",Tag.TAG_COMPOUND);
        var empty=n.getLongArray("Empty");
        check(rows.size()==a[1] && rows.size()<=MAX_SITES && empty.length<=MAX_CHUNKS && a[0]<=MAX_CHUNKS);
        Map<Long,List<Stamp>> captured=new HashMap<>();
        for(long key:empty)check(captured.put(key,List.of())==null);
        var tasks=new ArrayList<Task>();
        int ongoing=0;
        for(int i=0;i<rows.size();i++){
            var tag=rows.getCompound(i);
            long pos=tag.getLong("Pos");
            var kind=tag.getString("Kind");
            String key=kind.equals("cart")?"c:"+UUID.fromString(tag.getString("Vehicle")):"b:"+pos;
            var s=new Stamp(new Site(d.host,key,kind,tag.getString("Table"),tag.getLong("Seed")),pos);
            check(s.site.rule()!=null && !s.family().isEmpty() && (d.filter.equals("all") || d.filter.equals(s.family())));
            var list=captured.computeIfAbsent(s.chunk(),k->new ArrayList<>());
            check(list.size()<MAX_PER_CHUNK && d.seen.add(key));
            list.add(s);
            if(tag.contains("Attempt")){
                int attempt=tag.getInt("Attempt");
                check(attempt>=0 && attempt<WAIT.length && tag.getLong("Next")>=0);
                ongoing+=attempt;
                var task=new Task(s,attempt,tag.getLong("Next"));
                if(tag.contains("Missing"))d.deferred.put(key,new Waiting(task,tag.getLong("Missing")));
                else tasks.add(task);
                d.pending.add(key);
            }
        }
        check(captured.size()==a[0] && d.pending.size()==a[8]);
        captured.forEach((k,v)->d.footprint.put(k,List.copyOf(v)));
        d.queue.addAll(tasks);
        d.deferredTotal=n.getInt("Deferrals");
        check(d.deferredTotal>=d.deferred.size() && d.deferredTotal<=(long)a[1]*MAX_CHUNKS);
        for(var w:d.deferred.values())check(!d.footprint.containsKey(w.missing));
        d.chunks=a[0];d.sites=a[1];d.rejectedChunks=a[2];d.attempts=a[3];d.retries=a[4];d.expired=a[5];
        d.registered=a[6];d.groups=a[7];d.resumes=a[9];d.slices=a[10];
        long waits=0,denials=d.expired;
        for(var delay:Delay.values()){
            int v=n.getInt(delay.name());check(v>=0);waits+=v;if(v!=0)d.waits.put(delay,v);
        }
        for(var r:Reason.values())if(r!=Reason.WAITING){
            int v=n.getInt(r.name());check(v>=0);denials+=v;if(v!=0)d.denied.put(r,v);
        }
        check(d.sites==denials+d.registered+d.pending.size() && d.groups<=d.registered && d.registered<=256L*d.groups);
        check(d.attempts==denials+d.groups+d.retries && waits==d.retries+d.expired);
        check(d.retries<=7*d.sites && d.retries>=7*d.expired+ongoing);
        long observed=0;
        for(var source:NativeSource.values()){
            int v=n.getInt("Native_"+source.name());
            if(v==0)continue;
            check(v>0 && source.accepts(d.host,d.filter));observed+=v;d.observed.put(source,v);
        }
        check(observed<=2048L*d.chunks);
        d.balanced=n.getBoolean("Balanced");
        d.scale=n.getInt("Scale");
        check(d.scale==0 || (d.scale==2 || d.scale==3 || d.scale==4) && d.balanced);
        if(n.contains("Pins"))d.readPins(n.getList("Pins",Tag.TAG_COMPOUND));
        check(!d.balanced || d.witnessed && d.mode==Mode.SETTLE && d.filter.equals("all"));
        if(n.contains("LiquidJournal")){
            check(d.witnessed);d.liquids.restore(n.getCompound("LiquidJournal"));
        }
        if(n.contains("SideRewards"))d.rewards.restore(d,n.getCompound("SideRewards"));
        d.paused=true;
        check(d.checkpoint().equals(n));
        return d;
    }
    JsonObject report(){
        var out=new JsonObject();
        out.addProperty("filter",filter);
        out.addProperty("run",id);out.addProperty("host",host);out.addProperty("mode",mode.name());
        out.addProperty("running",running);out.addProperty("stopped",stopped);
        out.addProperty("chunks",chunks);out.addProperty("rejectedChunks",rejectedChunks);
        out.addProperty("sites",sites);out.addProperty("pending",pending.size());
        out.addProperty("attempts",attempts);out.addProperty("retries",retries);
        out.addProperty("expired",expired);out.addProperty("abandoned",abandoned);
        out.addProperty("groups",groups);out.addProperty("registered",registered);
        for(var cause:Delay.values())out.addProperty(cause.name(),waits.getOrDefault(cause,0));
        for(var r:Reason.values())if(r!=Reason.WAITING)out.addProperty(r.name(),denied.getOrDefault(r,0));
        var progress=new JsonObject();
        progress.addProperty("paused",paused);
        if(!parked.isEmpty())progress.addProperty("parked",parkedCount());
        progress.addProperty("resumes",resumes);
        progress.addProperty("deferred",deferred.size());
        progress.addProperty("deferrals",deferredTotal);
        progress.addProperty("slices",slices);
        progress.addProperty("cursor",pass==null?0:pass.cursor());
        progress.addProperty("length",pass==null?0:pass.length());
        var nativeOnly=new JsonObject();
        observed.forEach((k,v)->nativeOnly.addProperty(k.name(),v));
        progress.add("nativeOnly",nativeOnly);
        if(witnessed)out.addProperty("witnessed",true);
        if(balanced){
            out.addProperty("balanced",true);
            if(scale!=0)out.addProperty("scale",scale);
            out.addProperty("decisions",pins.values().stream().mapToInt(p->p.decisions.size()).sum());
        }
        if(!liquids.empty())out.add("liquidJournal",liquids.report());
        if(!rewards.empty())out.add("sideRewards",rewards.report());
        out.add("batch",progress);
        return out;
    }
    String summary(){
        return host+" "+mode+(scale==4?" 首箱预支":scale==3?" 高阶预留":scale==2?" 分级个人补给":balanced?" 旧版个人补给":"")+" "+filter+" "+(paused?"暂停中，需 resume confirm":running?"观测中":"已停止 "+stopped)+"，新区块 "+chunks+"，候选 "+sites
            +"，已登记 "+groups+" 组 "+registered+" 箱，排队 "+pending.size()+"，超时 "+expired
            +"，等箱位回载 "+parkedCount()+"，等新区块 "+deferred.size()+"，续办 "+resumes+"，分段让出 "+slices+(pass==null?"":"，本栋 "+pass.cursor()+"/"+pass.length())
            +"，仅观察 "+observed+"，等待原因 "+waits+"，跳过区块 "+rejectedChunks+"，拒绝 "+denied+"。已签发预算独立保留。";
    }
}
