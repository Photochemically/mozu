package dev.expedition.bridge.content.wda;

import java.util.*;
import java.lang.ref.WeakReference;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.*;
import net.minecraftforge.items.*;
import net.minecraftforge.items.wrapper.InvWrapper;
import static dev.expedition.bridge.content.wda.GroundTrail.*;
import static dev.expedition.bridge.content.wda.RewardReceipts.*;
import static dev.expedition.bridge.content.wda.RewardReceipts.Action.*;

/** Observe actual hand-offs. Never call insert/extract, open a sealed inventory,
 * search by position for a disappeared stack, or pin a belt/chunk in memory. */
public final class Freight {
    final ExternalDraw draws=new ExternalDraw();
    final LiquidLinks liquids=new LiquidLinks();
    final HopperLots lots=new HopperLots();
    final FreightChunks chunks=new FreightChunks();
    final BasinFreight basins=new BasinFreight();
    final MillFreight mills=new MillFreight();
    final FreightMachines machines=new FreightMachines(this);
    record Ride(Ground g,WeakReference<ItemStack> original,WeakReference<ServerLevel> level){}
    private Attempt outlet;
    private record Link(Object source,Ride ride,Object next,ItemStack stack,BasinFreight.Slot prior,Action join){
        Link(Object source,Ride ride,Object next,ItemStack stack){this(source,ride,next,stack,null,null);}
    }
    void joining(Object source,ItemStack sent,BlockEntity tile,ItemStack added,BasinFreight.Slot prior){
        var ride=rides.get(source);
        if(ride==null||ride.original.get()!=sent||sent==added||!(tile.getLevel() instanceof ServerLevel level)
                ||level!=ride.level.get()||!GroundSensors.same(ride.g,sent,added.getCount()-prior.size()))return;
        switches.put(source,new Link(source,ride,added,added,prior,tile instanceof BasinFreight.Slots?JOIN:MILL_JOIN));
    }
    private Link copying;
    private final Map<Object,Link> switches=new IdentityHashMap<>();

