package dev.expedition.bridge.content.wda;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.*;
import net.minecraftforge.items.IItemHandler;
import org.apache.commons.lang3.tuple.Pair;
import java.lang.ref.WeakReference;
import java.util.*;
import static dev.expedition.bridge.content.wda.RewardReceipts.*;
import static dev.expedition.bridge.content.wda.RewardReceipts.Action.*;

/** Observe only. No extraction, insertion, recipe evaluation or chunk load.
 * A successful simulation cannot become a receipt. All evidence is local
 * to the active survey and discarded at the end of its server tick. */
public final class BasinFreight {
    public interface Machine {}
    final BasinWater water=new BasinWater();
    public interface Slots {
        net.minecraftforge.fluids.capability.IFluidHandler expedition$fluids();
        IItemHandler expedition$inputs();
        IItemHandler expedition$outputs();
        List<ItemStack> expedition$overflow();
        boolean expedition$handles(IItemHandler candidate);
        net.minecraft.core.BlockPos expedition$sideTarget();
    }
    private final Map<Object,Snapshot> feeds=new IdentityHashMap<>();
    private final Map<BlockEntity,Process> processing=new IdentityHashMap<>();
    private final Map<HopperBlockEntity,Pull> pulls=new IdentityHashMap<>();
    private final Map<BlockEntity,BasinOutlet> outlets=new IdentityHashMap<>();
    void endTick(){water.endTick();feeds.clear();processing.clear();pulls.clear();outlets.clear();}
    public static void sending(BlockEntity tile,IItemHandler target){
        var f=NaturalBuildings.freight();
        if(f==null||!(tile instanceof Slots b)||!(tile.getLevel() instanceof ServerLevel level))return;
        f.basins.outlets.remove(tile);
        try{
            var stacks=b.expedition$overflow();
            if(stacks.isEmpty()||stacks.size()>64||stacks.stream().noneMatch(f.rides::containsKey))return;
            var pos=b.expedition$sideTarget();
            var chunk=pos==null?null:level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
            var other=chunk==null?null:chunk.getBlockEntities().get(pos);
            BasinOutlet.Next next=null;
            if(other instanceof Slots receiver&&!other.isRemoved()&&receiver.expedition$handles(target))
                next=new BasinOutlet.Next(other,target,new Snapshot(f,receiver.expedition$inputs()));
            f.basins.outlets.put(tile,new BasinOutlet(f,stacks,Freight.trackedBox(target,level),next));
        }catch(RuntimeException|LinkageError bad){f.basins.outlets.remove(tile);}
    }
    public static void sent(BlockEntity tile){
        var f=NaturalBuildings.freight();if(f==null)return;
        var out=f.basins.outlets.remove(tile);
        if(out!=null&&tile instanceof Slots b&&tile.getLevel() instanceof ServerLevel level)
            out.finish(f,level,b.expedition$overflow());
    }
    private static void require(boolean ok){
        if(!ok)throw new IllegalArgumentException("Unproven machine transfer");
    }
    record Slot(int index,ItemStack original,ItemStack before,Freight.Ride ride){
        int size(){return before.getCount();}
        int delta(ItemStack now){
            if(!before.isEmpty()&&!now.isEmpty())require(ItemStack.isSameItemSameTags(before,now));
            return now.getCount()-size();
        }
        GroundTrail.Ground verify(BuildingDiscovery d,ServerLevel level){
            require(ride!=null&&ride.original().get()==original&&ride.level().get()==level
                    &&d.freight.rides.get(original)==ride);
            var g=ride.g();var trail=d.rewards.receipts.trail;
            require(trail.onBelt(g.number())==g&&g.plain()==0&&g.refs().size()==1
                    &&GroundSensors.same(g,before,trail.count(g))&&g.host().equals(level.dimension().location().toString()));
            return g;
        }
    }
    static final class Snapshot {
        final IItemHandler inv;
        final List<Slot> slots=new ArrayList<>();
        Snapshot(Freight f,IItemHandler inv){
            this.inv=inv;
            require(inv.getSlots()>0&&inv.getSlots()<=64);
            for(int i=0;i<inv.getSlots();i++){
                var original=inv.getStackInSlot(i);
                slots.add(new Slot(i,original,original.copy(),f.rides.get(original)));
            }
        }
        ItemStack now(Slot s){return inv.getStackInSlot(s.index);}
        Slot growth(){
            Slot added=null;
            for(var s:slots){
                var stack=now(s);
                if(ItemStack.matches(s.before,stack))continue;
                if(added!=null||stack.getCount()<=s.size()
                        ||s.size()!=0&&!ItemStack.isSameItemSameTags(s.before,stack))return null;
                added=s;
            }
            return added;
        }
    }
    static void join(BuildingDiscovery d,ServerLevel level,GroundTrail.Ground incoming,Slot prior,ItemStack live,Action action){
        var f=d.freight;var r=d.rewards.receipts;var old=prior.verify(d,level);
        int n=r.trail.count(incoming);
        require(old!=incoming&&prior.size()>0&&live.getCount()<=live.getMaxStackSize()
                &&(live==prior.original||!f.rides.containsKey(live))
                &&GroundSensors.same(incoming,live,prior.size()+n));
        r.add(new Event(incoming.ref(),action,0,level.getGameTime(),null,null,null,
                new GroundTrail.Motion(incoming.number(),old.number(),n,prior.size(),incoming.host())));
        f.rides.remove(prior.original);
        f.rides.put(live,new Freight.Ride(r.trail.onBelt(r.size()),new WeakReference<>(live),prior.ride.level()));
        d.rewardChanged();
    }
    static boolean tracked(Freight f,IItemHandler inv){
        if(inv.getSlots()>64)return false;
        for(int i=0;i<inv.getSlots();i++)if(f.rides.containsKey(inv.getStackInSlot(i)))return true;
        return false;
    }
    public static void enter(ItemEntity drop,IItemHandler input){
        var f=NaturalBuildings.freight();
        if(f==null||!Freight.basinEnter(drop))return;
        f.basins.feeds.put(drop,new Snapshot(f,input));
    }
    public static void millEnter(ItemEntity drop,IItemHandler input){
        var f=NaturalBuildings.freight();if(f==null||!Freight.millEnter(drop))return;
        f.basins.feeds.put(drop,new Snapshot(f,input));
    }
    public static void entered(ItemEntity drop){
        var f=NaturalBuildings.freight();if(f==null)return;
        var saved=f.basins.feeds.remove(drop);
        if(saved!=null){
            var slot=saved.growth();
            Freight.sawEntered(drop,slot==null?ItemStack.EMPTY:saved.now(slot),slot);
        }
    }
    public static void receiving(Object token,IItemHandler input){
        var f=NaturalBuildings.freight();if(f!=null)f.basins.feeds.put(token,new Snapshot(f,input));
    }
    public static void received(Object token,ItemStack sent,BlockEntity tile,IItemHandler input){
        var f=NaturalBuildings.freight();if(f==null)return;
        var saved=f.basins.feeds.remove(token);
        if(saved!=null&&saved.inv==input){
            var slot=saved.growth();
            if(slot!=null&&slot.size()>0)f.joining(token,sent,tile,saved.now(slot),slot);
            else if(slot!=null)Freight.sawAccepted(token,sent,tile,saved.now(slot));
        }
    }
    public static boolean observing(){return NaturalBuildings.freight()!=null;}
    public static void start(BlockEntity tile,boolean liquid,int required,String recipe){
        var f=NaturalBuildings.freight();
        if(f==null||!(tile instanceof Slots b))return;
        var map=f.basins.processing;
        if(map.remove(tile)!=null)return;
        if(!tracked(f,b.expedition$inputs())&&!tracked(f,b.expedition$outputs()))return;
        var p=new Process(f,b.expedition$inputs(),b.expedition$outputs());
        p.side=b.expedition$overflow();
        if(liquid)p.debit=f.basins.water.take(tile,b,required,recipe);
        p.blocked=(liquid&&p.debit==null)||!p.side.isEmpty();map.put(tile,p);
    }
    public static void accepted(BlockEntity tile,List<ItemStack> actual,boolean fluid,boolean ok){
        var f=NaturalBuildings.freight();if(f==null)return;
        var p=f.basins.processing.get(tile);if(p==null)return;
        if(fluid||!ok||p.actual!=null||actual.size()>64){p.blocked=true;return;}
        p.actual=actual.stream().filter(s->!s.isEmpty()).map(ItemStack::copy).toList();
    }
    public static void finish(BlockEntity tile,boolean ok){
        var f=NaturalBuildings.freight();if(f==null)return;
        var p=f.basins.processing.remove(tile);
        if(p!=null){
            if(p.debit!=null&&!p.debit.consumed())p.blocked=true;
            p.post(MIX,ok);
        }
    }
    static Process grinding(IItemHandler input,IItemHandler output){
        var f=NaturalBuildings.freight();
        return f==null||!tracked(f,input)?null:new Process(f,input,output);
    }
    private record Change(Slot slot,ItemStack live,int units){}
    static final class Process {
        final Freight owner;
        final Snapshot in,out;
        BasinWater.Debit debit;
        boolean blocked;
        List<ItemStack> actual,side;
        Process(Freight f,IItemHandler input,IItemHandler output){
            owner=f;in=new Snapshot(f,input);out=new Snapshot(f,output);
        }
        private void verifyRoll(List<Change> produced){
            require(!blocked&&actual!=null&&!actual.isEmpty());
            // Check the real returned list against the net additions, including
            // rolls which were combined into one slot. Do not reroll the recipe.
            int[] left=actual.stream().mapToInt(ItemStack::getCount).toArray();
            for(var row:produced){
                int n=row.units;
                for(int i=0;i<left.length&&n>0;i++)if(ItemStack.isSameItemSameTags(actual.get(i),row.live)){
                    int amount=Math.min(n,left[i]);n-=amount;left[i]-=amount;
                }
                require(n==0);
            }
            require(Arrays.stream(left).sum()==0);
        }
        private void changes(Snapshot snap,boolean input,List<Change> result){
            for(var s:snap.slots){
                var now=snap.now(s);int n=s.delta(now)*(input?-1:1);
                if(n==0)continue;
                require(n>0);
                result.add(new Change(s,now,n));
            }
        }
        void post(Action kind,boolean ok){
            if(NaturalBuildings.freight()!=owner)return;
            var spent=new ArrayList<Change>();var made=new ArrayList<Change>();
            try{
                changes(in,true,spent);changes(out,false,made);
                if(side!=null&&!blocked&&!side.isEmpty()){
                    require(made.isEmpty()&&side.size()<=16);
                    for(var item:side){
                        require(!item.isEmpty()&&!owner.rides.containsKey(item));
                        made.add(new Change(new Slot(-1,ItemStack.EMPTY,ItemStack.EMPTY,null),item,item.getCount()));
                    }
                }
                if(spent.isEmpty()&&made.isEmpty())return;
                require(ok&&!spent.isEmpty()&&!made.isEmpty());
                if(kind==MIX)verifyRoll(made);
                var initial=spent.get(0).slot;require(initial.ride!=null);
                var level=initial.ride.level().get();require(level!=null);
                var d=NaturalBuildings.tracking(level);require(d!=null&&d.freight==owner);
                var r=d.rewards.receipts;
                var inputs=new ArrayList<MixPlan.Debit>();var products=new ArrayList<YieldPlan.Output>();
                var prior=new ArrayList<Integer>();var live=Collections.newSetFromMap(new IdentityHashMap<ItemStack,Boolean>());
                for(var change:spent){
                    var s=change.slot;var g=s.verify(d,level);
                    inputs.add(new MixPlan.Debit(g.number(),change.units));
                    if(!change.live.isEmpty())require(live.add(change.live)&&(change.live==s.original||!owner.rides.containsKey(change.live)));
                }
                for(var change:made){
                    var s=change.slot;
                    require(live.add(change.live)&&(change.live==s.original||!owner.rides.containsKey(change.live)));
                    prior.add(s.before.isEmpty()?0:s.verify(d,level).number());
                    products.add(new YieldPlan.Output(NativeTransfers.identity(change.live),change.units));
                }
                var plan=new MixPlan(inputs,new YieldPlan(products),prior,debit!=null&&debit.water(),
                        debit==null?null:debit.lava(),debit==null||debit.classic()?null:debit.bill());
                int branch=r.size()+1;var g=initial.ride.g();var first=spent.get(0);
                r.add(new Event(g.ref(),kind,0,level.getGameTime(),null,null,plan.save(),
                        new GroundTrail.Motion(g.number(),branch,first.units,first.live.getCount(),g.host())));
                if(debit!=null)debit.posted(owner.basins.water,branch);
                for(var change:spent){
                    owner.rides.remove(change.slot.original);
                    if(!change.live.isEmpty())owner.rides.put(change.live,new Freight.Ride(change.slot.ride.g(),
                            new WeakReference<>(change.live),initial.ride.level()));
                }
                for(int i=0;i<made.size();i++){
                    var change=made.get(i);
                    if(!change.slot.before.isEmpty())owner.rides.remove(change.slot.original);
                    owner.rides.put(change.live,new Freight.Ride(r.trail.onBelt(YieldPlan.branch(branch,i)),
                            new WeakReference<>(change.live),initial.ride.level()));
                }
                d.rewardChanged();
            }catch(RuntimeException|LinkageError uncertain){
                quarantine(in);quarantine(out);
            }
        }
        private void quarantine(Snapshot snap){
            for(var s:snap.slots)if(s.ride!=null)try{
                if(ItemStack.matches(s.before,snap.now(s))&&s.original==snap.now(s))continue;
                var level=s.ride.level().get();if(level==null)continue;
                var d=NaturalBuildings.tracking(level);
                if(d!=null&&owner.rides.remove(s.original,s.ride)
                        &&d.rewards.receipts.trail.onBelt(s.ride.g().number())==s.ride.g())
                    NativeTransfers.review(d,level,s.ride.g().ref());
            }catch(RuntimeException|LinkageError ignored){owner.rides.remove(s.original);}
        }
    }
    private record Pull(BlockEntity tile,Snapshot view,int[] before,HopperLots.View hopper){}
    public static void pulling(Object hopper,Pair<?,?> pair){
        var f=NaturalBuildings.freight();
        if(f==null||!(hopper instanceof HopperBlockEntity h)||!(h.getLevel() instanceof ServerLevel l))return;
        f.basins.pulls.remove(h);
        if(!(pair.getValue() instanceof BlockEntity tile)||!(tile instanceof Machine)||tile.getLevel()!=l||tile.isRemoved()
                ||!(pair.getKey() instanceof IItemHandler inv))return;
        try{
            if(!tracked(f,inv)||!Freight.visible(h,l))return;
            var snap=new Snapshot(f,inv);int[] before=new int[inv.getSlots()];
            for(var s:snap.slots)if(s.ride!=null)before[s.index]=NativeTransfers.count(h,s.before);
            f.basins.pulls.put(h,new Pull(tile,snap,before,new HopperLots.View(h)));
        }catch(RuntimeException|LinkageError ignored){f.basins.pulls.remove(h);}
    }
    public static void pulled(Object hopper,Pair<?,?> pair,boolean success){
        var f=NaturalBuildings.freight();if(f==null||!(hopper instanceof HopperBlockEntity h))return;
        var p=f.basins.pulls.remove(h);
        if(p==null||!success||pair.getKey()!=p.view.inv||pair.getValue()!=p.tile
                ||!(h.getLevel() instanceof ServerLevel l)||p.tile.getLevel()!=l||p.tile.isRemoved())return;
        var d=NaturalBuildings.tracking(l);if(d==null||d.freight!=f)return;
        try{
            if(!Freight.visible(h,l))return;
            Slot taken=null;
            for(var s:p.view.slots){
                int delta=s.delta(p.view.now(s));
                if(delta==0)continue;
                require(taken==null&&delta==-1);taken=s;
            }
            if(taken==null||taken.ride==null)return;
            var g=taken.verify(d,l);var rest=p.view.now(taken);var r=d.rewards.receipts;
            require(RewardReceipts.delta(p.before[taken.index],NativeTransfers.count(h,taken.before),taken.size(),rest.getCount())==1);
            require(rest.isEmpty()||rest==taken.original||!f.rides.containsKey(rest));
            r.withdraw(g,new GroundTrail.Intake(g.host(),taken.size(),rest.getCount(),1),PULL,null,l.getGameTime());
            f.lots.arrive(h,p.hopper,r,g,1);
            f.rides.remove(taken.original);
            if(!rest.isEmpty())f.rides.put(rest,new Freight.Ride(r.trail.onBelt(g.number()),new WeakReference<>(rest),taken.ride.level()));
            d.rewardChanged();
        }catch(RuntimeException|LinkageError bad){GroundSensors.skipped(d);}
    }
}
