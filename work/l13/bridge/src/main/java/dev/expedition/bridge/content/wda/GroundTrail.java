package dev.expedition.bridge.content.wda;

import com.google.gson.JsonObject;
import net.minecraft.nbt.CompoundTag;
import java.util.*;
import static dev.expedition.bridge.content.wda.RewardReceipts.*;

/** Replayable, observation-local lineage. A physical stack can contain several
 * priced lines and unrelated units. No identifier is written into the stack. */
final class GroundTrail {
    record Ground(int number,UUID uuid,String host,CompoundTag identity,List<Ref> refs,int plain,boolean routed){
        Ref ref(){return refs.get(0);}
    }
    record Part(Ref ref,int count){}
    // Only disclose the change, never the recipient's inventory or the entity ID.
    record Intake(String host,int before,int left,int increase){
        Intake {
            check(Cargo.vanilla(host) && before>0 && before<=65536 && left>=0 && left<before && increase==before-left);
        }
        CompoundTag save(){
            var n=new CompoundTag();n.putString("Host",host);
            n.putIntArray("Delta",new int[]{before,left,increase});return n;
        }
        static Intake read(CompoundTag n){
            int[] a=n.getIntArray("Delta");check(a.length==3);
            return new Intake(n.getString("Host"),a[0],a[1],a[2]);
        }
        JsonObject report(){
            var n=new JsonObject();n.addProperty("host",host);n.addProperty("before",before);
            n.addProperty("left",left);n.addProperty("increase",increase);return n;
        }
    }
    record Motion(int from,int into,int count,int base,String host){
        Motion {
            check(from>=0 && into>=0 && from!=into && count>0 && count<=65536 && base>=0
                    && (long)base+count<=65536 && Cargo.vanilla(host));
        }
        CompoundTag save(){
            var n=new CompoundTag();n.putString("Host",host);
            n.putIntArray("Move",new int[]{from,into,count,base});return n;
        }
        static Motion read(CompoundTag n){
            int[] a=n.getIntArray("Move");check(a.length==4);
            return new Motion(a[0],a[1],a[2],a[3],n.getString("Host"));
        }
        JsonObject report(){
            var n=new JsonObject();n.addProperty("from",from);n.addProperty("into",into);
            n.addProperty("count",count);n.addProperty("base",base);n.addProperty("host",host);return n;
        }
    }
    private final RewardReceipts book;
    private final Map<UUID,Ground> entities=new HashMap<>();
    private final Map<Ref,Ground> lines=new HashMap<>();
    private final Map<Integer,Ground> bundles=new HashMap<>();
    // A belt is not a terminal inventory. Private object identity is deliberately
    // session-local. A validated checkpoint consumes a number before reattaching.
    // One unambiguous, whole unit may leave a hopper. Replay must consume
    // the exact HOPPER event once. These numbers are not world identities.
    private final Map<Integer,Ground> handoffs=new HashMap<>();
    Ground candidate(int receipt){return handoffs.get(receipt);}
    private record Load(Ground g,int units,int offset,int relayed){}
    private final Map<Integer,Load> loads=new HashMap<>();
    boolean pendingLoad(int id){return loads.containsKey(id);}
    boolean receipted(int id,Ground g,int units){
        var row=loads.get(id);return row!=null&&row.g==g&&row.units==units;
    }
    private final Map<Integer,Integer> custody=new HashMap<>();
    private final Map<Integer,DrainPlan> grouped=new HashMap<>();
    private final Map<Integer,HopperStamp.Stock> partial=new HashMap<>();
    private void compatible(int id,DrainPlan current,List<Integer> delivered){
        var prev=partial.get(id);
        check(prev==null||prev.follows(delivered));
        var known=grouped.get(id);if(known==null)return;
        int n=known.receipts().size();
        check(current.ordinary()==known.ordinary()&&current.receipts().size()>=n
                &&current.receipts().subList(0,n).equals(known.receipts()));
    }
    record Inventory(Ground first,HopperLots.Progress progress){}
    Inventory inspect(HopperStamp.Stock stock){
        check(stock.through()<=book.size());
        var plan=stock.plan();var progress=new HopperLots.Progress(plan.ordinary());
        Ground first=null;
        for(int id:plan.receipts()){
            var row=loads.get(id);
            compatible(id,plan,stock.delivered());
            check(row!=null&&stock.through()>=custody.getOrDefault(id,id)&&row.g.host.equals(stock.host()));
            if(first==null)first=row.g;
            check(row.g.identity.equals(first.identity)&&progress.add(id,row.units));
            if(row.relayed>0){
                check(stock.sent()==0&&plan.receipts().size()==1&&row.g.refs.size()==1);
                for(int i=0;i<row.relayed;i++)check(progress.relay(progress.remaining-1));
            }
        }
        check(first!=null&&progress.remaining==stock.left()+stock.sent());
        return new Inventory(first,progress);
    }
    void reslot(Event event){
        var stock=HopperStamp.Stock.read(event.identity());var saved=inspect(stock);
        check(saved.first.ref().equals(event.ref()));
        for(int id:stock.plan().receipts()){
            if(stock.sent()>0)partial.put(id,stock);
            custody.put(id,book.size()+1);grouped.put(id,stock.plan());handoffs.remove(id);
        }
    }
    void drain(Event event){
        var plan=DrainPlan.read(event.identity());var measured=event.intake();
        check(measured.left==0&&measured.before<=64);
        int n=plan.ordinary();Ground first=null;
        for(int id:plan.receipts()){
            var row=loads.get(id);
            compatible(id,plan,plan.targets().isEmpty()?List.of(measured.before):plan.targets());
            check(row!=null&&row.relayed==0&&row.g.host.equals(measured.host));
            if(first==null)first=row.g;
            check(row.g.identity.equals(first.identity));
            n+=row.units;
        }
        check(plan.targets().isEmpty()||plan.targets().stream().mapToInt(Integer::intValue).sum()==n);
        check(n==measured.before&&first!=null&&first.ref().equals(event.ref()));
        for(int id:plan.receipts()){loads.remove(id);handoffs.remove(id);}
    }
    // A homogeneous slot has a single originating receipt. Each belt unit
    // takes its original rounding interval, even after the source advances.
    void relay(Event event){
        var m=event.motion();var load=loads.get(m.from);var intake=event.intake();
        check(load!=null&&load.g.refs.size()==1&&load.g.ref().equals(event.ref())
                &&load.g.host.equals(m.host)&&m.host.equals(intake.host)
                &&m.into==book.size()+1&&!bundles.containsKey(m.into)&&m.count==1
                &&m.base==load.units-load.relayed-1&&intake.before==m.base+1&&intake.left==m.base);
        var group=grouped.get(m.from);
        check(!partial.containsKey(m.from)&&(group==null||group.ordinary()==0&&group.receipts().size()==1));
        var ref=book.releaseUnit(event.ref(),load.offset+load.relayed);
        var next=new Ground(m.into,load.g.uuid,m.host,load.g.identity,List.of(ref),0,true);
        bundles.put(m.into,next);transit.put(m.into,Action.RELAY);lines.put(ref,next);
        handoffs.remove(m.from);custody.put(m.from,book.size()+1);
        if(m.base==0)loads.remove(m.from);
        else loads.put(m.from,new Load(load.g,load.units,load.offset,load.relayed+1));
    }
    void forward(Event event){
        var m=event.motion();var g=handoffs.get(m.from);
        check(g!=null && g.ref().equals(event.ref()) && book.remaining(g.ref())==0
                && m.into==0 && m.count==1 && m.base==0 && g.host.equals(m.host)
                && !bundles.containsKey(g.number) && !lines.containsKey(g.ref())
                && event.intake()!=null && event.intake().before()==1 && event.intake().host().equals(g.host));
        handoffs.remove(m.from);loads.remove(m.from);
        if(event.action()==Action.DISPATCH){
            bind(g);entities.remove(g.uuid);transit.put(g.number,Action.DISPATCH);
        }
    }
    private final Map<Integer,Action> transit=new HashMap<>();
    Ground onBelt(int number){return transit.containsKey(number)?bundles.get(number):null;}
    boolean travelling(int number){return transit.containsKey(number);}
    private final Set<UUID> used=new HashSet<>();
    GroundTrail(RewardReceipts book){this.book=book;}
    private static void check(boolean ok){if(!ok)throw new IllegalArgumentException("Unproven ground transfer");}
    Ground find(UUID id){return entities.get(id);}
    int count(Ground g){
        int count=g.plain;
        for(var r:g.refs)count=Math.addExact(count,book.remaining(r));
        return count;
    }
    boolean retired(UUID id){return used.contains(id)&&!entities.containsKey(id);}
    private void bind(Ground g){
        entities.put(g.uuid,g);bundles.put(g.number,g);used.add(g.uuid);
        for(var r:g.refs)lines.put(r,g);
    }
    private void remove(Ground g){
        // A relayed fraction still carries its original drop id. Never erase
        // the independent live remainder when removing that belt branch.
        entities.remove(g.uuid,g);bundles.remove(g.number);transit.remove(g.number);
        for(var r:g.refs)lines.remove(r);
    }
    void drop(Event e,String host,int number){
        check(!used.contains(e.entity()) && !lines.containsKey(e.ref()));
        bind(new Ground(number,e.entity(),host,e.identity().copy(),List.of(e.ref()),0,false));
    }
    private Ground get(int id){
        var g=bundles.get(id);check(id==0 || g!=null);return g;
    }
    private Ground single(int bundle,String host){
        var g=onBelt(bundle);
        check(g!=null&&g.host.equals(host)&&g.plain==0&&g.refs.size()==1);
        return g;
    }
    // Only one later recipe can spend the balance of a witnessed bucket.
    private record Remainder(String host,int amount,int hand,int engineering){}
    private record Tank(int event,String fluid){}
    private final Map<Tank,Remainder> stock=new HashMap<>();
    boolean unspent(String host,FluidBill.Lot lot){
        return lot.previous()==0||new Remainder(host,lot.amount()-lot.added(),lot.hand(),lot.ie()-lot.ieAdded())
                .equals(stock.get(new Tank(lot.previous(),lot.fluid())));
    }
    private void post(String host,int event,FluidBill.Dose debit){
        var l=debit.lot();
        stock.remove(new Tank(l.previous(),l.fluid()));
        if(debit.left()>0)stock.put(new Tank(event,l.fluid()),new Remainder(host,debit.left(),l.hand()-debit.manual(),l.ie()-debit.engineering()));
    }
    private void mix(Event e,Ground anchor){
        var plan=MixPlan.read(e.identity());var m=e.motion();
        check(plan.inputs().get(0).bundle()==m.from&&plan.inputs().get(0).units()==m.count);
        if(e.action()==Action.STACK_GRIND)check(plan.inputs().size()==1&&m.count==1);
        var inputs=new ArrayList<Ground>();var previous=new ArrayList<Ground>();
        boolean basin=e.action()==Action.MIX;
        for(var d:plan.inputs()){
            var g=single(d.bundle(),m.host);
            var location=transit.get(d.bundle());
            check(location==Action.FEED||location==(basin?Action.JOIN:Action.MILL_JOIN)||location==(basin?Action.BASIN:Action.MILL)
                    ||location==(basin?Action.RESUME_BASIN:Action.RESUME_MILL));
            check(count(g)>=d.units()&&count(g)<=64);inputs.add(g);
        }
        var bill=plan.supply();var lava=plan.lava();
        if(lava!=null)bill=new FluidBill(lava.recipe(),List.of(new FluidBill.Dose(
                new FluidBill.Lot(FluidBill.LAVA,lava.before(),lava.before(),lava.previous(),0,false),100)));
        if(bill!=null){
            check(basin);
            for(var d:bill.doses())check(unspent(m.host,d.lot()));
            bill.checkInputs(inputs.stream().map(g->g.identity.getString("id")).toList(),plan.inputs());
        }
        if(plan.water())check(basin&&"create:wheat_flour".equals(inputs.get(0).identity.getString("id")));
        for(int i=0;i<plan.prior().size();i++){
            int id=plan.prior().get(i);
            var before=id==0?null:single(id,m.host);
            if(before!=null){
                var location=transit.get(id);
                check(basin?location==Action.MIX||location==Action.RESUME_BASIN
                        :location==Action.GRIND||location==Action.STACK_GRIND||location==Action.RESUME_MILL);
            }
            var p=plan.outputs().products().get(i);
            check(before==null||before.identity.equals(p.item())&&count(before)+p.count()<=64);
            previous.add(before);
        }
        book.blend(e.ref(),plan,inputs,previous);
        if(bill!=null)for(var d:bill.doses())post(m.host,m.into,d);
        for(var g:inputs)if(count(g)==0)remove(g);
        for(var g:previous)if(g!=null)remove(g);
        for(int i=0;i<previous.size();i++){
            int id=YieldPlan.branch(m.into,i);
            var ref=new Ref(e.ref().sample(),e.ref().slot(),id);
            var g=new Ground(id,anchor.uuid,m.host,plan.outputs().products().get(i).item().copy(),List.of(ref),0,true);
            bundles.put(id,g);transit.put(id,e.action());lines.put(ref,g);
        }
    }
    // Each successful handoff consumes its previous belt number. A split
    // keeps that number only for the unmodified remainder. No unit gain.
    // Existing and incoming lots must both be fully known. The destination
    // is the original input slot, never an arbitrary output with the same id.
    private void join(Event e){
        var m=e.motion();var incoming=get(m.from);var prior=single(m.into,m.host);
        check(incoming!=null&&incoming.ref().equals(e.ref())&&incoming.host.equals(m.host)
                &&incoming.plain==0&&incoming.refs.size()==1&&count(incoming)==m.count
                &&count(prior)==m.base&&m.count+m.base<=64&&incoming.identity.equals(prior.identity));
        var previous=transit.get(m.into);
        check(previous==Action.FEED||(e.action()==Action.JOIN
                ?previous==Action.BASIN||previous==Action.JOIN||previous==Action.RESUME_BASIN
                :previous==Action.MILL||previous==Action.MILL_JOIN||previous==Action.RESUME_MILL));
        int id=book.size()+1;
        var plan=new MixPlan(List.of(new MixPlan.Debit(m.from,m.count)),
                new YieldPlan(List.of(new YieldPlan.Output(incoming.identity,m.count))),List.of(m.into));
        book.blend(e.ref(),plan,List.of(incoming),List.of(prior));
        remove(incoming);remove(prior);
        var ref=new Ref(e.ref().sample(),e.ref().slot(),id);
        var g=new Ground(id,prior.uuid,m.host,prior.identity,List.of(ref),0,true);
        bundles.put(id,g);transit.put(id,e.action());lines.put(ref,g);
    }
    void change(Event e){
        if(e.action()==Action.JOIN||e.action()==Action.MILL_JOIN){join(e);return;}
        var m=e.motion();var old=onBelt(m.from);
        check(old!=null && old.ref().equals(e.ref()) && old.host.equals(m.host)
                && m.into==book.size()+1 && !bundles.containsKey(m.into)
                && count(old)==m.count+m.base);
        if(e.action()==Action.MIX||e.action()==Action.STACK_GRIND){mix(e,old);return;}
        if(e.action()==Action.RELOAD){
            check(m.base==0&&old.plain==0&&old.refs.size()==1);
            var bank=transit.get(m.from);
            remove(old);
            var restored=new Ground(m.into,old.uuid,m.host,old.identity,old.refs,0,true);
            bundles.put(m.into,restored);transit.put(m.into,bank);lines.put(old.ref(),restored);
            return;
        }
        if(e.action().reattaches()){
            var from=transit.get(m.from);
            check(from!=Action.MILL_JOIN||e.action()==Action.RESUME_MILL);
            check(from!=Action.JOIN||e.action()==Action.RESUME_BASIN);
        }
        if(e.action()==Action.RESUME_BASIN)check(switch(transit.get(m.from)){
            case MIX,BASIN,JOIN,FEED,RESUME_BASIN -> true;
            default -> false;
        });
        var refs=old.refs;
        var item=old.identity;
        if(e.action()==Action.YIELD || e.action()==Action.GRIND){
            check(old.plain==0 && (e.action()==Action.GRIND ? refs.size()==1 && m.count==1 : m.base==0));
            var plan=YieldPlan.read(e.identity());
            book.produce(refs,m.count,plan);
            if(m.base==0)remove(old);
            for(int i=0;i<plan.products().size();i++){
                int id=YieldPlan.branch(m.into,i);
                var ref=new Ref(e.ref().sample(),e.ref().slot(),id);
                var product=new Ground(id,old.uuid,old.host,plan.products().get(i).item().copy(),List.of(ref),0,true);
                bundles.put(id,product);transit.put(id,e.action());lines.put(ref,product);
            }
            return;
        }
        if(e.action()==Action.DRAW_IE||e.action()==Action.DRAW_CREATE){
            check(old.plain==0&&refs.size()==1&&!used.contains(e.entity())&&m.count<=64
                    &&(e.action()!=Action.DRAW_IE||m.count==1));
            check(switch(transit.get(m.from)){
                case BASIN,JOIN,MIX,MILL,MILL_JOIN,GRIND,STACK_GRIND,FEED,SAW,CRUSH,YIELD,
                        RESUME_BASIN,RESUME_MILL,RESUME_CRUSH,RESUME_SAW -> true;
                default -> false;
            });
            if(m.base>0)refs=List.of(book.carve(old.ref(),m.count));else remove(old);
            bind(new Ground(m.into,e.entity(),m.host,item.copy(),refs,0,true));return;
        }
        if(e.action()==Action.DIVERT){
            check(refs.size()==1 && old.plain==0);
            if(m.base>0)refs=List.of(book.carve(old.ref(),m.count));
        }else if(e.action()==Action.PROCESS){
            item=e.identity();
            String id=item.getString("id");
            check(item.sizeInBytes()<=8192 && item.getInt("Count")==1 && id.length()<=160
                    && id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+") && !id.equals("minecraft:air")
                    && old.plain==0 && !item.equals(old.identity));
            if(m.base>0){
                check(refs.size()==1);
                refs=List.of(book.carve(old.ref(),m.count));
            }
        }else check((e.action()==Action.SWITCH || e.action()==Action.FEED || e.action().reattaches()) && m.base==0);
        if(m.base==0)remove(old);
        var next=new Ground(m.into,old.uuid,old.host,item.copy(),refs,old.plain,true);
        bundles.put(m.into,next);transit.put(m.into,e.action());
        for(var r:refs)lines.put(r,next);
    }
    void move(Event e){
        var p=e.motion();var src=get(p.from);var dst=get(p.into);
        var g=dst!=null?dst:src;
        check(g.ref().equals(e.ref()) && (src==null || count(src)==p.count)
                && (dst==null || count(dst)==p.base));
        if(e.action()==Action.BELT || e.action()==Action.BASIN || e.action()==Action.SAW || e.action()==Action.CRUSH || e.action()==Action.MILL || e.action()==Action.EJECT){
            check(src!=null && dst==null && p.base==0 && src.host.equals(p.host));
            if(e.action()!=Action.EJECT){
                check(!transit.containsKey(src.number) && entities.get(src.uuid)==src);
                transit.put(src.number,e.action());entities.remove(src.uuid);
            }else{
                check(transit.containsKey(src.number) && !used.contains(e.entity()));
                remove(src);
                bind(new Ground(src.number,e.entity(),src.host,src.identity,src.refs,src.plain,true));
            }
            return;
        }
        check(!transit.containsKey(p.from) && !transit.containsKey(p.into));
        if(e.action()==Action.TRAVEL){
            check(src!=null && dst==null && p.base==0 && !src.host.equals(p.host)
                    && (e.entity().equals(src.uuid)||!used.contains(e.entity())));
            remove(src);
            bind(new Ground(src.number,e.entity(),p.host,src.identity,src.refs,src.plain,true));
            return;
        }
        check(e.action()==Action.MERGE && p.base>0 && p.count+p.base<=64 && p.host.equals(g.host)
                && (dst==null?!used.contains(e.entity()):dst.uuid.equals(e.entity()))
                && (src==null || src.host.equals(p.host)&&src.identity.equals(g.identity)));
        var refs=new ArrayList<Ref>();
        if(dst!=null)refs.addAll(dst.refs);
        if(src!=null)refs.addAll(src.refs);
        int plain=(src==null?p.count:src.plain)+(dst==null?p.base:dst.plain);
        if(dst!=null)remove(dst);
        if(src!=null)remove(src);
        bind(new Ground(g.number,e.entity(),g.host,g.identity,List.copyOf(refs),plain,true));
    }
    boolean homogeneous(Ground g){
        if(g.plain>0)return false;
        for(var r:g.refs)if(!book.samePriceSource(g.ref(),r))return false;
        return true;
    }
    // The receipt amount excludes the unobserved units of a fully taken mixed stack.
    // A partial mixed withdrawal with no unique origin is quarantined, never prorated.
    List<Part> take(Event e){
        var ref=e.ref();int tracked=e.amount();boolean review=e.action()==Action.REVIEW;
        var g=lines.get(ref);
        if(g==null){check(review);return List.of(new Part(ref,0));}
        boolean belt=e.action()==Action.BELT_FUNNEL || e.action()==Action.COLLECT || e.action()==Action.PULL || e.action()==Action.SPOUT;
        if(e.action()==Action.SPOUT)check(g.plain==0&&g.refs.size()==1
                &&(transit.get(g.number)==Action.MIX||transit.get(g.number)==Action.RESUME_BASIN));
        if(e.action()==Action.PULL)check(g.plain==0&&e.intake()!=null&&e.amount()==1&&transit.containsKey(g.number)
                &&switch(transit.get(g.number)){
                    case BASIN,JOIN,MIX,MILL,MILL_JOIN,GRIND,STACK_GRIND,FEED,SAW,CRUSH,YIELD,RESUME_BASIN,RESUME_MILL,RESUME_CRUSH,RESUME_SAW -> true;
                    default -> false;
                });
        if(e.action()==Action.COLLECT)check(g.plain==0 && e.intake()!=null && e.intake().left==0);
        check(g.ref().equals(ref) && (review || belt==transit.containsKey(g.number)));
        var intake=e.intake();
        if(intake!=null){
            check(intake.before==count(g) && intake.host.equals(g.host)
                    && intake.increase==tracked+g.plain && (intake.left==0 || homogeneous(g)));
        }else check(review || e.action()==Action.PICKUP && !g.routed); // legacy direct pickup
        int available=count(g)-g.plain;
        check(review || tracked>0 && tracked<=available && (tracked==available || homogeneous(g)));
        var out=new ArrayList<Part>();var rest=new ArrayList<Ref>();
        for(var r:g.refs){
            if(review){out.add(new Part(r,0));continue;}
            int n=Math.min(book.remaining(r),tracked);
            if(n>0)out.add(new Part(r,n));
            if(n<book.remaining(r))rest.add(r);
            tracked-=n;
        }
        if((e.action()==Action.HOPPER||e.action()==Action.PULL)&&g.plain==0&&intake!=null&&e.amount()<=64)
            loads.put(book.size()+1,new Load(g,e.amount(),book.offset(g.ref()),0));
        if(e.action()==Action.HOPPER && g.plain==0 && available==1 && g.refs.size()==1)
            handoffs.put(book.size()+1,g);
        var location=transit.get(g.number);
        remove(g);
        if(!rest.isEmpty()){
            var residual=new Ground(g.number,g.uuid,g.host,g.identity,List.copyOf(rest),0,g.routed || intake!=null);
            if(belt){
                bundles.put(g.number,residual);transit.put(g.number,location);
                for(var remaining:rest)lines.put(remaining,residual);
            }else bind(residual);
        }
        return List.copyOf(out);
    }
}