    /** Starts only on the actual copy path (after filtering and simulation). */
    public static void copying(Object source,ItemStack stack,BlockEntity target){
        var f=NaturalBuildings.freight();if(f==null)return;
        f.copying=null;
        var ride=f.rides.get(source);
        if(ride==null){
            var offer=f.machines.offering(stack);
            if(offer==null)return;
            source=offer;ride=offer.ride;
        }
        var level=ride.level.get();if(level==null || target.getLevel()!=level)return;
        var d=NaturalBuildings.tracking(level);if(d==null || d.freight!=f)return;
        try{
            var r=d.rewards.receipts;var g=ride.g;
            f.switches.remove(source);
            if(r.trail.onBelt(g.number())!=g || !(source instanceof FreightMachines.Offer) && (ride.original.get()!=stack || !GroundSensors.same(g,stack,r.trail.count(g))))return;
            f.copying=new Link(source,ride,null,null);
        }catch(RuntimeException|LinkageError bad){GroundSensors.skipped(d);}
    }
    public static void accepted(Object token,ItemStack stack,ItemStack left){
        var f=NaturalBuildings.freight();if(f==null)return;
        var link=f.copying;f.copying=null;
        if(link==null || token!=link.next || stack!=link.stack || token==link.source || !left.isEmpty())return;
        if(link.source instanceof FreightMachines.Offer offer)offer.receive(token,stack);
        else f.switches.put(link.source,link);
    }
    // The default direct-input callback copies into the saw's private
    // inventory. Only bind after an empty remainder AND source removal.
    public static boolean sawCandidate(Object source,ItemStack sent){
        var f=NaturalBuildings.freight();
        return f!=null && (f.rides.containsKey(source)||f.machines.offering(sent)!=null);
    }
    public static void sawAccepted(Object source,ItemStack sent,BlockEntity saw,ItemStack actual){
        var f=NaturalBuildings.freight();
        if(f==null||!(saw.getLevel() instanceof ServerLevel level)||actual.isEmpty()||actual==sent)return;
        var d=NaturalBuildings.tracking(level);if(d==null||d.freight!=f)return;
        var offer=f.machines.offering(sent);
        var ride=offer==null?f.rides.get(source):offer.ride;
        if(ride==null||ride.level.get()!=level||f.rides.containsKey(actual))return;
        var g=ride.g;var r=d.rewards.receipts;
        try{
            if(r.trail.onBelt(g.number())!=g)return;
            int count=offer==null?r.trail.count(g):offer.count;
            if(!GroundSensors.same(g,sent,count)||!GroundSensors.same(g,actual,count))return;
            if(offer!=null)offer.receive(actual,actual);
            else if(ride.original.get()==sent)f.switches.put(source,new Link(source,ride,actual,actual));
        }catch(RuntimeException|LinkageError bad){GroundSensors.skipped(d);}
    }
    void acceptSaw(FreightMachines.Offer o){
        switches.put(o.sent,new Link(o.sent,o.ride,o.token,o.copy));
        switched(o.sent,ItemStack.EMPTY);
    }
    public static void switched(Object old,ItemStack remainder){
        var f=NaturalBuildings.freight();if(f==null)return;
        var link=f.switches.remove(old);
        if(link==null || !remainder.isEmpty() || f.rides.get(old)!=link.ride)return;
        var level=link.ride.level.get();if(level==null)return;
        var d=NaturalBuildings.tracking(level);if(d==null || d.freight!=f)return;
        var r=d.rewards.receipts;var g=link.ride.g;
        f.rides.remove(old);
        if(r.trail.onBelt(g.number())!=g)return;
        try{
            int count=r.trail.count(g);
            if(link.prior!=null){
                try{BasinFreight.join(d,level,g,link.prior,link.stack,link.join);}
                catch(RuntimeException|LinkageError uncertain){NativeTransfers.review(d,level,g.ref());}
                return;
            }
            if(f.rides.containsKey(link.next) || !GroundSensors.same(g,link.stack,count)){
                NativeTransfers.review(d,level,g.ref());return;
            }
            int id=r.size()+1;
            r.add(new Event(g.ref(),link.next instanceof ItemStack?FEED:SWITCH,0,level.getGameTime(),null,null,null,
                    new Motion(g.number(),id,count,0,host(level))));
            f.rides.put(link.next,new Ride(r.trail.onBelt(id),new WeakReference<>(link.stack),link.ride.level));
            d.rewardChanged();
        }catch(RuntimeException|LinkageError bad){GroundSensors.skipped(d);}
    }

