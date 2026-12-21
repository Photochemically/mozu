package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import net.minecraft.nbt.*;
import java.util.*;

/** Only measured inventory gains count. A rolled stack, its ground entity and a
 * later pickup are three observations of one line, not three awards. */
final class RewardReceipts {
    static final int MAX=4096;
    enum Action { STORE, FULL, DROP, PICKUP, REVIEW, REFUSED, MERGE, TRAVEL, HOPPER, CART, BELT, EJECT, FUNNEL, ENGINEERING, BELT_FUNNEL, DISPATCH, DELIVER, SWITCH, PROCESS, DIVERT, REJOIN, SAW, FEED, YIELD, MILL, CRUSH, GRIND, COLLECT,
        RESUME_MILL, RESUME_CRUSH, RESUME_SAW, RESUME_TUNNEL, RESUME_BASIN,
        BASIN, MIX, STACK_GRIND, PULL, SPOUT, JOIN, MILL_JOIN, DRAW_IE, DRAW_CREATE, DRAIN, RELAY, RELOAD, RESLOT, QUEUE_GAP;
        boolean reattaches(){
            return this==REJOIN||this==RESUME_MILL||this==RESUME_CRUSH||this==RESUME_SAW||this==RESUME_TUNNEL||this==RESUME_BASIN;
        }
    }
    // A process may emit one product and retain the rest on the belt.
    // Only the new product receives a branch, keyed by its receipt number.
    record Ref(int sample,int slot,int branch){
        Ref(int sample,int slot){this(sample,slot,0);}
    }
    record Event(Ref ref,Action action,int amount,long tick,UUID actor,UUID entity,CompoundTag identity,
                 GroundTrail.Motion motion,GroundTrail.Intake intake){
        Event(Ref r,Action a,int n,long t,UUID actor,UUID id,CompoundTag stack,GroundTrail.Motion move){
            this(r,a,n,t,actor,id,stack,move,null);
        }
        Event(Ref r,Action a,int n,long t,UUID actor,UUID id,CompoundTag stack){this(r,a,n,t,actor,id,stack,null);}
    }
    private final SideRewards source;
    private final List<Event> events=new ArrayList<>();
    private final Map<Ref,Integer> delivered=new HashMap<>();
    final GroundTrail trail=new GroundTrail(this);
    private final List<List<GroundTrail.Part>> allocations=new ArrayList<>();
    private final Set<Ref> direct=new HashSet<>(),onGround=new HashSet<>(),frozen=new HashSet<>();
    private final Map<UUID,Integer> players=new LinkedHashMap<>();
    RewardReceipts(SideRewards source){this.source=source;}
    boolean empty(){return events.isEmpty();}
    int actor(UUID id){return players.getOrDefault(id,0);}
    GroundTrail.Ground ground(UUID id){return trail.find(id);}
    boolean samePriceSource(Ref a,Ref b){
        if(!a.equals(b)&&(basis.containsKey(a)||basis.containsKey(b)))return false;
        return source.sample(a.sample).root().equals(source.sample(b.sample).root()) && line(a).unit36()==line(b).unit36();
    }
    void withdraw(GroundTrail.Ground g,GroundTrail.Intake intake,Action action,UUID actor,long tick){
        int physical=intake.increase();
        check(g!=null && (action==Action.BELT_FUNNEL || action==Action.COLLECT || action==Action.PULL || action==Action.SPOUT?trail.onBelt(g.number()):ground(g.uuid()))==g
                && intake.before()==trail.count(g) && intake.host().equals(g.host())
                && (action==Action.PICKUP || action==Action.COLLECT || action==Action.HOPPER || action==Action.CART
                    || action==Action.FUNNEL || action==Action.ENGINEERING || action==Action.PULL || action==Action.SPOUT || action==Action.BELT_FUNNEL));
        if(physical<trail.count(g) && !trail.homogeneous(g)){
            add(new Event(g.ref(),Action.REVIEW,0,tick,null,null,null));return;
        }
        add(new Event(g.ref(),action,physical-g.plain(),tick,actor,null,null,null,intake));
    }
    private static void check(boolean ok){if(!ok)throw new IllegalArgumentException("Inconsistent delivery observation");}
    SideRewards.Line line(Ref ref){
        var s=source.sample(ref.sample);
        check(ref.slot>=0 && ref.slot<s.items().size());
        return s.items().get(ref.slot);
    }
    private final Map<Ref,Long> basis=new HashMap<>();
    // A mixed branch has one physical quantity, but several independently
    // rounded original costs. Keep each original sample and its exemption.
    private final Map<Ref,Map<Ref,Long>> components=new HashMap<>();
    // Round the shipment once. Split its two cumulative endpoints in stable
    // origin order. Independent per-row rounding would favour the last taker.
    private static long fraction(long amount,long weight,long total){
        if(weight==0||amount==0)return 0;
        if(weight==total)return amount;
        return java.math.BigInteger.valueOf(amount).multiply(java.math.BigInteger.valueOf(weight))
                .divide(java.math.BigInteger.valueOf(total)).longValueExact();
    }
    static Map<Ref,Long> divide(Map<Ref,Long> origins,int units,int offset,int count){
        var order=new ArrayList<>(origins.keySet());
        order.sort(Comparator.comparingInt(Ref::sample).thenComparingInt(Ref::slot));
        long total=origins.values().stream().mapToLong(Long::longValue).sum();
        long left=offset==0?0:YieldPlan.share(total,units,0,offset);
        long right=left+YieldPlan.share(total,units,offset,count);
        var values=new HashMap<Ref,Long>();
        for(var ref:order){
            long weight=origins.get(ref);
            long a=fraction(left,weight,total),b=fraction(right,weight,total);
            values.put(ref,b-a);
            left-=a;right-=b;total-=weight;
        }
        return values;
    }
    private void addCosts(Map<Ref,Long> result,Ref ref,int units){
        var parts=components.get(ref);
        if(parts==null){
            check(line(ref).unit36()>0);
            result.merge(new Ref(ref.sample,ref.slot),cost(ref,units),Math::addExact);
        }else{
            int offset=delivered.getOrDefault(ref,0);
            divide(parts,branches.get(ref),offset,units).forEach((origin,value)->result.merge(origin,value,Math::addExact));
        }
        check(result.size()<=64);
    }
    int offset(Ref ref){return delivered.getOrDefault(ref,0);}
    Ref releaseUnit(Ref parent,int offset){
        var child=new Ref(parent.sample,parent.slot,size()+1);
        check(offset>=0&&offset<offset(parent)&&!branches.containsKey(child));
        if(components.containsKey(parent)){
            priced(child,1,divide(components.get(parent),branches.get(parent),offset,1));
        }else{
            if(basis.containsKey(parent))basis.put(child,YieldPlan.share(basis.get(parent),branches.get(parent),offset,1));
            branches.put(child,1);onGround.add(child);
        }
        return child;
    }
    private long eligible(Ref ref,int units){
        if(!components.containsKey(ref))return protectedRoot(SideRewards.kind(source.sample(ref.sample).root()))?0:cost(ref,units);
        var values=new HashMap<Ref,Long>();addCosts(values,ref,units);
        long value=0;
        for(var p:values.entrySet())if(!protectedRoot(SideRewards.kind(source.sample(p.getKey().sample).root())))
            value+=p.getValue();
        return value;
    }
    private void priced(Ref ref,int count,Map<Ref,Long> values){
        branches.put(ref,count);onGround.add(ref);components.put(ref,Map.copyOf(values));
        basis.put(ref,values.values().stream().mapToLong(Long::longValue).sum());
    }
    // Validate and price all inputs and previous outputs before consuming
    // anything. Failure on the last slot must leave the whole batch untouched.
    void blend(Ref anchor,MixPlan plan,List<GroundTrail.Ground> consumed,List<GroundTrail.Ground> retained){
        var pooled=new HashMap<Ref,Long>();
        for(int i=0;i<consumed.size();i++)addCosts(pooled,consumed.get(i).ref(),plan.inputs().get(i).units());
        var values=new ArrayList<Map<Ref,Long>>();
        int offset=0,total=plan.outputs().units();
        for(int i=0;i<retained.size();i++){
            int units=plan.outputs().products().get(i).count();
            var part=divide(pooled,total,offset,units);
            var previous=retained.get(i);
            if(previous!=null)addCosts(part,previous.ref(),remaining(previous.ref()));
            values.add(part);offset+=units;
        }
        for(int i=0;i<consumed.size();i++)delivered.merge(consumed.get(i).ref(),plan.inputs().get(i).units(),Integer::sum);
        for(int i=0;i<retained.size();i++){
            var previous=retained.get(i);
            int n=plan.outputs().products().get(i).count();
            if(previous!=null){
                n+=remaining(previous.ref());
                delivered.merge(previous.ref(),remaining(previous.ref()),Integer::sum);
            }
            priced(new Ref(anchor.sample,anchor.slot,YieldPlan.branch(size()+1,i)),n,values.get(i));
        }
    }
    private final List<Long> measured=new ArrayList<>();
    private long cost(Ref ref,int n){
        if(!basis.containsKey(ref))return (long)n*line(ref).unit36();
        return YieldPlan.share(basis.get(ref),branches.get(ref),delivered.getOrDefault(ref,0),n);
    }
    // Only consolidate a complete, traceable lot with the same reward root
    // and original material. No loose items, mixed exemptions or guessed prices.
    void produce(List<Ref> inputs,int n,YieldPlan plan){
        var source=inputs.get(0);
        int units=plan.units(),offset=0;
        if(inputs.stream().anyMatch(components::containsKey)){
            check(inputs.size()==1);
            var values=new HashMap<Ref,Long>();addCosts(values,source,n);
            for(int i=0;i<plan.products().size();i++){
                int k=plan.products().get(i).count();
                var part=divide(values,units,offset,k);
                priced(new Ref(source.sample,source.slot,YieldPlan.branch(size()+1,i)),k,part);offset+=k;
            }
            delivered.merge(source,n,Integer::sum);return;
        }
        long total=0;
        for(var ref:inputs){
            if(inputs.size()>1)check(line(source).item().equals(line(ref).item())
                    && this.source.sample(source.sample).root().equals(this.source.sample(ref.sample).root())
                    && line(ref).unit36()>0);
            total+=cost(ref,inputs.size()==1?n:remaining(ref));
        }
        for(int i=0;i<plan.products().size();i++){
            int k=plan.products().get(i).count();
            var ref=new Ref(source.sample,source.slot,YieldPlan.branch(size()+1,i));
            branches.put(ref,k);onGround.add(ref);
            basis.put(ref,YieldPlan.share(total,units,offset,k));offset+=k;
        }
        for(var ref:inputs)delivered.merge(ref,inputs.size()==1?n:remaining(ref),Integer::sum);
    }
    private final Map<Ref,Integer> branches=new HashMap<>();
    int remaining(Ref ref){
        int capacity=line(ref).count();
        if(ref.branch!=0){
            check(branches.containsKey(ref));
            capacity=branches.get(ref);
        }
        return capacity-delivered.getOrDefault(ref,0);
    }
    Ref carve(Ref parent,int n){
        var child=new Ref(parent.sample,parent.slot,size()+1);
        check(n>0 && n<remaining(parent) && !branches.containsKey(child));
        if(components.containsKey(parent)){
            var values=new HashMap<Ref,Long>();addCosts(values,parent,n);priced(child,n,values);
        }else if(basis.containsKey(parent))basis.put(child,cost(parent,n));
        branches.put(child,n);onGround.add(child);
        // Transfer units, never cash them out here. earned() only looks at
        // measured deliveries with a beneficiary and their original price.
        delivered.merge(parent,n,Integer::sum);
        return child;
    }
    static boolean protectedRoot(String kind){
        return kind.equals("starter") || kind.equals("guide") || kind.equals("award");
    }
    static int delta(int before,int after,int sent,int left){
        if(sent<=0 || left<0 || left>sent || before<0 || after<before || after-before!=sent-left)return -1;
        return after-before;
    }
    // Fixed in-world windows. Initial progression, guides and achievements do not
    // crowd out optional supplies. Unpriced observations remain explicit in the export.
    int size(){return events.size();}
    boolean onlyRecoverySince(int through){
        if(through<0||through>size())return false;
        for(int i=through;i<size();i++){
            var action=events.get(i).action();
            if(!action.reattaches()&&action!=Action.RESLOT)return false;
        }
        return true;
    }
    boolean unchanged(GroundTrail.Ground g,int through){
        if(through<1+(g.number()-1)%MAX || through>events.size())return false;
        for(int i=through;i<events.size();i++){
            var e=events.get(i);var m=e.motion;
            if(e.ref.equals(g.ref()) || m!=null && (m.from()==g.number() || m.into()==g.number()))return false;
        }
        return true;
    }
    int actorAt(UUID id,int through){
        check(through>=0 && through<=size());
        for(var e:events.subList(0,through))if(id.equals(e.actor))return actor(id);
        return 0;
    }
    long earned(UUID player,long window,int through){
        check(through>=0 && through<=size());
        long total=0;
        for(int i=0;i<through;i++){
            var e=events.get(i);
            if(!player.equals(e.actor) || e.tick/SharedRewardLimit.TICKS!=window || e.amount<=0)continue;
            total+=measured.get(i);
        }
        return total;
    }
    void add(Event e){
        var ref=e.ref;var s=source.sample(ref.sample);
        var kind=SideRewards.kind(s.root());
        int room=remaining(ref);
        if(ref.branch!=0)check(e.action!=Action.DROP && e.action!=Action.STORE && e.action!=Action.FULL
                && e.action!=Action.REFUSED);
        boolean beltChange=switch(e.action){
            case RELOAD,JOIN,MILL_JOIN,DRAW_IE,DRAW_CREATE,SWITCH,PROCESS,DIVERT,REJOIN,RESUME_MILL,RESUME_CRUSH,RESUME_SAW,RESUME_TUNNEL,RESUME_BASIN,MIX,STACK_GRIND,YIELD,GRIND,BASIN,MILL,CRUSH,SAW,FEED -> true;
            default -> false;
        };
        boolean relay=e.action==Action.DISPATCH || e.action==Action.DELIVER;
        if(e.action==Action.QUEUE_GAP){
            check(events.size()<MAX&&e.tick>=0&&e.amount==0&&e.actor==null&&e.entity==null&&e.motion!=null
                    &&e.identity==null&&e.intake==null&&room>0&&e.motion.into()==0&&e.motion.base()==0);
            var g=trail.onBelt(e.motion.from());
            check(g!=null&&g.refs().size()==1&&g.ref().equals(ref)&&g.plain()==0
                    &&g.host().equals(e.motion.host())&&room==e.motion.count());
            trail.take(new Event(ref,Action.REVIEW,0,e.tick,null,null,null));frozen.add(ref);
            events.add(e);allocations.add(List.of());measured.add(0L);return;
        }
        if(e.action==Action.RELAY){
            check(events.size()<MAX&&e.tick>=0&&e.amount==0&&e.actor==null&&e.entity==null&&e.motion!=null
                    &&e.identity==null&&e.intake!=null);
            trail.relay(e);
            events.add(e);allocations.add(List.of());measured.add(0L);return;
        }
        if(e.action==Action.RESLOT){
            check(events.size()<MAX&&e.tick>=0&&e.amount==0&&e.actor==null&&e.entity==null&&e.motion==null
                    &&e.identity!=null&&e.intake==null);
            trail.reslot(e);
            events.add(e);allocations.add(List.of());measured.add(0L);return;
        }
        if(e.action==Action.DRAIN){
            check(events.size()<MAX&&e.tick>=0&&e.amount==0&&e.actor==null&&e.entity==null&&e.motion==null
                    &&e.identity!=null&&e.intake!=null);
            trail.drain(e);
            events.add(e);allocations.add(List.of());measured.add(0L);return;
        }
        check(events.size()<MAX && (relay?room==0:room>0) && !frozen.contains(ref) && e.tick>=0);
        boolean personal=protectedRoot(kind);
        check(personal && s.stage()==SideRewards.Stage.GENERATED
                || kind.equals("gift") && s.stage()==SideRewards.Stage.GENERATED
                || kind.equals("brush") && s.stage()==SideRewards.Stage.SPAWNED);
        boolean held=onGround.contains(ref);
        boolean pickup=e.action==Action.PICKUP||e.action==Action.COLLECT,device=e.action==Action.HOPPER||e.action==Action.CART
                ||e.action==Action.FUNNEL||e.action==Action.ENGINEERING||e.action==Action.PULL||e.action==Action.SPOUT||e.action==Action.BELT_FUNNEL;
        boolean moving=e.action==Action.MERGE||e.action==Action.TRAVEL||e.action==Action.EJECT;
        check(e.intake==null || pickup || device || relay);
        check((pickup||device||e.action==Action.STORE)?e.amount>0:e.amount==0);
        check((pickup||e.action==Action.STORE||e.action==Action.FULL)==(e.actor!=null));
        check((moving||e.action==Action.DRAW_IE||e.action==Action.DRAW_CREATE||e.action==Action.DROP)==(e.entity!=null) && (e.action==Action.DROP||e.action==Action.PROCESS||e.action==Action.YIELD||e.action==Action.GRIND||e.action==Action.MIX||e.action==Action.STACK_GRIND)==(e.identity!=null)
                && (moving||e.action==Action.BELT||relay||beltChange)==(e.motion!=null));
        List<GroundTrail.Part> parts=List.of();
        switch(e.action){
            case STORE,FULL -> {
                check(personal && !held && !direct.contains(ref) && e.amount<=room);
                direct.add(ref);
                if(e.amount>0)parts=List.of(new GroundTrail.Part(ref,e.amount));
            }
            case DROP -> {
                check(!held && e.identity.sizeInBytes()<=8192
                        && e.identity.getString("id").equals(line(ref).item()) && e.identity.getInt("Count")==1);
                trail.drop(e,source.host,events.size()+1);onGround.add(ref);
            }
            case SPOUT,PULL,COLLECT,PICKUP,HOPPER,CART,FUNNEL,ENGINEERING,BELT_FUNNEL -> {
                if(e.action==Action.SPOUT)check(e.intake!=null&&ref.branch>0&&events.get((ref.branch-1)%MAX).action==Action.MIX);
                check(held);parts=trail.take(e);
            }
            case REFUSED -> {check(!held);frozen.add(ref);}
            case REVIEW -> {
                parts=trail.take(e);
                for(var part:parts)frozen.add(part.ref());
            }
            case RELOAD,JOIN,MILL_JOIN,DRAW_IE,DRAW_CREATE,SWITCH,PROCESS,DIVERT,REJOIN,RESUME_MILL,RESUME_CRUSH,RESUME_SAW,RESUME_TUNNEL,RESUME_BASIN,MIX,STACK_GRIND,YIELD,GRIND,FEED -> {check(held);trail.change(e);}
            case DISPATCH,DELIVER -> {
                check(held && delivered.getOrDefault(ref,0)>0);trail.forward(e);
                // Remove exactly the unit re-entering transit from net device
                // custody. The historical hopper observation stays in the log.
                if(e.action==Action.DISPATCH)delivered.merge(ref,-1,Integer::sum);
            }
            case MERGE,TRAVEL,BELT,SAW,BASIN,MILL,CRUSH,EJECT -> {check(held);trail.move(e);}
        }
        if(e.actor!=null)players.computeIfAbsent(e.actor,k->players.size()+1);
        long value=0;
        for(var part:parts)if(part.count()>0){
            if(e.actor!=null)value+=eligible(part.ref(),part.count());
            delivered.merge(part.ref(),part.count(),Integer::sum);
        }
        measured.add(value);
        allocations.add(parts);
        events.add(e);
    }
    ListTag save(){
        var out=new ListTag();
        for(var e:events){
            var n=new CompoundTag();n.putInt("Sample",e.ref.sample);n.putInt("Slot",e.ref.slot);
            if(e.ref.branch!=0)n.putInt("Branch",e.ref.branch);
            n.putString("Action",e.action.name());n.putLong("Time",e.tick);n.putInt("Amount",e.amount);
            if(e.actor!=null)n.putUUID("Actor",e.actor);
            if(e.entity!=null)n.putUUID("Drop",e.entity);
            if(e.identity!=null)n.put("Stack",e.identity.copy());
            if(e.motion!=null)n.put("Motion",e.motion.save());
            if(e.intake!=null)n.put("Intake",e.intake.save());
            out.add(n);
        }
        return out;
    }
    void restore(ListTag list){
        check(events.isEmpty() && !list.isEmpty() && list.size()<=MAX);
        for(var raw:list){
            var n=(CompoundTag)raw;
            add(new Event(new Ref(n.getInt("Sample"),n.getInt("Slot"),n.getInt("Branch")),Action.valueOf(n.getString("Action")),
                    n.getInt("Amount"),n.getLong("Time"),n.hasUUID("Actor")?n.getUUID("Actor"):null,
                    n.hasUUID("Drop")?n.getUUID("Drop"):null,n.contains("Stack")?n.getCompound("Stack").copy():null,
                    n.contains("Motion")?GroundTrail.Motion.read(n.getCompound("Motion")):null,
                    n.contains("Intake")?GroundTrail.Intake.read(n.getCompound("Intake")):null));
        }
        check(save().equals(list));
    }
    JsonArray report(){
        var out=new JsonArray();
        for(var e:events){
            var n=new JsonObject();n.addProperty("sample",e.ref.sample);n.addProperty("slot",e.ref.slot);
            if(e.ref.branch!=0)n.addProperty("branch",e.ref.branch);
            if(e.action==Action.YIELD || e.action==Action.GRIND)n.add("products",YieldPlan.read(e.identity).report());
            if(e.action==Action.MIX||e.action==Action.STACK_GRIND)MixPlan.read(e.identity).report(n);
            if(e.action==Action.RESLOT)HopperStamp.Stock.read(e.identity).report(n);
            if(e.action==Action.DRAIN)DrainPlan.read(e.identity).report(n);
            if(e.action==Action.PROCESS)n.addProperty("product",e.identity.getString("id"));
            n.addProperty("action",e.action.name());n.addProperty("amount",e.amount);
            n.addProperty("window",e.tick/SharedRewardLimit.TICKS);
            if(e.actor!=null)n.addProperty("actor",actor(e.actor));
            if(e.motion!=null)n.add("motion",e.motion.report());
            if(e.intake!=null)n.add("intake",e.intake.report());
            var parts=allocations.get(out.size());
            if(parts.size()>1){
                var list=new JsonArray();
                for(var part:parts){
                    var p=new JsonObject();p.addProperty("sample",part.ref().sample);p.addProperty("slot",part.ref().slot);
                    if(part.ref().branch!=0)p.addProperty("branch",part.ref().branch);
                    p.addProperty("amount",part.count());list.add(p);
                }
                n.add("parts",list);
            }
            out.add(n);
        }
        return out;
    }
}
