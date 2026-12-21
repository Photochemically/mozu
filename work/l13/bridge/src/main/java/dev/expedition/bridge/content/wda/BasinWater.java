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

/** No probe fills or drains. Only a witnessed hand exchange into an empty
 * basin can start a water proof. Never serialize a pending tank observation. */
public final class BasinWater {
    public static final String DOUGH="create:mixing/dough_by_mixing";
    private record Fill(Player player,InteractionHand hand,IFluidHandler store){}
    private record Mark(WeakReference<IFluidHandler> store,WeakReference<FluidStack> water){}
    private final Map<BlockEntity,Fill> pending=new IdentityHashMap<>();
    private final Map<BlockEntity,Mark> ready=new WeakHashMap<>();
    void endTick(){pending.clear();}
    void clear(){pending.clear();ready.clear();}

    private static boolean plain(ItemStack stack,Item item){
        return stack.is(item)&&stack.getCount()==1&&!stack.hasTag();
    }
    private static boolean empty(IFluidHandler store){
        if(store==null||store.getTanks()<1||store.getTanks()>32)return false;
        for(int i=0;i<store.getTanks();i++)if(!store.getFluidInTank(i).isEmpty())return false;
        return true;
    }
    private static FluidStack single(IFluidHandler store){
        if(store==null||store.getTanks()<1||store.getTanks()>32)return null;
        FluidStack water=null;
        for(int i=0;i<store.getTanks();i++){
            var stack=store.getFluidInTank(i);
            if(stack.isEmpty())continue;
            if(water!=null||stack.getFluid()!=Fluids.WATER||stack.hasTag()||stack.getAmount()!=1000)return null;
            water=stack;
        }
        return water;
    }
    public static void begin(BlockEntity tile,ItemStack held,Player player,InteractionHand hand){
        if(!(player instanceof ServerPlayer)||!(tile instanceof BasinFreight.Slots slots))return;
        var f=NaturalBuildings.freight();if(f==null)return;
        var w=f.basins.water;
        if(w.pending.remove(tile)!=null||player.isCreative()||player.isSpectator()||tile.isRemoved()
                ||tile.getLevel()!=player.level()||held!=player.getItemInHand(hand)||!plain(held,Items.WATER_BUCKET))return;
        try{
            var store=slots.expedition$fluids();
            if(!empty(store))return;
            w.ready.remove(tile);
            w.pending.put(tile,new Fill(player,hand,store));
        }catch(RuntimeException|LinkageError bad){w.ready.remove(tile);}
    }
    public static void filled(BlockEntity tile,Player player,InteractionHand hand){
        if(!(player instanceof ServerPlayer)||!(tile instanceof BasinFreight.Slots slots))return;
        var f=NaturalBuildings.freight();if(f==null)return;
        var w=f.basins.water;var fill=w.pending.remove(tile);
        if(fill==null||fill.player!=player||fill.hand!=hand||!plain(player.getItemInHand(hand),Items.BUCKET))return;
        try{
            if(tile.isRemoved()||fill.store!=slots.expedition$fluids())return;
            var stack=single(fill.store);
            if(stack!=null)w.ready.put(tile,new Mark(new WeakReference<>(fill.store),new WeakReference<>(stack)));
        }catch(RuntimeException|LinkageError bad){w.ready.remove(tile);}
    }
    record Debit(IFluidHandler store,FluidStack stack){
        boolean consumed(BlockEntity tile){
            try{
                return !tile.isRemoved()&&tile instanceof BasinFreight.Slots b&&store==b.expedition$fluids()
                        &&stack.getAmount()==0&&empty(store);
            }catch(RuntimeException|LinkageError bad){return false;}
        }
    }
    Debit take(BlockEntity tile,BasinFreight.Slots slots,int required){
        var mark=ready.remove(tile);
        if(mark==null||required!=1000||tile.isRemoved())return null;
        try{
            var store=slots.expedition$fluids();var stack=mark.water.get();
            return stack!=null&&store==mark.store.get()&&stack==single(store)?new Debit(store,stack):null;
        }catch(RuntimeException|LinkageError bad){return null;}
    }
}
