package dev.expedition.bridge.content.wda;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.*;
import net.minecraftforge.items.IItemHandler;
import java.lang.ref.WeakReference;
import java.util.*;
import static dev.expedition.bridge.content.wda.RewardReceipts.*;
import static dev.expedition.bridge.content.wda.GroundTrail.*;

/** Observe whole-slot delivery. No guess about which of several identical items
 * was sent first. A pause, lost reference or destination change breaks proof. */
final class HopperLots {
    static final class View {
        final ItemStack[] live=new ItemStack[5],before=new ItemStack[5];
        View(HopperBlockEntity hopper){
            for(int i=0;i<5;i++){
                live[i]=hopper.getItem(i);before[i]=live[i].copy();
            }
        }
        int changed(HopperBlockEntity hopper,ItemStack sample,int delta){
            int index=-1;
            for(int i=0;i<5;i++){
                var was=before[i];var now=hopper.getItem(i);
                if(ItemStack.matches(was,now))continue;
                if(index>=0||now.getCount()-was.getCount()!=delta
                        ||!was.isEmpty()&&!ItemStack.isSameItemSameTags(was,sample)
                        ||!now.isEmpty()&&!ItemStack.isSameItemSameTags(now,sample))return -1;
                index=i;
            }
            return index;
        }
    }
    static final class Progress {
        final int ordinary;
        int total,remaining;
        private final List<Integer> ids=new ArrayList<>();
        private WeakReference<Object> destination;
        Progress(int n){ordinary=total=remaining=n;}
        boolean add(int event,int n){
            if(n<=0||total>64-n||ordinary<0||event<=0||!ids.isEmpty()&&ids.get(ids.size()-1)>=event)return false;
            ids.add(event);total+=n;remaining+=n;return true;
        }
        boolean sent(Object box,int left){
            if(box==null||left<0||remaining!=left+1||destination!=null&&destination.get()!=box)return false;
            if(destination==null)destination=new WeakReference<>(box);
            remaining=left;return true;
        }
        DrainPlan complete(){
            return remaining==0&&destination!=null&&destination.get()!=null?new DrainPlan(ids,ordinary):null;
        }
    }
    private static final class Lot {
        final Ground first;
        final Progress progress;
        WeakReference<ItemStack> stack;
        Lot(Ground first,int n){this.first=first;progress=new Progress(n);}
        boolean matches(ItemStack original,ItemStack sample){
            return stack.get()==original&&GroundSensors.same(first,sample,progress.remaining);
        }
    }
    private final Map<HopperBlockEntity,Lot[]> stock=new WeakHashMap<>();
    private HopperBlockEntity sender;
    private View view;
    private record Offer(int slot,Lot lot,RandomizableContainerBlockEntity box,int prior){}
    private Offer offer;
    void endTick(){sender=null;view=null;offer=null;}
    void clear(){stock.clear();}
    void arrive(HopperBlockEntity h,View prior,RewardReceipts r,Ground g,int n){
        try{
            if(!r.trail.receipted(r.size(),g,n))return;
            int i=-1;
            for(int k=0;k<5;k++){
                var stack=h.getItem(k);
                if(!GroundSensors.same(g,stack,prior.before[k].getCount()+n))continue;
                if(prior.changed(h,stack,n)==k){i=k;break;}
            }
            if(i<0){stock.remove(h);return;}
            Lot[] slots=stock.computeIfAbsent(h,key->new Lot[5]);
            var lot=slots[i];
            if(lot==null||!lot.matches(prior.live[i],prior.before[i]))
                lot=new Lot(g,prior.before[i].getCount());
            slots[i]=null;
            if(!lot.first.host().equals(g.host())||!lot.progress.add(r.size(),n))return;
            lot.stack=new WeakReference<>(h.getItem(i));slots[i]=lot;
        }catch(RuntimeException|LinkageError bad){stock.remove(h);}
    }
    void begin(HopperBlockEntity h,ServerLevel level){
        if(sender!=null){stock.remove(sender);endTick();return;}
        var slots=stock.get(h);if(slots==null)return;
        try{
            if(!Freight.visible(h,level)){stock.remove(h);return;}
            view=new View(h);sender=h;
            for(int i=0;i<5;i++)if(slots[i]!=null&&!slots[i].matches(view.live[i],view.before[i]))slots[i]=null;
        }catch(RuntimeException|LinkageError bad){endTick();stock.remove(h);}
    }
    void sending(BlockEntity from,IItemHandler handler,ItemStack one){
        if(sender==null||sender!=from)return;
        offer=null;
        try{
            int i=view.changed(sender,one,-1);
            if(i<0||one.getCount()!=1||!(sender.getLevel() instanceof ServerLevel level))return;
            var slot=stock.get(sender)[i];if(slot==null||!GroundSensors.same(slot.first,one,1))return;
            var box=Freight.trackedBox(handler,level);
            if(box!=null&&box!=sender)offer=new Offer(i,slot,box,NativeTransfers.count(box,one));
        }catch(RuntimeException|LinkageError bad){stock.remove(sender);endTick();}
    }
    void finish(HopperBlockEntity h,boolean ok){
        if(sender!=h)return;
        var hit=offer;var before=view;endTick();
        if(!ok)return;
        var slots=stock.get(h);if(slots==null)return;
        // Pushing an unrelated slot is common. Revalidate all retained slots
        // instead of throwing away evidence for the rest of this hopper.
        if(hit==null){
            try{
                if(!(h.getLevel() instanceof ServerLevel l)||!Freight.visible(h,l)){stock.remove(h);return;}
                for(int i=0;i<5;i++)if(slots[i]!=null&&(!slots[i].matches(h.getItem(i),h.getItem(i))
                        ||before.live[i]!=h.getItem(i)))slots[i]=null;
            }catch(RuntimeException|LinkageError bad){stock.remove(h);}
            return;
        }
        if(slots[hit.slot]!=hit.lot)return;
        slots[hit.slot]=null;
        try{
            var lot=hit.lot;var g=lot.first;var sample=before.before[hit.slot];var rest=h.getItem(hit.slot);
            if(!(h.getLevel() instanceof ServerLevel level)||!Freight.visible(h,level)||!Freight.visible(hit.box,level)
                    ||before.changed(h,sample,-1)!=hit.slot||NativeTransfers.count(hit.box,sample)!=hit.prior+1
                    ||!lot.progress.sent(hit.box,rest.getCount()))return;
            if(!rest.isEmpty()){
                if(rest==before.live[hit.slot])slots[hit.slot]=lot;
                return;
            }
            var d=NaturalBuildings.tracking(level);if(d==null||d.freight.lots!=this)return;
            var r=d.rewards.receipts;var manifest=lot.progress.complete();
            // A single isolated unit may already have a legacy DELIVER/DISPATCH.
            if(manifest==null||!manifest.receipts().stream().allMatch(r.trail::pendingLoad))return;
            int n=lot.progress.total;
            r.add(new Event(g.ref(),Action.DRAIN,0,level.getGameTime(),null,null,manifest.save(),null,
                    new Intake(g.host(),n,0,n)));
            d.rewardChanged();
        }catch(RuntimeException|LinkageError bad){stock.remove(h);}
    }
}
