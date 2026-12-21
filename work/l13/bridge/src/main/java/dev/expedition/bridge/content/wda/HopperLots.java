package dev.expedition.bridge.content.wda;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.*;
import net.minecraftforge.items.IItemHandler;
import java.lang.ref.WeakReference;
import java.util.*;
import static dev.expedition.bridge.content.wda.RewardReceipts.*;
import static dev.expedition.bridge.content.wda.GroundTrail.*;

/** Count deliveries by destination without guessing the order of identical goods.
 * Only a single, unmixed receipt can be forwarded directly to a belt. */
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
        private final List<WeakReference<Object>> boxes=new ArrayList<>();
        private final List<Integer> counts=new ArrayList<>();
        private boolean relaying;
        Progress(int n){ordinary=total=remaining=n;}
        boolean add(int event,int n){
            if(relaying||n<=0||total>64-n||ordinary<0||event<=0||!ids.isEmpty()&&ids.get(ids.size()-1)>=event)return false;
            ids.add(event);total+=n;remaining+=n;return true;
        }
        boolean sent(Object box,int left){
            if(relaying||box==null||left<0||remaining!=left+1)return false;
            int index=-1;
            for(int i=0;i<boxes.size();i++){
                var previous=boxes.get(i).get();
                if(previous==null)return false;
                if(previous==box)index=i;
            }
            if(index<0){boxes.add(new WeakReference<>(box));counts.add(1);}
            else counts.set(index,counts.get(index)+1);
            remaining=left;return true;
        }
        int beltReceipt(){
            return ordinary==0&&boxes.isEmpty()&&ids.size()==1&&remaining>0?ids.get(0):0;
        }
        boolean relay(int left){
            if(beltReceipt()==0||left!=remaining-1)return false;
            relaying=true;remaining=left;return true;
        }
        boolean destinations(java.util.function.Predicate<Object> eligible){
            return !boxes.isEmpty()&&boxes.stream().allMatch(x->{
                var target=x.get();return target!=null&&eligible.test(target);
            });
        }
        DrainPlan resumable(){
            return remaining>0&&boxes.isEmpty()&&!ids.isEmpty()?new DrainPlan(ids,ordinary):null;
        }
        DrainPlan complete(){
            if(remaining!=0||boxes.isEmpty()||boxes.stream().anyMatch(x->x.get()==null))return null;
            return new DrainPlan(ids,ordinary,counts.size()==1?List.of():counts);
        }
    }
    private static final String MARK="expedition_bridge:observed_receiver_v1";
    private static boolean matches(ServerLevel level,RandomizableContainerBlockEntity box,
                                   HopperStamp.Receiver saved,ItemStack item,int increment){
        if(box.getBlockPos().asLong()!=saved.block()||!Freight.visible(box,level))return false;
        var data=box.getPersistentData();
        return data.hasUUID(MARK)&&data.getUUID(MARK).equals(saved.token())
                &&NativeTransfers.count(box,item)==saved.held()+increment;
    }
    private static final class Lot {
        final List<HopperStamp.Receiver> destinations=new ArrayList<>();
        boolean note(RandomizableContainerBlockEntity box,ServerLevel level,ItemStack sample,int held){
            for(int i=0;i<destinations.size();i++){
                var receiver=destinations.get(i);
                var live=progress.boxes.get(i).get();
                if(!(live instanceof RandomizableContainerBlockEntity target)
                        ||!HopperLots.matches(level,target,receiver,sample,target==box?1:0))return false;
                if(target==box)destinations.set(i,new HopperStamp.Receiver(receiver.block(),receiver.token(),held));
            }
            if(destinations.size()<progress.boxes.size()){
                if(progress.boxes.size()>8)return false;
                var tag=box.getPersistentData();
                if(!tag.contains(MARK)){tag.putUUID(MARK,UUID.randomUUID());box.setChanged();}
                if(!tag.hasUUID(MARK))return false;
                var token=tag.getUUID(MARK);
                if(destinations.stream().anyMatch(r->r.token().equals(token)))return false;
                destinations.add(new HopperStamp.Receiver(box.getBlockPos().asLong(),token,held));
            }
            return true;
        }
        // A receiver across the chunk boundary can reload independently
        // of its sender. Rebind only before the next verified one-item drain.
        boolean reconnect(ServerLevel level,ItemStack sample){
            for(int i=0;i<destinations.size();i++){
                var old=progress.boxes.get(i).get();
                if(old instanceof RandomizableContainerBlockEntity live&&!live.isRemoved())continue;
                var saved=destinations.get(i);var pos=net.minecraft.core.BlockPos.of(saved.block());
                var c=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
                if(c==null||!(c.getBlockEntities().get(pos) instanceof RandomizableContainerBlockEntity box)
                        ||!HopperLots.matches(level,box,saved,sample,0))return false;
                progress.boxes.set(i,new WeakReference<>(box));
            }
            return true;
        }
        boolean attach(ServerLevel level,HopperStamp stamp,ItemStack sample){
            for(int i=0;i<stamp.receivers().size();i++){
                var saved=stamp.receivers().get(i);var pos=net.minecraft.core.BlockPos.of(saved.block());
                var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
                if(chunk==null||!(chunk.getBlockEntities().get(pos) instanceof RandomizableContainerBlockEntity box)
                        ||!HopperLots.matches(level,box,saved,sample,0))return false;
                for(int n=stamp.stock().delivered().get(i);n>0;n--)
                    if(!progress.sent(box,progress.remaining-1))return false;
                destinations.add(saved);
            }
            return progress.remaining==stamp.stock().left();
        }
        final Ground first;
        final Progress progress;
        WeakReference<ItemStack> stack;
        Lot(Ground first,int n){this(first,new Progress(n));}
        Lot(Ground first,Progress progress){this.first=first;this.progress=progress;}
        boolean matches(ItemStack original,ItemStack sample){
            return stack.get()==original&&GroundSensors.same(first,sample,progress.remaining);
        }
    }
    private final Map<HopperBlockEntity,Lot[]> stock=new WeakHashMap<>();
    private HopperBlockEntity sender;
    private View view;
    private record Offer(int slot,Lot lot,RandomizableContainerBlockEntity box,int prior){}
    private Offer offer;
    private ItemStack beltUnit;
    private Object queued;
    private boolean ambiguous;
    private void resetBelt(){beltUnit=null;queued=null;ambiguous=false;}
    void queued(Object token,ItemStack stack,List<?> queue){
        if(beltUnit==null||beltUnit!=stack)return;
        if(queued!=null||token==null||queue.isEmpty()||queue.get(queue.size()-1)!=token)ambiguous=true;
        else queued=token;
    }
    void endTick(){sender=null;view=null;offer=null;resetBelt();}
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
    HopperStamp stamp(HopperBlockEntity h,BuildingDiscovery d,String host,int i){
        var slots=stock.get(h);if(slots==null||slots[i]==null)return null;
        var lot=slots[i];var p=lot.progress;
        if(p.remaining<=0||p.ids.isEmpty()||p.counts.size()!=lot.destinations.size())return null;
        var plan=new DrainPlan(p.ids,p.ordinary);
        var current=h.getItem(i);
        if(!lot.matches(current,current)||!lot.first.host().equals(host))return null;
        var r=d.rewards.receipts;
        var snapshot=new HopperStamp.Stock(host,r.size(),lot.progress.remaining,plan,p.counts);
        if(r.trail.inspect(snapshot).first()!=lot.first)return null;
        return new HopperStamp(d.id,d.epoch(),h.getBlockPos().asLong(),i,snapshot,lot.destinations);
    }
    void recover(HopperBlockEntity h,BuildingDiscovery d,HopperStamp stamp,ItemStack live,long tick){
        var slots=stock.computeIfAbsent(h,x->new Lot[5]);int i=stamp.slot();
        var book=d.rewards.receipts;var snapshot=stamp.stock();var saved=book.trail.inspect(snapshot);
        if(slots[i]!=null||!GroundSensors.same(saved.first(),live,snapshot.left()))return;
        var lot=new Lot(saved.first(),saved.progress());lot.stack=new WeakReference<>(live);
        if(!(h.getLevel() instanceof ServerLevel level)||!lot.attach(level,stamp,live))return;
        book.add(new Event(lot.first.ref(),Action.RESLOT,0,tick,null,null,snapshot.save()));
        slots[i]=lot;d.rewardChanged();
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
        offer=null;resetBelt();
        try{
            int i=view.changed(sender,one,-1);
            if(i<0||one.getCount()!=1||!(sender.getLevel() instanceof ServerLevel level))return;
            var slot=stock.get(sender)[i];if(slot==null||!GroundSensors.same(slot.first,one,1))return;
            var box=Freight.trackedBox(handler,level);
            if(handler!=null&&handler.getClass().getName().equals("com.simibubi.create.content.kinetics.belt.transport.ItemHandlerBeltSegment")
                    &&slot.progress.beltReceipt()!=0&&slot.first.refs().size()==1){
                beltUnit=one;offer=new Offer(i,slot,null,0);
            }
            if(box!=null&&box!=sender&&slot.reconnect(level,one))offer=new Offer(i,slot,box,NativeTransfers.count(box,one));
        }catch(RuntimeException|LinkageError bad){stock.remove(sender);endTick();}
    }
    void finish(HopperBlockEntity h,boolean ok){
        if(sender!=h)return;
        var hit=offer;var before=view;var belt=ambiguous?null:queued;var unit=beltUnit;endTick();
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
            if(!(h.getLevel() instanceof ServerLevel level)||!Freight.visible(h,level)
                    ||before.changed(h,sample,-1)!=hit.slot)return;
            if(hit.box==null){
                var d=NaturalBuildings.tracking(level);
                if(d==null||d.freight.lots!=this||belt==null||d.freight.rides.containsKey(belt)
                        ||!GroundSensors.same(g,unit,1))return;
                int receipt=lot.progress.beltReceipt();var r=d.rewards.receipts;
                if(!r.trail.pendingLoad(receipt)||!lot.progress.relay(rest.getCount()))return;
                int id=r.size()+1;
                r.add(new Event(g.ref(),Action.RELAY,0,level.getGameTime(),null,null,null,
                        new Motion(receipt,id,1,rest.getCount(),g.host()),
                        new Intake(g.host(),sample.getCount(),rest.getCount(),1)));
                d.freight.rides.put(belt,new Freight.Ride(r.trail.onBelt(id),new WeakReference<>(unit),new WeakReference<>(level)));
                if(!rest.isEmpty()&&rest==before.live[hit.slot])slots[hit.slot]=lot;
                d.rewardChanged();return;
            }
            if(!Freight.visible(hit.box,level)||NativeTransfers.count(hit.box,sample)!=hit.prior+1
                    ||!lot.progress.sent(hit.box,rest.getCount()))return;
            if((!rest.isEmpty()||!lot.destinations.isEmpty())&&!lot.note(hit.box,level,sample,hit.prior+1))return;
            if(!rest.isEmpty()){
                if(rest==before.live[hit.slot])slots[hit.slot]=lot;
                return;
            }
            var d=NaturalBuildings.tracking(level);if(d==null||d.freight.lots!=this)return;
            if(!lot.progress.destinations(x->x instanceof RandomizableContainerBlockEntity box&&Freight.visible(box,level)))return;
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