    public static boolean watching(Object source){
        var f=NaturalBuildings.freight();return f!=null && f.rides.containsKey(source);
    }
    // Called only after Create scheduled both insertion and removal. Reject
    // loss, multiplication, extra outputs and a changed remainder. Product
    // material may change, value remains tied to the actual original units.
    public static void processed(Object old,ItemStack input,ItemStack before,Object product,ItemStack output,
                                 Object held,ItemStack rest,boolean verifiedQueue){
        var f=NaturalBuildings.freight();if(f==null)return;
        var ride=f.rides.remove(old);if(ride==null)return;
        var level=ride.level.get();if(level==null)return;
        var d=NaturalBuildings.tracking(level);if(d==null || d.freight!=f)return;
        var r=d.rewards.receipts;var g=ride.g;
        if(r.trail.onBelt(g.number())!=g)return;
        try{
            int count=r.trail.count(g),left=rest.getCount(),units=output.getCount();
            if(!verifiedQueue || ride.original.get()!=input || !GroundSensors.same(g,before,count)
                    || product==null || product==old || product==held || output.isEmpty() || units+left!=count
                    || g.plain()!=0 || f.rides.containsKey(product)
                    || held!=null && (held==old || f.rides.containsKey(held) || g.refs().size()!=1
                        || !GroundSensors.same(g,rest,left) || output==rest)){
                NativeTransfers.review(d,level,g.ref());return;
            }
            var identity=NativeTransfers.identity(output);
            if(identity.sizeInBytes()>8192 || g.identity().equals(identity)){
                NativeTransfers.review(d,level,g.ref());return;
            }
            int id=r.size()+1;
            r.add(new Event(g.ref(),PROCESS,0,level.getGameTime(),null,null,identity,
                    new Motion(g.number(),id,units,left,host(level))));
            f.rides.put(product,new Ride(r.trail.onBelt(id),new WeakReference<>(output),ride.level));
            if(left>0)f.rides.put(held,new Ride(g,new WeakReference<>(rest),ride.level));
            d.rewardChanged();
        }catch(RuntimeException|LinkageError bad){GroundSensors.skipped(d);}
    }
    public static void yielded(Object old,ItemStack input,ItemStack before,List<?> tokens,List<ItemStack> stacks){
        yieldBatch(old,input,before,tokens,stacks,null);
    }
    static void yieldBatch(Object old,ItemStack input,ItemStack before,List<?> tokens,List<ItemStack> stacks,ItemStack rest){
        var f=NaturalBuildings.freight();if(f==null)return;
        var ride=f.rides.remove(old);if(ride==null)return;
        var level=ride.level.get();if(level==null)return;
        var d=NaturalBuildings.tracking(level);if(d==null||d.freight!=f)return;
        var r=d.rewards.receipts;var g=ride.g;
        if(r.trail.onBelt(g.number())!=g)return;
        try{
            var unique=Collections.newSetFromMap(new IdentityHashMap<>());
            if(ride.original.get()!=input || !GroundSensors.same(g,before,r.trail.count(g))
                    || tokens.size()!=stacks.size() || tokens.isEmpty() || tokens.size()>16
                    || g.plain()!=0)throw new IllegalArgumentException();
            int left=rest==null?0:rest.getCount();
            if(rest!=null && (g.refs().size()!=1 || before.getCount()!=left+1
                    || left>0 && (rest!=input || !GroundSensors.same(g,rest,left))))throw new IllegalArgumentException();
            var outputs=new ArrayList<YieldPlan.Output>();
            for(int i=0;i<tokens.size();i++){
                Object token=tokens.get(i);ItemStack stack=stacks.get(i);
                if(token==null||token==old||!unique.add(token)||stack.isEmpty()||f.rides.containsKey(token))
                    throw new IllegalArgumentException();
                outputs.add(new YieldPlan.Output(NativeTransfers.identity(stack),stack.getCount()));
            }
            var plan=new YieldPlan(outputs);
            int id=r.size()+1;
            r.add(new Event(g.ref(),rest==null?YIELD:GRIND,0,level.getGameTime(),null,null,plan.save(),
                    new Motion(g.number(),id,r.trail.count(g)-left,left,g.host())));
            if(left>0)f.rides.put(old,ride);
            for(int i=0;i<tokens.size();i++)f.rides.put(tokens.get(i),
                    new Ride(r.trail.onBelt(YieldPlan.branch(id,i)),new WeakReference<>(stacks.get(i)),ride.level));
            d.rewardChanged();
        }catch(RuntimeException|LinkageError bad){NativeTransfers.review(d,level,g.ref());}
    }
    private record Ticket(int receipt,Ground ground,int slot,WeakReference<ItemStack> unit){}
    private final WeakHashMap<HopperBlockEntity,Ticket> tickets=new WeakHashMap<>();
    private Ticket ticket;
    private HopperBlockEntity origin;
    private Attempt outbound;
    private void closeDispatch(){origin=null;ticket=null;outbound=null;}
    void remember(ServerLevel l,HopperBlockEntity hopper,RewardReceipts book,Ground g){
        tickets.remove(hopper);
        if(book.trail.candidate(book.size())!=g || !visible(hopper,l))return;
        int occupied=-1;
        for(int i=0;i<hopper.getContainerSize();i++)if(!hopper.getItem(i).isEmpty()){
            if(occupied>=0 || !GroundSensors.same(g,hopper.getItem(i),1))return;
            occupied=i;
        }
        if(occupied>=0)tickets.put(hopper,new Ticket(book.size(),g,occupied,new WeakReference<>(hopper.getItem(occupied))));
    }
    public static void pushing(HopperBlockEntity source){
        if(!(source.getLevel() instanceof ServerLevel level))return;
        var d=NaturalBuildings.tracking(level);if(d==null)return;
        var f=d.freight;
        f.lots.begin(source,level);
        if(f.origin!=null){f.closeDispatch();return;}
        var t=f.tickets.get(source);if(t==null)return;
        try{
            if(!visible(source,level)||source.getItem(t.slot)!=t.unit.get()
                    || !GroundSensors.same(t.ground,source.getItem(t.slot),1)
                    || d.rewards.receipts.trail.candidate(t.receipt)!=t.ground){
                f.tickets.remove(source);return;
            }
            for(int i=0;i<source.getContainerSize();i++)if(i!=t.slot&&!source.getItem(i).isEmpty()){
                f.tickets.remove(source);return;
            }
            f.ticket=t;f.origin=source;
        }catch(RuntimeException|LinkageError bad){f.closeDispatch();GroundSensors.skipped(d);}
    }
    public static void sending(BlockEntity from,IItemHandler handler,ItemStack one){
        var f=NaturalBuildings.freight();if(f==null)return;
        f.lots.sending(from,handler,one);
        if(f.origin==null || f.origin!=from)return;
        try{
            if(f.outbound!=null || !GroundSensors.same(f.ticket.ground,one,1)){f.closeDispatch();return;}
            f.outbound=new Attempt(f.ticket.ground,one,DISPATCH);
            bind(f.outbound,handler,(ServerLevel)from.getLevel());
        }catch(RuntimeException|LinkageError bad){f.closeDispatch();}
    }
    public static void pushed(HopperBlockEntity source,boolean ok){
        var f=NaturalBuildings.freight();if(f==null)return;
        try{f.legacy(source,ok);}finally{f.lots.finish(source,ok);}
    }
    private void legacy(HopperBlockEntity source,boolean ok){
        var f=this;if(f.origin!=source)return;
        var p=f.outbound;var t=f.ticket;f.closeDispatch();
        if(!ok || p==null || !(source.getLevel() instanceof ServerLevel level))return;
        var d=NaturalBuildings.tracking(level);if(d==null || d.freight!=f)return;
        f.tickets.remove(source);
        try{
            var old=t.unit.get();
            if(old==null || !old.isEmpty() || !visible(source,level) || !source.getItem(t.slot).isEmpty()
                    || p.conflict || d.rewards.receipts.trail.candidate(t.receipt)!=t.ground)return;
            boolean belt=p.riding!=null && p.box==null && GroundSensors.same(p.g,p.original,1);
            boolean box=p.riding==null && p.box!=null && p.box!=source && visible(p.box,level)
                    && NativeTransfers.count(p.box,p.sample)==p.prior+1;
            if(!belt && !box)return;
            d.rewards.receipts.add(new Event(p.g.ref(),belt?DISPATCH:DELIVER,0,level.getGameTime(),null,null,null,
                    new Motion(t.receipt,0,1,0,host(level)),new Intake(host(level),1,0,1)));
            if(belt)f.rides.put(p.riding,new Ride(p.g,new WeakReference<>(p.original),new WeakReference<>(level)));
            d.rewardChanged();
        }catch(RuntimeException|LinkageError bad){GroundSensors.skipped(d);}
    }
    final WeakHashMap<Object,Ride> rides=new WeakHashMap<>();
    private final IdentityHashMap<ItemEntity,Attempt> attempts=new IdentityHashMap<>();
    private final IdentityHashMap<Object,ItemEntity> exits=new IdentityHashMap<>();
    private static final class Attempt {
        final Ground g; final ItemStack original,sample; final int size; final Action path;
        Object riding; RandomizableContainerBlockEntity box;int prior;
        boolean conflict,bound;
        Attempt(Ground g,ItemStack original,Action path){
            this.g=g;this.original=original;sample=original.copy();size=original.getCount();this.path=path;
        }
    }
    void endTick(){draws.reset();lots.endTick();basins.endTick();mills.endTick();machines.endTick();copying=null;switches.clear();attempts.clear();exits.clear();outlet=null;closeDispatch();}
    // Weak keys and weak stack/level handles only. During pause these
    // references are visible solely to the server-side controller writer.
    void pause(){endTick();tickets.clear();chunks.clear();liquids.clear();}
    void stop(){pause();basins.water.clear();lots.clear();machines.clear();rides.clear();}
    private static String host(ServerLevel level){return level.dimension().location().toString();}

