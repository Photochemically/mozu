package dev.expedition.bridge.content.wda;

import java.util.*;
import com.google.gson.JsonObject;
import net.minecraft.nbt.*;
import dev.expedition.bridge.content.wda.ExteriorLedger.*;

/** Experimental top-up ceiling, in 1/36 point units, scoped to a single discovery and recipient. */
record SharedRewardLimit(UUID player,long window,int evidence,int actor,long earned,int prior,int room,int sequence,int grade,FutureReserve reserve) {
    SharedRewardLimit(UUID player,long window,int evidence,int actor,long earned,int prior,int room,int sequence){
        this(player,window,evidence,actor,earned,prior,room,sequence,0,null);
    }
    // Archive v2 separately from the original flat rule. Never update an issued
    // decision by switching a data pack during play.
    private static final class Scale {
        static final int[] CAPS=load();
        static int[] load(){
            try(var in=Objects.requireNonNull(Scale.class.getResourceAsStream("/b4/supplements-v2.json"))){
                var root=com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(in,
                        java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
                var values=root.getAsJsonArray("byGrade");
                if(root.get("version").getAsInt()!=2 || root.get("windowTicks").getAsInt()!=TICKS
                        || root.get("grace").getAsInt()!=GRACE/36 || root.get("maximum").getAsInt()!=ALLOWANCE/36
                        || values.size()!=5)throw new IllegalArgumentException("Unknown B4 scale");
                int[] out=new int[6];out[0]=ALLOWANCE;
                for(int i=1;i<=5;i++){
                    out[i]=Math.multiplyExact(values.get(i-1).getAsBigDecimal().intValueExact(),36);
                    if(out[i]<=0 || out[i]>ALLOWANCE || i>1&&out[i]<=out[i-1])throw new IllegalArgumentException("Invalid band");
                }
                if(out[5]!=ALLOWANCE)throw new IllegalArgumentException("Invalid top band");
                return out;
            }catch(java.io.IOException ex){throw new java.io.UncheckedIOException(ex);}
        }
    }
    static int ceiling(int grade){
        if(grade<0 || grade>5)throw new IllegalArgumentException("Unsupported supplement grade");
        return grade==0?ALLOWANCE:Scale.CAPS[grade];
    }
    static final int TICKS=12000,ALLOWANCE=24*36,GRACE=12*36;
    private record Bucket(String run,UUID player,long window){}
    static boolean active(BuildingDiscovery d,Entry e){
        return d!=null && d.observing() && d.balanced && d.witnessed && d.mode==Mode.SETTLE
                && e.balanced && e.scale==d.scale && e.mode==d.mode && d.id.equals(e.discovery) && d.host.equals(e.site.host());
    }
    static SharedRewardLimit next(ExteriorLedger l,BuildingDiscovery d,Entry e,UUID player,long now){
        if(!active(d,e) || now<0)
            throw new IllegalStateException("Personal supplement experiment not active");
        int prior=0,seq=0;
        long window=now/TICKS;
        for(var row:l.entries())if(d.id.equals(row.discovery))for(var pair:row.supplements.entrySet()){
            var proof=pair.getValue();
            if(!player.equals(proof.player) || proof.window!=window)continue;
            prior=Math.addExact(prior,row.deliveries.get(pair.getKey()).charged(row.mode));seq++;
        }
        var receipts=d.rewards.receipts;
        long earned=receipts.earned(player,window,receipts.size());
        int grade=e.scale!=0?e.risk.grade():0;
        return new SharedRewardLimit(player,window,receipts.size(),receipts.actor(player),earned,prior,remaining(earned,prior,grade),seq,grade,
                e.scale==3?FutureReserve.measure(e):null);
    }
    int available(){return reserve==null?room:Math.min(room,reserve.available());}
    void reconcile(RewardReceipts receipts){
        if(earned!=receipts.earned(player,window,evidence) || actor!=receipts.actorAt(player,evidence))
            throw new IllegalStateException("补给限额与到账凭据不匹配，拒绝续办");
    }
    static void validate(Collection<Entry> records){
        record Proof(SharedRewardLimit decision,OpeningGrant grant){}
        var buckets=new HashMap<Bucket,List<Proof>>();
        var modes=new HashMap<String,Integer>();
        for(var row:records){
            if(row.scale!=0&&!row.balanced || row.discovery!=null && modes.computeIfAbsent(row.discovery,k->row.scale)!=row.scale)
                throw new IllegalArgumentException("Mixed supplement versions");
            if(!row.balanced){
                if(!row.supplements.isEmpty())throw new IllegalArgumentException("Unexpected supplement");
                continue;
            }
            if(row.discovery==null || row.mode!=Mode.SETTLE || !row.deliveries.keySet().containsAll(row.supplements.keySet()))
                throw new IllegalArgumentException("Orphan supplement");
            for(var g:row.deliveries.values()){
                var q=row.supplements.get(g.offer().key());
                boolean applied=g.offer().to()==OpeningGrant.To.PLAYER && switch(g.state()){
                    case WAITING,DETACHED,STOPPED -> false;
                    default -> true;
                };
                if(applied!=(q!=null))throw new IllegalArgumentException("Missing supplement decision");
                if(q==null)continue;
                if((q.reserve!=null)!=(row.scale==3))throw new IllegalArgumentException("Wrong protection version");
                if(q.reserve!=null)q.reserve.verify(row);
                if(q.grade!=(row.scale!=0?row.risk.grade():0) || g.room()>q.available())throw new IllegalArgumentException("Overdrawn grant");
                buckets.computeIfAbsent(new Bucket(row.discovery,q.player,q.window),k->new ArrayList<>()).add(new Proof(q,g));
            }
        }
        for(var entries:buckets.values()){
            entries.sort(Comparator.comparingInt(p->p.decision.sequence));
            int index=0,min=0,max=0,through=0;long earned=0;
            for(var p:entries){
                var q=p.decision;
                if(q.sequence!=index++ || q.prior<min || q.prior>max || q.evidence<through || q.earned<earned)
                    throw new IllegalArgumentException("Discontinuous personal budget");
                through=q.evidence;earned=q.earned;
                min+=p.grant.charged(Mode.SETTLE);max+=p.grant.room();
            }
        }
    }
    CompoundTag save(String key){
        var n=new CompoundTag();n.putString("Key",key);n.putUUID("Player",player);
        if(grade!=0)n.putInt("Grade",grade);
        if(reserve!=null)n.put("Reserve",reserve.save());
        n.putLong("Window",window);n.putLong("Earned",earned);
        n.putIntArray("Terms",new int[]{evidence,actor,prior,room,sequence});return n;
    }
    static void read(Entry e,CompoundTag row){
        if(!row.contains("Shared",Tag.TAG_LIST))throw new IllegalArgumentException("Bad supplement list");
        var list=(ListTag)row.get("Shared");e.balanced=true;
        if(list.size()>OpeningGrant.MAX)throw new IllegalArgumentException("Too many shared supplements");
        for(var raw:list){
            if(!(raw instanceof CompoundTag n))throw new IllegalArgumentException("Bad shared record");
            int[] t=n.getIntArray("Terms");if(t.length!=5)throw new IllegalArgumentException("Invalid terms");
            var q=new SharedRewardLimit(n.getUUID("Player"),n.getLong("Window"),t[0],t[1],n.getLong("Earned"),t[2],t[3],t[4],n.getInt("Grade"),
                    n.contains("Reserve")?FutureReserve.read(n.getCompound("Reserve")):null);
            String key=n.getString("Key");
            if(e.supplements.put(key,q)!=null || !q.save(key).equals(n))throw new IllegalArgumentException("Duplicate decision");
        }
    }
    JsonObject report(){
        var n=new JsonObject();n.addProperty("window",window);n.addProperty("through",evidence);n.addProperty("actor",actor);
        n.addProperty("earned36",earned);n.addProperty("prior36",prior);n.addProperty("room36",room);
        if(reserve!=null)n.add("reserve",reserve.report());
        n.addProperty("sequence",sequence);return n;
    }
    static int remaining(long earned,int prior){return remaining(earned,prior,0);}
    static int remaining(long earned,int prior,int grade){
        if(earned<0 || prior<0 || prior>ALLOWANCE)throw new IllegalArgumentException("Invalid supplement history");
        int cap=ceiling(grade);
        return earned>=cap+GRACE?0:(int)Math.max(0,cap-prior-Math.max(0,earned-GRACE));
    }
    SharedRewardLimit {
        Objects.requireNonNull(player);
        if(sequence<0 || sequence>=256*OpeningGrant.MAX || actor<0 || actor>evidence || (actor==0 && earned!=0) || window<0 || evidence<0 || evidence>RewardReceipts.MAX || room!=remaining(earned,prior,grade))
            throw new IllegalArgumentException("Invalid shared reward limit");
    }
}
