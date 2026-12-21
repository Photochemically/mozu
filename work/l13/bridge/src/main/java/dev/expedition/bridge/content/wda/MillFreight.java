package dev.expedition.bridge.content.wda;

import java.util.*;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.items.IItemHandler;
import static dev.expedition.bridge.content.wda.RewardReceipts.Action.COLLECT;

/** Only active surveys observe these native callbacks. Do not insert,
 * extract, roll a recipe, or replace a machine's own return value. */
public final class MillFreight {
    private record Feed(BlockEntity tile,IItemHandler inv,ItemStack sent){}
    private record Claim(Player player,IItemHandler inv,int slot,ItemStack original,
                         ItemStack sample,int before,Freight.Ride ride){}
    private final Map<Object,Feed> feeds=new IdentityHashMap<>();
    private final Map<BlockEntity,List<Claim>> claims=new IdentityHashMap<>();
    void endTick(){feeds.clear();claims.clear();}

    // A wheel directly over a belt bypasses the normal direct-input callback.
    public static void offer(Object token,ItemStack stack,BlockEntity tile,IItemHandler inventory){
        var f=NaturalBuildings.freight();if(f==null)return;
        f.mills.feeds.remove(token);
        if(f.rides.containsKey(token)&&empty(inventory))
            f.mills.feeds.put(token,new Feed(tile,inventory,stack));
    }
    public static void accept(Object token,ItemStack rest){
        var f=NaturalBuildings.freight();if(f==null)return;
        var offer=f.mills.feeds.remove(token);if(offer==null||!rest.isEmpty())return;
        Freight.sawAccepted(token,offer.sent,offer.tile,offer.inv.getStackInSlot(0));
        Freight.switched(token,rest);
    }
    private static boolean empty(IItemHandler inv){
        for(int i=0;i<inv.getSlots();i++)if(!inv.getStackInSlot(i).isEmpty())return false;
        return true;
    }

    // The mill mutates input in place. Capture before shrink, never infer
    // yield from the recipe's chance table or from pre-existing output.
    public static final class Cycle {
        private final ItemStack original,before;
        private final BasinFreight.Process merge;
        private final List<ItemStack> previous=new ArrayList<>();
        private Cycle(ItemStack input,IItemHandler source,IItemHandler output){
            merge=empty(output)?null:BasinFreight.grinding(source,output);
            original=input;before=input.copy();
            for(int i=0;i<output.getSlots();i++)previous.add(output.getStackInSlot(i).copy());
        }
        public void finish(IItemHandler input,IItemHandler output){
            var products=new ArrayList<ItemStack>();
            for(int i=0;i<output.getSlots();i++){
                var old=previous.get(i);var now=output.getStackInSlot(i);
                if(!old.isEmpty()){
                    if(!ItemStack.matches(old,now)){
                        if(merge!=null)merge.post(RewardReceipts.Action.STACK_GRIND,true);
                        return;
                    }
                }else if(!now.isEmpty())products.add(now);
            }
            Freight.yieldBatch(original,original,before,products,products,input.getStackInSlot(0));
        }
    }
    public static Cycle cycle(IItemHandler input,IItemHandler output){
        var stack=input.getStackInSlot(0);
        return Freight.watching(stack)?new Cycle(stack,input,output):null;
    }
    public static void beforeTake(BlockEntity tile,Player player,IItemHandler input,IItemHandler output){
        if(!(player instanceof ServerPlayer p)||p.level()!=tile.getLevel())return;
        var d=NaturalBuildings.tracking(p.serverLevel());if(d==null)return;
        var f=d.freight;
        f.mills.claims.remove(tile);
        try{
            var inv=empty(output)?input:output;
            var rows=new ArrayList<Claim>();
            for(int i=0;i<inv.getSlots();i++){
                var stack=inv.getStackInSlot(i);
                var ride=f.rides.get(stack);
                if(ride==null||ride.level().get()!=p.level()||ride.original().get()!=stack)continue;
                // The native use callback drains the whole selected inventory.
                // Do not credit one slot for an indistinguishable neighbour.
                boolean unique=true;
                for(int k=0;k<inv.getSlots();k++)if(k!=i&&ItemStack.isSameItemSameTags(stack,inv.getStackInSlot(k)))unique=false;
                int before=unique?NativeTransfers.count(p.getInventory(),stack):-1;
                rows.add(new Claim(p,inv,i,stack,stack.copy(),before,ride));
            }
            if(!rows.isEmpty())f.mills.claims.put(tile,rows);
        }catch(RuntimeException|LinkageError bad){GroundSensors.skipped(d);}
    }
    public static void taken(BlockEntity tile,Player player){
        if(!(player instanceof ServerPlayer p)||p.level()!=tile.getLevel())return;
        var d=NaturalBuildings.tracking(p.serverLevel());if(d==null)return;
        var f=d.freight;var rows=f.mills.claims.remove(tile);if(rows==null)return;
        var r=d.rewards.receipts;
        for(var row:rows)try{
            var g=row.ride.g();
            if(row.player!=p||!f.rides.remove(row.original,row.ride)||r.trail.onBelt(g.number())!=g)continue;
            int n=r.trail.count(g);
            if(g.plain()!=0||!row.inv.getStackInSlot(row.slot).isEmpty()||!GroundSensors.same(g,row.sample,n)
                    ||RewardReceipts.delta(row.before,NativeTransfers.count(p.getInventory(),row.sample),n,0)!=n){
                NativeTransfers.review(d,p.serverLevel(),g.ref());continue;
            }
            r.withdraw(g,new GroundTrail.Intake(g.host(),n,0,n),COLLECT,p.getUUID(),p.level().getGameTime());
            d.rewardChanged();
        }catch(RuntimeException|LinkageError bad){GroundSensors.skipped(d);}
    }
}