    private static void begin(Entity entity,Action path){
        if(!(entity instanceof ItemEntity item) || !(item.level() instanceof ServerLevel level))return;
        var d=NaturalBuildings.tracking(level);if(d==null)return;
        var r=d.rewards.receipts;var g=r.ground(item.getUUID());if(g==null)return;
        try{
            if(!GroundSensors.matches(r,g,level,item)){NativeTransfers.review(d,level,g.ref());return;}
            var old=d.freight.attempts.putIfAbsent(item,new Attempt(g,item.getItem(),path));
            if(old!=null)old.conflict=true;
        }catch(RuntimeException|LinkageError bad){GroundSensors.skipped(d);}
    }
    static boolean basinEnter(ItemEntity item){
        begin(item,BASIN);
        var f=NaturalBuildings.freight();return f!=null&&f.attempts.containsKey(item);
    }
    public static void sawEnter(ItemEntity item){begin(item,SAW);}
    public static void crushEnter(ItemEntity item){begin(item,CRUSH);}
    static boolean millEnter(ItemEntity item){
        begin(item,MILL);
        var f=NaturalBuildings.freight();return f!=null&&f.attempts.containsKey(item);
    }
    public static void sawEntered(ItemEntity item,ItemStack loaded){sawEntered(item,loaded,null);}
    static void sawEntered(ItemEntity item,ItemStack loaded,BasinFreight.Slot prior){
        var f=NaturalBuildings.freight();if(f==null || !(item.level() instanceof ServerLevel level))return;
        var p=f.attempts.remove(item);if(p==null||p.path!=SAW&&p.path!=MILL&&p.path!=CRUSH&&p.path!=BASIN)return;
        var d=NaturalBuildings.tracking(level);if(d==null||d.freight!=f)return;
        var r=d.rewards.receipts;var g=p.g;
        if(r.ground(item.getUUID())!=g)return;
        try{
            if((p.path==MILL||p.path==BASIN) && !item.isRemoved() && !p.conflict && GroundSensors.same(g,item.getItem(),p.size))return;
            if(item.isRemoved()&&!p.conflict&&(p.path==BASIN||p.path==MILL)&&prior!=null&&prior.size()>0){
                try{BasinFreight.join(d,level,g,prior,loaded,p.path==MILL?MILL_JOIN:JOIN);}
                catch(RuntimeException|LinkageError uncertain){NativeTransfers.review(d,level,g.ref());}
                return;
            }
            if(!item.isRemoved() || p.conflict || f.rides.containsKey(loaded) || !GroundSensors.same(g,loaded,p.size)){
                NativeTransfers.review(d,level,g.ref());return;
            }
            r.add(new Event(g.ref(),p.path,0,level.getGameTime(),null,null,null,
                    new Motion(g.number(),0,p.size,0,host(level))));
            f.rides.put(loaded,new Ride(g,new WeakReference<>(loaded),new WeakReference<>(level)));
            d.rewardChanged();
        }catch(RuntimeException|LinkageError bad){GroundSensors.skipped(d);}
    }
    public static void direct(Entity entity){begin(entity,BELT);}
    public static void funnel(Entity entity){begin(entity,FUNNEL);}
    public static void engineering(ItemEntity item,IItemHandler handler){
        begin(item,ENGINEERING);target(item.getItem(),handler,ENGINEERING);
    }
    public static void funnelTarget(ItemStack stack,IItemHandler handler){
        var f=NaturalBuildings.freight();if(f==null)return;
        if(f.outlet!=null && !f.outlet.bound){
            var p=f.outlet;p.bound=true;
            try{
                var ride=f.rides.get(p.riding);
                if(ride==null || !ItemStack.isSameItemSameTags(stack,p.sample) || stack.isEmpty()
                        || stack.getCount()>p.size)p.conflict=true;
                else bind(p,handler,ride.level.get());
            }catch(RuntimeException|LinkageError bad){p.conflict=true;}
        }
        target(stack,handler,FUNNEL);
    }
    private static void bind(Attempt p,IItemHandler handler,ServerLevel level){
        if(level==null || handler==null || p.box!=null)return;
        var box=trackedBox(handler,level);
        if(box!=null){p.prior=NativeTransfers.count(box,p.sample);p.box=box;}
    }
    static RandomizableContainerBlockEntity trackedBox(IItemHandler handler,ServerLevel level){
        if(handler==null)return null;
        // Only unwrap known one-to-one Create views. Never query an unknown handler.
        for(int depth=0;depth<4 && handler instanceof HandlerPath.Layer link;depth++){
            String kind=HandlerPath.link(handler.getClass().getName());
            if(!"version".equals(kind)&&!"create".equals(kind))return null;
            var hop=link.expedition$route(0);
            if(hop==null || hop.index()!=0 || hop.handler()==null || hop.handler()==handler)return null;
            handler=hop.handler();
        }
        if(handler.getClass()!=InvWrapper.class
                || !(((InvWrapper)handler).getInv() instanceof RandomizableContainerBlockEntity box)
                || !visible(box,level))return null;
        return box;
    }
    private static void target(ItemStack stack,IItemHandler handler,Action path){
        var f=NaturalBuildings.freight();if(f==null||f.attempts.isEmpty())return;
        for(var pair:f.attempts.entrySet()){
            var p=pair.getValue();if(p.path!=path || p.original!=stack)continue;
            try{
                if(p.bound)p.conflict=true;
                else{p.bound=true;bind(p,handler,(ServerLevel)pair.getKey().level());}
            }catch(RuntimeException|LinkageError bad){p.conflict=true;}
        }
    }
    static boolean visible(RandomizableContainerBlockEntity box,ServerLevel level){
        var type=box.getClass();
        if(type!=HopperBlockEntity.class && type!=ChestBlockEntity.class && type!=TrappedChestBlockEntity.class
                && type!=BarrelBlockEntity.class && type!=DispenserBlockEntity.class && type!=DropperBlockEntity.class)return false;
        if(box.getLevel()!=level || box.isRemoved() || box.saveWithoutMetadata().contains("LootTable"))return false;
        var pos=box.getBlockPos();
        var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        return chunk!=null && chunk.getBlockEntities().get(pos)==box;
    }
    public static void queued(Object token,ItemStack stack,List<?> queue){
        var f=NaturalBuildings.freight();if(f==null)return;
        if(f.copying!=null){
            var link=f.copying;
            f.copying=link.next==null && !queue.isEmpty() && queue.get(queue.size()-1)==token
                    ?new Link(link.source,link.ride,token,stack):null;
        }
        f.lots.queued(token,stack,queue);
        if(f.outbound!=null && f.outbound.original==stack)f.bindRide(f.outbound,token,queue);
        if(!f.attempts.isEmpty())for(var p:f.attempts.values())if(p.original==stack)f.bindRide(p,token,queue);
    }
    private void bindRide(Attempt p,Object token,List<?> queue){
        if(p.riding!=null || queue.isEmpty() || queue.get(queue.size()-1)!=token || p.original.getCount()!=p.size
                || rides.containsKey(token))p.conflict=true;
        else p.riding=token;
    }
    public static void finish(Entity entity){
        if(!(entity instanceof ItemEntity item)||!(item.level() instanceof ServerLevel level))return;
        var d=NaturalBuildings.tracking(level);if(d==null)return;
        var f=d.freight;var p=f.attempts.remove(item);if(p==null)return;
        var r=d.rewards.receipts;var g=p.g;
        if(g!=r.ground(item.getUUID()))return;
        try{
            int left=item.isRemoved()?0:item.getItem().getCount();
            if(p.conflict || left>p.size || left==0&&!item.isRemoved() || left!=0&&(!GroundSensors.present(level,item)
                    || !GroundSensors.same(g,item.getItem(),left))){
                NativeTransfers.review(d,level,g.ref());return;
            }
            if(p.riding!=null && p.box==null && item.isRemoved() && GroundSensors.same(g,p.original,p.size)){
                r.add(new Event(g.ref(),BELT,0,level.getGameTime(),null,null,null,
                        new Motion(g.number(),0,p.size,0,host(level))));
                f.rides.put(p.riding,new Ride(g,new WeakReference<>(p.original),new WeakReference<>(level)));
                d.rewardChanged();return;
            }
            if(p.riding==null && p.box!=null && visible(p.box,level)){
                int n=RewardReceipts.delta(p.prior,NativeTransfers.count(p.box,p.sample),p.size,left);
                if(n>0){
                    r.withdraw(g,new Intake(host(level),p.size,left,n),p.path,null,level.getGameTime());
                    d.rewardChanged();return;
                }
                if(n<0){NativeTransfers.review(d,level,g.ref());return;}
            }
            if(p.riding!=null || left!=p.size)NativeTransfers.review(d,level,g.ref());
        }catch(RuntimeException|LinkageError bad){GroundSensors.skipped(d);}
    }
    // The belt funnel uses a copy and may replace token.stack after a partial
    // insert. Match the specific token and wait for its final remainder.
    public static void beforeOutlet(Object token,ItemStack stack){
        var f=NaturalBuildings.freight();if(f==null)return;
        var ride=f.rides.get(token);if(ride==null)return;
        var level=ride.level.get();if(level==null)return;
        var d=NaturalBuildings.tracking(level);if(d==null||d.freight!=f)return;
        var r=d.rewards.receipts;
        try{
            if(f.outlet!=null){
                if(f.outlet.riding!=token){f.outlet.conflict=true;return;}
                afterOutlet(token,stack);ride=f.rides.get(token);if(ride==null)return;
            }
            var g=ride.g;
            if(stack!=ride.original.get() || r.trail.onBelt(g.number())!=g
                    || !GroundSensors.same(g,stack,r.trail.count(g))){
                f.rides.remove(token);NativeTransfers.review(d,level,g.ref());return;
            }
            f.outlet=new Attempt(g,stack,BELT_FUNNEL);f.outlet.riding=token;
        }catch(RuntimeException|LinkageError bad){GroundSensors.skipped(d);}
    }
    public static void afterOutlet(Object token,ItemStack stack){
        var f=NaturalBuildings.freight();
        if(f==null || f.outlet==null || f.outlet.riding!=token)return;
        var p=f.outlet;f.outlet=null;
        var ride=f.rides.get(token);if(ride==null)return;
        var level=ride.level.get();if(level==null)return;
        var d=NaturalBuildings.tracking(level);if(d==null||d.freight!=f)return;
        var r=d.rewards.receipts;
        try{
            int left=stack.getCount();
            boolean unchanged=left==p.size && stack==p.original;
            boolean measured=p.box!=null && visible(p.box,level);
            int n=measured?RewardReceipts.delta(p.prior,NativeTransfers.count(p.box,p.sample),p.size,left):-1;
            if(!p.conflict && unchanged && (!measured || n==0))return;
            f.rides.remove(token);
            if(p.conflict || n<=0 || left!=0 && !GroundSensors.same(p.g,stack,left)){
                NativeTransfers.review(d,level,p.g.ref());return;
            }
            r.withdraw(p.g,new Intake(host(level),p.size,left,n),BELT_FUNNEL,null,level.getGameTime());
            var rest=r.trail.onBelt(p.g.number());
            if(rest!=null)f.rides.put(token,new Ride(rest,new WeakReference<>(stack),ride.level));
            d.rewardChanged();
        }catch(RuntimeException|LinkageError bad){f.rides.remove(token);GroundSensors.skipped(d);}
    }
    public static void preparing(Object token,ItemEntity entity){
        var f=NaturalBuildings.freight();
        if(f!=null && f.rides.containsKey(token))f.exits.put(token,entity);
    }
    public static void ejected(Object token,ItemStack stack){
        var f=NaturalBuildings.freight();if(f==null)return;
        var item=f.exits.remove(token);if(item==null || !(item.level() instanceof ServerLevel level))return;
        var d=NaturalBuildings.tracking(level);if(d==null || d.freight!=f)return;
        var ride=f.rides.remove(token);if(ride==null)return;
        var r=d.rewards.receipts;var g=ride.g;
        if(!r.trail.travelling(g.number()))return;
        try{
            int size=r.trail.count(g);
            if(stack!=ride.original.get() || !host(level).equals(g.host()) || item.getItem()!=stack
                    || !GroundSensors.present(level,item) || !GroundSensors.same(g,stack,size)){
                NativeTransfers.review(d,level,g.ref());return;
            }
            r.add(new Event(g.ref(),EJECT,0,level.getGameTime(),null,item.getUUID(),null,
                    new Motion(g.number(),0,size,0,host(level))));d.rewardChanged();
        }catch(RuntimeException|LinkageError bad){GroundSensors.skipped(d);}
    }
}
