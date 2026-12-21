package dev.expedition.bridge.content.wda;

import java.lang.ref.WeakReference;
import java.util.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.registries.ForgeRegistries;
import com.simibubi.create.foundation.blockEntity.behaviour.fluid.SmartFluidTankBehaviour;
import static dev.expedition.bridge.content.wda.LiquidJournal.*;

/** Machine-bound evidence only. Distinguish an actual one-fluid pipe path
 * from merely seeing the same type of bottle elsewhere. */
public final class LiquidLinks {
    private record Lot(int event,Route route,int n,WeakReference<FluidStack> fluid){
        Lot(int id,Route r,FluidStack stack){this(id,r,stack.getAmount(),new WeakReference<>(stack));}
        boolean live(FluidStack stack){return stack==fluid.get()&&stack.getAmount()==n&&is(stack,route.liquid);}
    }
    private final Map<IFluidHandler,Lot> drains=new WeakHashMap<>(),spouts=new WeakHashMap<>(),ovens=new WeakHashMap<>();
    void clear(){drains.clear();spouts.clear();ovens.clear();}
    static String item(ItemStack s){
        return s==null||s.isEmpty()||s.hasTag()?"":String.valueOf(ForgeRegistries.ITEMS.getKey(s.getItem()));
    }
    static boolean is(FluidStack f,String id){
        return !f.isEmpty()&&!f.hasTag()&&id.equals(String.valueOf(ForgeRegistries.FLUIDS.getKey(f.getFluid())));
    }
    static int record(BuildingDiscovery run,Row row){
        if(!run.observing()||!run.witnessed||run.liquids.full())return 0;
        int id=run.liquids.add(row);run.rewardChanged();return id;
    }
    void oven(BuildingDiscovery run,String host,IFluidHandler tank,Route route,Step step,FluidStack old,int before,FluidStack now){
        var last=ovens.remove(tank);int previous=0;
        if(last!=null&&last.fluid.get()==old&&before==last.n&&before>0)previous=last.event;
        int id=record(run,new Row(step,route,host,before,now.getAmount(),previous));
        if(id>0&&!now.isEmpty())ovens.put(tank,new Lot(id,route,now));
    }
    public static final class Empty {
        private final Route route;
        private final int before;
        private final FluidStack original;
        private Empty(Route r,FluidStack f){route=r;original=f;before=f.getAmount();}
        public static Empty before(BlockEntity tile,SmartFluidTankBehaviour tank,ItemStack in){
            try{
                if(!(tile.getLevel() instanceof ServerLevel level)||NaturalBuildings.tracking(level)==null
                        ||in==null||in.getCount()!=1)return null;
                var prior=tank.getPrimaryHandler().getFluid();String key=item(in);
                for(var route:Route.values())if(!route.solid()&&route!=Route.OAK&&route.input.equals(key)
                        &&(prior.isEmpty()||is(prior,route.liquid)))return new Empty(route,prior);
            }catch(RuntimeException|LinkageError ignored){}
            return null;
        }
        public void finish(BlockEntity tile,SmartFluidTankBehaviour tank,ItemStack out){
            try{
                if(!(tile.getLevel() instanceof ServerLevel level)||tile.isRemoved())return;
                var d=NaturalBuildings.tracking(level);if(d==null)return;
                var cap=tank.getCapability().orElse(null);if(cap==null)return;
                var map=d.freight.liquids.drains;map.remove(cap);
                var now=tank.getPrimaryHandler().getFluid();
                if(out==null||out.getCount()!=1||!route.output.equals(item(out))||!is(now,route.liquid)
                        ||before!=0&&original!=now||now.getAmount()-before!=route.mb||cap.getFluidInTank(0)!=now)return;
                int id=record(d,new Row(Step.EMPTY,route,level.dimension().location().toString(),before,now.getAmount(),0));
                if(id>0&&before==0)map.put(cap,new Lot(id,route,now));
            }catch(RuntimeException|LinkageError ignored){}
        }
    }
    // An executed drain can be split among destinations. Only an unchanged
    // original stack and actual decrements consume the source's allowance.
    public static final class Transfer {
        private final LiquidLinks owner;
        private final Lot source;
        private int remaining;
        private Transfer(LiquidLinks owner,Lot src,int taken){this.owner=owner;source=src;remaining=taken;}
        public static Transfer start(net.minecraft.world.level.Level world,IFluidHandler from,IFluidHandler.FluidAction action){
            try{
                if(!action.execute()||!(world instanceof ServerLevel level))return null;
                var d=NaturalBuildings.tracking(level);if(d==null)return null;
                var links=d.freight.liquids;if(links.drains.isEmpty())return null;
                var src=links.drains.get(from);if(src==null||!src.live(from.getFluidInTank(0)))return null;
                return new Transfer(links,src,0);
            }catch(RuntimeException|LinkageError bad){return null;}
        }
        public void drained(IFluidHandler from,FluidStack actual){
            try{
                if(actual.isEmpty()||!owner.drains.remove(from,source)||!is(actual,source.route.liquid))return;
                var rest=from.getFluidInTank(0);int taken=actual.getAmount();
                if(taken<=0||source.n!=taken+rest.getAmount())return;
                if(!rest.isEmpty()){
                    if(rest!=source.fluid.get()||!is(rest,source.route.liquid))return;
                    owner.drains.put(from,new Lot(source.event,source.route,rest));
                }
                remaining=taken;
            }catch(RuntimeException|LinkageError ignored){}
        }
        public int before(IFluidHandler to,FluidStack offered){
            try{
                if(remaining<=0||!is(offered,source.route.liquid)||!to.getClass().getName().equals(
                        "com.simibubi.create.foundation.blockEntity.behaviour.fluid.SmartFluidTankBehaviour$InternalFluidHandler")
                        ||to.getTanks()!=1)return -1;
                var prior=to.getFluidInTank(0);if(prior.isEmpty())return 0;
                var last=owner.spouts.get(to);
                if(last!=null&&last.event==source.event&&last.live(prior))return last.n;
            }catch(RuntimeException|LinkageError ignored){}
            return -1;
        }
        public void after(IFluidHandler to,int before,int taken){
            if(taken<0||taken>remaining){remaining=0;return;}
            remaining-=taken;if(taken==0||before<0)return;
            try{
                var now=to.getFluidInTank(0);var last=owner.spouts.remove(to);
                if(before>0&&(last==null||last.event!=source.event||last.fluid.get()!=now))return;
                if(is(now,source.route.liquid)&&now.getAmount()==before+taken&&now.getAmount()<=source.route.mb)
                    owner.spouts.put(to,new Lot(source.event,source.route,now));
            }catch(RuntimeException|LinkageError ignored){}
        }
    }
    public static final class Fill {
        private final Route route;
        private final int prior,from,units;
        private final ItemStack live;
        private final FluidStack fluid;
        private boolean observed;
        private Fill(Route route,int prior,int from,ItemStack in,FluidStack fluid){
            this.fluid=fluid;
            this.route=route;this.prior=prior;this.from=from;this.live=in;this.units=in.getCount();
        }
        public static Fill before(BlockEntity tile,SmartFluidTankBehaviour tank,int used,ItemStack in,FluidStack fluid){
            try{
                if(!(tile.getLevel() instanceof ServerLevel level))return null;
                var d=NaturalBuildings.tracking(level);if(d==null||tile.isRemoved())return null;
                var cap=tank.getCapability().orElse(null);if(cap==null)return null;
                var old=d.freight.liquids.spouts.remove(cap);
                if(tank.getPrimaryHandler().getFluid()!=fluid||in.isEmpty())return null;
                String empty=item(in);
                for(var r:Route.values())if(!r.solid()&&r.output.equals(empty)&&used==r.mb&&is(fluid,r.liquid)){
                    int from=0;
                    if(old!=null&&old.route.canSupply(r)&&old.live(fluid)
                            &&d.liquids.canContinue(old.event,old.n))from=old.event;
                    return new Fill(r,fluid.getAmount(),from,in,fluid);
                }
            }catch(RuntimeException|LinkageError ignored){}
            return null;
        }
        public void produced(ItemStack result){
            try{observed=live.getCount()==units-1&&result.getCount()==1&&route.input.equals(item(result));}
            catch(RuntimeException|LinkageError ignored){}
        }
        public void finish(BlockEntity tile,SmartFluidTankBehaviour tank){
            try{
                if(!observed||tile.isRemoved()||!(tile.getLevel() instanceof ServerLevel level))return;
                var d=NaturalBuildings.tracking(level);if(d==null)return;
                var now=tank.getPrimaryHandler().getFluid();
                if(prior-now.getAmount()!=route.mb||!now.isEmpty()&&(now!=fluid||!is(now,route.liquid)))return;
                var step=route==Route.OAK?Step.TREAT:Step.FILL;
                int id=record(d,new Row(step,route,level.dimension().location().toString(),prior,now.getAmount(),from));
                if(id>0&&from>0&&!now.isEmpty()){
                    var cap=tank.getCapability().orElse(null);
                    if(cap!=null&&cap.getFluidInTank(0)==now)d.freight.liquids.spouts.put(cap,new Lot(id,route,now));
                }
            }catch(RuntimeException|LinkageError ignored){}
        }
    }
}
