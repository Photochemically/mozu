package dev.expedition.bridge.content.wda;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import java.util.*;
import java.lang.ref.WeakReference;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.items.IItemHandler;
import static dev.expedition.bridge.content.wda.BasinFreight.Slot;

/** One Create side-output pass. A simulation or a blocked exit leaves the
 * original queue unchanged. Only count measured gains in a known container. */
final class BasinOutlet {
    // A lower basin is a transit step. Resolve only the exact capability
    // already used by Create, never an inventory found by item similarity.
    record Next(BlockEntity tile,IItemHandler target,BasinFreight.Snapshot inputs){
        Slot accepted(ServerLevel level){
            if(tile.isRemoved()||tile.getLevel()!=level||!(tile instanceof BasinFreight.Slots next)
                    ||!next.expedition$handles(target)||next.expedition$inputs()!=inputs.inv)return null;
            return inputs.growth();
        }
    }
    private final Next next;
    private final RandomizableContainerBlockEntity box;
    private final List<Slot> queue=new ArrayList<>();
    private final Map<ItemStack,Integer> before=new IdentityHashMap<>();

    BasinOutlet(Freight f,List<ItemStack> stacks,RandomizableContainerBlockEntity target,Next next){
        box=target;this.next=next;
        for(var stack:stacks){
            var slot=new Slot(queue.size(),stack,stack.copy(),f.rides.get(stack));
            queue.add(slot);
            if(box!=null&&slot.ride()!=null)before.put(stack,NativeTransfers.count(box,stack));
        }
    }
    void finish(Freight f,ServerLevel level,List<ItemStack> live){
        var d=NaturalBuildings.tracking(level);
        if(d==null||d.freight!=f)return;
        for(var row:queue){
            var ride=row.ride();if(ride==null)continue;
            var item=row.original();var r=d.rewards.receipts;
            try{
                // Create removes a fully sent stack from its list, but shrinks
                // the same object in place on partial acceptance.
                boolean present=live.stream().anyMatch(x->x==item);
                if(present&&ItemStack.matches(item,row.before()))continue;
                var g=row.verify(d,level);
                if(present&&!ItemStack.isSameItemSameTags(item,row.before()))throw new IllegalArgumentException();
                int rest=present?item.getCount():0;
                if(next!=null){
                    var slot=next.accepted(level);
                    if(queue.size()!=1||rest!=0||!live.isEmpty()||slot==null)throw new IllegalArgumentException();
                    var accepted=next.inputs.now(slot);
                    if(slot.size()>0){
                        BasinFreight.join(d,level,g,slot,accepted,RewardReceipts.Action.JOIN);
                        f.rides.remove(item,ride);continue;
                    }
                    if(accepted.isEmpty()||f.rides.containsKey(accepted)
                            ||!GroundSensors.same(g,accepted,row.size()))throw new IllegalArgumentException();
                    int id=r.size()+1;
                    r.add(new RewardReceipts.Event(g.ref(),RewardReceipts.Action.FEED,0,level.getGameTime(),null,null,null,
                            new GroundTrail.Motion(g.number(),id,row.size(),0,g.host())));
                    f.rides.remove(item);
                    f.rides.put(accepted,new Freight.Ride(r.trail.onBelt(id),new WeakReference<>(accepted),ride.level()));
                    d.rewardChanged();continue;
                }
                if(box==null||!Freight.visible(box,level)
                        ||queue.stream().anyMatch(s->s!=row&&ItemStack.isSameItemSameTags(s.before(),row.before())))
                    throw new IllegalArgumentException();
                int amount=RewardReceipts.delta(before.get(item),NativeTransfers.count(box,row.before()),row.size(),rest);
                if(amount<=0)throw new IllegalArgumentException();
                r.withdraw(g,new GroundTrail.Intake(g.host(),row.size(),rest,amount),
                        RewardReceipts.Action.SPOUT,null,level.getGameTime());
                f.rides.remove(item);
                if(rest>0)f.rides.put(item,new Freight.Ride(r.trail.onBelt(g.number()),ride.original(),ride.level()));
                d.rewardChanged();
            }catch(RuntimeException|LinkageError bad){
                if(f.rides.remove(item,ride)&&r.trail.onBelt(ride.g().number())==ride.g())
                    NativeTransfers.review(d,level,ride.g().ref());
            }
        }
    }
}
