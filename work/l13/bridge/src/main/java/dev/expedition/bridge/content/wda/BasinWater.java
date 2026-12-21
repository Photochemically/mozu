package dev.expedition.bridge.content.wda;

import java.lang.ref.WeakReference;
import java.util.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.material.Fluids;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.IFluidHandler;

import net.minecraft.server.level.ServerLevel;
import static dev.expedition.bridge.content.wda.FluidBill.*;

/** One witness per physical input tank. No speculative fill or extraction.
 * The deployed Create basin exposes two outputs followed by two inputs. */
public final class BasinWater {
    public static final String DOUGH="create:mixing/dough_by_mixing";
    record Mark(int slot,WeakReference<FluidStack> live,Lot lot){
        boolean matches(IFluidHandler store){
            var s=live.get();return s!=null&&store.getFluidInTank(slot)==s
                    &&lot.fluid().equals(kind(s))&&lot.amount()==s.getAmount();
        }
    }
    // A value never owns its weak key. These maps live only with the survey.
    final Map<IFluidHandler,Map<Integer,Mark>> ready=new WeakHashMap<>();
    private final Map<BlockEntity,Fill> pending=new IdentityHashMap<>();
    void endTick(){pending.clear();}
    void clear(){pending.clear();ready.clear();}
    static String kind(FluidStack s){
        if(s==null||s.isEmpty()||s.hasTag())return null;
        return s.getFluid()==Fluids.WATER?WATER:s.getFluid()==Fluids.LAVA?LAVA:null;
    }
    static boolean basin(IFluidHandler store){
        return store!=null&&store.getClass().getName().equals("com.simibubi.create.foundation.fluid.CombinedTankWrapper")
                &&store.getTanks()==4;
    }
    private static boolean plain(ItemStack stack,Item item){
        return stack.is(item)&&stack.getCount()==1&&!stack.hasTag();
    }
    private record View(FluidStack stack,int amount,String fluid){
        View(FluidStack s){this(s,s.getAmount(),kind(s));}
        boolean same(FluidStack now){
            return amount==0?now.isEmpty():now==stack&&fluid!=null&&fluid.equals(kind(now))&&amount==now.getAmount();
        }
    }
    private record Fill(Player player,InteractionHand hand,Inlet inlet){}
    public static void begin(BlockEntity tile,ItemStack held,Player player,InteractionHand hand){
        if(!(player instanceof ServerPlayer)||!(tile instanceof BasinFreight.Slots slots))return;
        var f=NaturalBuildings.freight();if(f==null)return;
        var w=f.basins.water;
        if(w.pending.remove(tile)!=null||player.isCreative()||player.isSpectator()||tile.isRemoved()
                ||tile.getLevel()!=player.level()||held!=player.getItemInHand(hand))return;
        String kind=plain(held,Items.LAVA_BUCKET)?LAVA:plain(held,Items.WATER_BUCKET)?WATER:null;
        if(kind==null)return;
        try{
            var store=slots.expedition$fluids();
            if(basin(store))w.pending.put(tile,new Fill(player,hand,new Inlet(w,store,kind,true)));
        }catch(RuntimeException|LinkageError ignored){}
    }
    public static void filled(BlockEntity tile,Player player,InteractionHand hand){
        if(!(player instanceof ServerPlayer)||!(tile instanceof BasinFreight.Slots slots))return;
        var f=NaturalBuildings.freight();if(f==null)return;
        var fill=f.basins.water.pending.remove(tile);
        if(fill==null||fill.player!=player||fill.hand!=hand||!plain(player.getItemInHand(hand),Items.BUCKET))return;
        try{
            if(!tile.isRemoved()&&fill.inlet.store==slots.expedition$fluids())fill.inlet.accept(1000);
        }catch(RuntimeException|LinkageError ignored){}
    }
    public static final class Inlet {
        private final BasinWater owner;
        private final IFluidHandler store;
        private final String fluid;
        private final boolean hand;
        private final View[] before=new View[4];
        Inlet(BasinWater owner,IFluidHandler store,String fluid,boolean hand){
            this.owner=owner;this.store=store;this.fluid=fluid;this.hand=hand;
            for(int i=0;i<4;i++)before[i]=new View(store.getFluidInTank(i));
        }
        void accept(int actual){accept(actual,false);}
        void accept(int actual,boolean ie){
            if(actual<=0||actual>1000)return;
            int changed=-1;
            for(int i=0;i<4;i++){
                var now=store.getFluidInTank(i);var was=before[i];
                if(was.same(now))continue;
                if(i<2||changed!=-1||!fluid.equals(kind(now))||now.getAmount()!=was.amount+actual
                        ||was.amount>0&&(hand||!fluid.equals(was.fluid)||now!=was.stack))return;
                changed=i;
            }
            if(changed<0)return;
            var marks=owner.ready.computeIfAbsent(store,key->new HashMap<>());
            var old=marks.remove(changed);var was=before[changed];
            Lot lot;
            if(was.amount==0)lot=hand?Lot.hand(fluid):ie?Lot.engineering(fluid,actual):Lot.pipe(fluid,actual);
            else{
                if(old==null||old.live.get()!=was.stack||old.lot.amount()!=was.amount||!old.lot.fluid().equals(was.fluid))return;
                lot=old.lot.topUp(actual,ie);
            }
            marks.put(changed,new Mark(changed,new WeakReference<>(store.getFluidInTank(changed)),lot));
        }
    }
    // The pipe's executed drain is a finite allowance shared by all its
    // destinations. The simulation pass never creates a source or an inlet.
    public static final class Pump {
        // Identify only the last hop. An IE pump feeding an IE pipe is
        // counted once, at the actual basin. Never probe a foreign handler.
        public static int engineering(IFluidHandler target,FluidStack stack,IFluidHandler.FluidAction action){
            Inlet inlet=null;int limit=0;
            try{
                if(action.execute()){
                    var f=NaturalBuildings.freight();
                    if(f!=null&&basin(target)){
                        String fluid=kind(stack);limit=stack.getAmount();
                        if(fluid!=null)inlet=new Inlet(f.basins.water,target,fluid,false);
                    }
                }
            }catch(RuntimeException|LinkageError ignored){}
            int n=target.fill(stack,action);
            if(inlet!=null&&n>0&&n<=limit)try{inlet.accept(n,true);}
            catch(RuntimeException|LinkageError ignored){}
            return n;
        }
        private final BasinWater owner;
        private final String fluid;
        private int remaining;
        private Pump(BasinWater w,String kind,int n){owner=w;fluid=kind;remaining=n;}
        public static Pump drained(net.minecraft.world.level.Level world,FluidStack actual,IFluidHandler.FluidAction action){
            try{
                if(!action.execute()||!(world instanceof ServerLevel l))return null;
                var d=NaturalBuildings.tracking(l);if(d==null)return null;
                String kind=kind(actual);return kind==null?null:new Pump(d.freight.basins.water,kind,actual.getAmount());
            }catch(RuntimeException|LinkageError ignored){return null;}
        }
        public Inlet before(IFluidHandler target,FluidStack offered){
            try{
                if(remaining>0&&fluid.equals(kind(offered))&&basin(target))return new Inlet(owner,target,fluid,false);
            }catch(RuntimeException|LinkageError ignored){}
            return null;
        }
        public void after(Inlet inlet,int accepted){
            if(accepted<0||accepted>remaining){remaining=0;return;}
            remaining-=accepted;
            try{if(inlet!=null&&accepted>0)inlet.accept(accepted);}
            catch(RuntimeException|LinkageError ignored){}
        }
    }
    record Debit(IFluidHandler store,BlockEntity tile,List<Mark> marks,FluidBill bill,View[] before){
        boolean consumed(){
            try{
                if(tile.isRemoved()||!(tile instanceof BasinFreight.Slots b)||store!=b.expedition$fluids())return false;
                for(int slot=0;slot<4;slot++){
                    var now=store.getFluidInTank(slot);var was=before[slot];
                    int used=0;
                    for(int i=0;i<marks.size();i++)if(marks.get(i).slot==slot)used=bill.doses().get(i).used();
                    if(used==0){if(!was.same(now))return false;continue;}
                    int left=was.amount-used;
                    if(was.stack.getAmount()!=left)return false;
                    if(left==0?!now.isEmpty():now!=was.stack||!was.fluid.equals(kind(now)))return false;
                }
                return true;
            }catch(RuntimeException|LinkageError bad){return false;}
        }
        void posted(BasinWater observer,int event){
            for(int i=0;i<marks.size();i++){
                var m=marks.get(i);var lot=bill.doses().get(i).remaining(event);
                if(lot==null)continue;
                var next=new Mark(m.slot,m.live,lot);
                if(next.matches(store))observer.ready.computeIfAbsent(store,k->new HashMap<>()).put(m.slot,next);
            }
            tile.setChanged();
        }
        // Retain the public names of the original hand-only witnesses.
        boolean classic(){
            if(marks.size()!=1)return false;
            var l=marks.get(0).lot;return !l.restored()&&l.amount()==l.hand()&&l.amount()%100==0;
        }
        boolean water(){return classic()&&DOUGH.equals(bill.recipe());}
        LavaUse lava(){
            if(!classic()||water())return null;
            var l=marks.get(0).lot;return new LavaUse(bill.recipe(),l.amount(),l.previous());
        }
    }
    Debit take(BlockEntity tile,BasinFreight.Slots slots,int required,String recipe){
        if(tile.isRemoved()||required<=0)return null;
        try{
            var store=slots.expedition$fluids();if(!basin(store))return null;
            var state=ready.get(store);if(state==null)return null;
            var marks=new ArrayList<Mark>();var doses=new ArrayList<Dose>();var before=new View[4];
            var seen=new HashSet<String>();int sum=0;
            for(int i=0;i<4;i++){
                var s=store.getFluidInTank(i);before[i]=new View(s);
                if(s.isEmpty())continue;
                var name=kind(s);
                if(i<2||name==null||!seen.add(name))return null;
                int n=need(recipe,name);if(n==0)continue;
                var mark=state.get(i);if(mark==null||!mark.matches(store))return null;
                marks.add(mark);doses.add(new Dose(mark.lot,n));sum+=n;
            }
            if(required!=sum)return null;
            var bill=new FluidBill(recipe,doses);
            for(var m:marks)state.remove(m.slot);
            return new Debit(store,tile,marks,bill,before);
        }catch(RuntimeException|LinkageError bad){return null;}
    }
}
