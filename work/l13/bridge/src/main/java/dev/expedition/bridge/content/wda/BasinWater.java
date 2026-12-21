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
 * basin can start a water or lava proof. Never serialize a pending tank observation. */
public final class BasinWater {
    public static final String DOUGH="create:mixing/dough_by_mixing";
    private record Fill(Player player,InteractionHand hand,IFluidHandler store,boolean lava){}
    private record Mark(WeakReference<IFluidHandler> store,WeakReference<FluidStack> contents,
                        boolean lava,int amount,int previous){}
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
    private static FluidStack single(IFluidHandler store,boolean lava,int amount){
        if(store==null||store.getTanks()<1||store.getTanks()>32)return null;
        FluidStack water=null;
        for(int i=0;i<store.getTanks();i++){
            var stack=store.getFluidInTank(i);
            if(stack.isEmpty())continue;
            if(water!=null||stack.getFluid()!=(lava?Fluids.LAVA:Fluids.WATER)||stack.hasTag()||stack.getAmount()!=amount)return null;
            water=stack;
        }
        return water;
    }
    public static void begin(BlockEntity tile,ItemStack held,Player player,InteractionHand hand){
        if(!(player instanceof ServerPlayer)||!(tile instanceof BasinFreight.Slots slots))return;
        var f=NaturalBuildings.freight();if(f==null)return;
        var w=f.basins.water;
        boolean lava=plain(held,Items.LAVA_BUCKET);
        if(w.pending.remove(tile)!=null||player.isCreative()||player.isSpectator()||tile.isRemoved()
                ||tile.getLevel()!=player.level()||held!=player.getItemInHand(hand)||(!lava&&!plain(held,Items.WATER_BUCKET)))return;
        try{
            var store=slots.expedition$fluids();
            if(!empty(store))return;
            w.ready.remove(tile);
            w.pending.put(tile,new Fill(player,hand,store,lava));
        }catch(RuntimeException|LinkageError bad){w.ready.remove(tile);}
    }
    public static void filled(BlockEntity tile,Player player,InteractionHand hand){
        if(!(player instanceof ServerPlayer)||!(tile instanceof BasinFreight.Slots slots))return;
        var f=NaturalBuildings.freight();if(f==null)return;
        var w=f.basins.water;var fill=w.pending.remove(tile);
        if(fill==null||fill.player!=player||fill.hand!=hand||!plain(player.getItemInHand(hand),Items.BUCKET))return;
        try{
            if(tile.isRemoved()||fill.store!=slots.expedition$fluids())return;
            var stack=single(fill.store,fill.lava,1000);
            if(stack!=null)w.ready.put(tile,new Mark(new WeakReference<>(fill.store),new WeakReference<>(stack),fill.lava,1000,0));
        }catch(RuntimeException|LinkageError bad){w.ready.remove(tile);}
    }
    record Debit(IFluidHandler store,FluidStack stack,LavaUse lava,BlockEntity tile){
        boolean consumed(){
            try{
                if(tile.isRemoved()||!(tile instanceof BasinFreight.Slots b)||store!=b.expedition$fluids())return false;
                int left=lava==null?0:lava.left();
                if(stack.getAmount()!=left)return false;
                return left==0?empty(store):stack==single(store,true,left);
            }catch(RuntimeException|LinkageError bad){return false;}
        }
        void posted(BasinWater observer,int event){
            if(lava!=null&&lava.left()>0)
                observer.ready.put(tile,new Mark(new WeakReference<>(store),new WeakReference<>(stack),true,lava.left(),event));
        }
    }
    Debit take(BlockEntity tile,BasinFreight.Slots slots,int required,String recipe){
        var mark=ready.remove(tile);if(mark==null||tile.isRemoved())return null;
        try{
            var store=slots.expedition$fluids();var stack=mark.contents.get();
            if(stack==null||store!=mark.store.get()||stack!=single(store,mark.lava,mark.amount))return null;
            if(!mark.lava)return required==1000&&DOUGH.equals(recipe)?new Debit(store,stack,null,tile):null;
            if(required!=LavaUse.MB||LavaUse.stone(recipe)==null)return null;
            return new Debit(store,stack,new LavaUse(recipe,mark.amount,mark.previous),tile);
        }catch(RuntimeException|LinkageError bad){return null;}
    }
}
