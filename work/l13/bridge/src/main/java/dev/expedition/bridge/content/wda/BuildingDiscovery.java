package dev.expedition.bridge.content.wda;

import com.google.gson.JsonObject;
import dev.expedition.bridge.content.wda.ExteriorLedger.*;
import dev.expedition.bridge.domain.ExteriorStructure;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import java.util.*;

/** One bounded experiment in one dimension. No chunk, entity or inventory references. */
final class BuildingDiscovery {
    static final int MAX_CHUNKS=4096,MAX_SITES=2048,MAX_PER_CHUNK=256;
    private static final int[] WAIT={6,20,40,80,160,240,300,300};
    enum Reason { WAITING, CHANGED, UNSUPPORTED, CONFLICT, LIMIT, ERROR }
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
    private final Map<Long,List<Stamp>> footprint=new HashMap<>();
    private final Set<String> seen=new HashSet<>(),pending=new HashSet<>();
    private final Queue<Task> queue=new PriorityQueue<>(Comparator.comparingLong(Task::at)
            .thenComparing(t->t.stamp.site.key()));
    final String host,id,filter;
    final Mode mode;
    private boolean running=true;
    private String stopped="";
    private int chunks,sites,abandoned,rejectedChunks,attempts,retries,expired,registered,groups;
    private final Map<Delay,Integer> waits=new EnumMap<>(Delay.class);
    private final Map<Reason,Integer> denied=new EnumMap<>(Reason.class);

    BuildingDiscovery(String host,Mode mode){this(host,mode,"all");}
    BuildingDiscovery(String host,Mode mode,String filter){
        if(!ExteriorStructure.discoveryFamily(filter))throw new IllegalArgumentException("未知建筑类别，请查自动登记清单");
        this.filter=filter;
        this.host=host;this.mode=mode;
        this.id=UUID.randomUUID().toString().replace("-","").substring(0,16);
    }
    boolean running(){return running;}
    private void stop(String why){
        running=false;stopped=why;
        footprint.clear();seen.clear();queue.clear();pending.clear();
    }
    void end(String why){if(running){abandoned=pending.size();stop(why);}}
    void rejectChunk(){rejectedChunks++;}
    boolean canCapture(){return running && chunks<MAX_CHUNKS && sites<MAX_SITES;}
    void capture(long chunk,List<Stamp> stamps,long now){
        if(!running)return;
        if(!filter.equals("all"))stamps=stamps.stream().filter(s->s.family().equals(filter)).toList();
        if(!canCapture() || stamps.size()>MAX_PER_CHUNK || stamps.size()+sites>MAX_SITES
                || footprint.containsKey(chunk)){rejectChunk();return;}
        var keys=new HashSet<String>();
        for(var stamp:stamps){
            var s=stamp.site;
            if(stamp.chunk()!=chunk || !host.equals(s.host()) || s.rule()==null || stamp.family().isEmpty()
                    || !keys.add(s.key()) || seen.contains(s.key())){
                rejectChunk();return;
            }
        }
        chunks++;sites+=stamps.size();
        footprint.put(chunk,List.copyOf(stamps));
        for(var stamp:stamps){
            seen.add(stamp.site.key());pending.add(stamp.site.key());
            queue.add(new Task(stamp,0,now+WAIT[0]));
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
        if(!running)return;
        while(!queue.isEmpty() && queue.peek().at<=now){
            var task=queue.remove();
            if(!pending.contains(task.stamp.site.key()))continue;
            attempts++;
            try{
                var confirmed=action.enroll(task.stamp);
                for(var stamp:confirmed)pending.remove(stamp.site.key());
                groups++;registered+=confirmed.size();
            }catch(Reject fail){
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
            return; // at most one physical probe per end tick, including retries
        }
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
        return out;
    }
    String summary(){
        return host+" "+mode+" "+filter+" "+(running?"观测中":"已停止 "+stopped)+"，新区块 "+chunks+"，候选 "+sites
            +"，已登记 "+groups+" 组 "+registered+" 箱，排队 "+pending.size()+"，超时 "+expired
            +"，等待原因 "+waits+"，跳过区块 "+rejectedChunks+"，拒绝 "+denied+"。已签发预算独立保留。";
    }
}
