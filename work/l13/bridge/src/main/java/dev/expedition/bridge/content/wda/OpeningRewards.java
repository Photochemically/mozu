package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.ExpeditionBridge;
import dev.expedition.bridge.diagnostics.DevelopmentWorldGate;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.registries.ForgeRegistries;
import java.util.*;
import static dev.expedition.bridge.content.wda.OpeningGrant.*;
import static dev.expedition.bridge.content.wda.OpeningGrant.State.*;

/**
 * Explicit opt-in for server code handling a signed first-open event. There is no automatic award.
 * Call instead of an ordinary give/insert. The return value acknowledges the request, not delivery.
 */
public final class OpeningRewards {
    private OpeningRewards(){}
    public static boolean offer(ServerPlayer player,AbstractContainerMenu menu,String source,String item,
                                String destination,int count,int delayTicks){
        if(player==null || source==null || item==null || destination==null)return false;
        try{
            return MenuWindow.request(player,menu,source,item,To.valueOf(destination),count,delayTicks,false);
        }catch(RuntimeException invalid){return false;}
    }
    /** No fallback to a survey, manual registration, paused run or a different batch. */
    public static boolean offerBalanced(ServerPlayer player,AbstractContainerMenu menu,String source,String item,
                                        int count,int delayTicks){
        if(player==null || source==null || item==null)return false;
        try{
            return MenuWindow.request(player,menu,source,item,To.PLAYER,count,delayTicks,true);
        }catch(RuntimeException invalid){return false;}
    }
    private record Job(DeliverySession session,ExteriorLedger ledger,
                       ExteriorLedger.Entry entry,OpeningGrant grant,int tick) {}
    private static final int MAX_PENDING=256;
    private static final Map<MinecraftServer,Deque<Job>> QUEUES=new IdentityHashMap<>();
    static void dispatch(DeliverySession session,ExteriorLedger ledger,
                         ExteriorLedger.Entry entry,Collection<Offer> requests){
        if(session==null || entry.menuPath==null || entry.menuOwner==null)return;
        var server=session.level().getServer();
        // Seal the entire manifest before the first inventory callback can open a nested menu or save.
        var jobs=new ArrayList<Job>(requests.size());
        for(var offer:requests){
            var grant=ledger.enqueue(entry,offer);
            if(grant!=null)jobs.add(new Job(session,ledger,entry,grant,server.getTickCount()));
        }
        for(var job:jobs){
            var grant=job.grant;
            if(grant.offer().delay()==0){deliver(server,job);continue;}
            var queue=QUEUES.computeIfAbsent(server,s->new ArrayDeque<>());
            if(queue.size()>=MAX_PENDING)ledger.stop(entry,grant,STOPPED);
            else queue.addLast(job);
        }
    }
    static boolean due(int now,int tick,int delay){return Integer.compareUnsigned(now-tick,delay)>=0;}
    private static void checkWrite(MinecraftServer server,Job job,Container target){
        var s=job.session;
        if(s.check(server,job.entry)!=Proof.CHECKED || target!=(job.grant.offer().to()==To.PLAYER?s.inventory():s.box()))
            throw new IllegalStateException("First-open destination changed while writing");
    }
    private static void deliver(MinecraftServer server,Job job){
        var l=job.ledger;var e=job.entry;var g=job.grant;
        var s=job.session;
        boolean guarded=false;
        try{
            if(l.get(e.site.key())!=e || !e.acceptsDelivery() || e.deliveries.get(g.offer().key())!=g)return;
            var status=s.check(server,e);
            if(status!=Proof.CHECKED){l.detach(e,g,status);return;}
            try{DevelopmentWorldGate.require(server.getWorldPath(LevelResource.ROOT));}
            catch(Exception missing){l.stop(e,g,STOPPED);return;}
            var o=g.offer();
            var item=ForgeRegistries.ITEMS.getValue(Objects.requireNonNull(ResourceLocation.tryParse(o.item())));
            if(item==null){l.stop(e,g,STOPPED);return;}
            var sample=new ItemStack(item);
            if(sample.isEmpty() || sample.hasTag() || sample.getMaxStackSize()!=64
                    || !o.item().equals(Objects.toString(ForgeRegistries.ITEMS.getKey(item),""))){
                l.stop(e,g,STOPPED);return;
            }
            Container target=o.to()==To.PLAYER?s.inventory():s.box();
            int size=o.to()==To.PLAYER?s.inventory().items.size():target.getContainerSize();
            if(size!=(o.to()==To.PLAYER?36:dev.expedition.bridge.domain.EngineerLoot.slots(e.site.kind())) || target.getMaxStackSize()!=64){
                l.stop(e,g,STOPPED);return;
            }
            // Hold BEFORE mutation: a nested open cannot reuse these units. Never retry an uncertain write.
            status=s.check(server,e);
            if(status!=Proof.CHECKED){l.detach(e,g,status);return;}
            guarded=Cargo.beginWrite(s.box());
            if(!guarded){l.stop(e,g,STOPPED);return;}
            var run=NaturalBuildings.active(s.level());
            if(e.balanced && o.to()==To.PLAYER && !SharedRewardLimit.active(run,e)){
                l.stop(e,g,STOPPED);return;
            }
            var writing=l.start(e,g,run,s.player().getUUID(),s.level().getGameTime());
            if(writing.state()==CAPPED)return;
            int actual=SupplyWriter.insert(size,64,writing.permitted(e.mode),i->{
                var old=target.getItem(i);
                if(!target.canPlaceItem(i,sample) || o.to()==To.BOX
                        && HandlerPath.writable(s.menu(),s.box(),i,sample)==null)return -1;
                if(old.isEmpty())return 0;
                return old.getCount()<64 && ItemStack.isSameItemSameTags(sample,old)?64-old.getCount():-1;
            },(i,space,add)->{
                checkWrite(server,job,target);
                var old=target.getItem(i);
                int before=64-space;
                if(before==0?!old.isEmpty():old.getCount()!=before || !ItemStack.isSameItemSameTags(old,sample))
                    throw new IllegalStateException("Destination changed");
                int expected=add;
                if(o.to()==To.BOX)expected=HandlerPath.put(HandlerPath.writable(s.menu(),s.box(),i,sample),sample,before,add);
                else target.setItem(i,sample.copyWithCount(before+add));
                var arrived=target.getItem(i);
                checkWrite(server,job,target);
                if(arrived.getCount()!=before+expected)
                    throw new IllegalStateException("Handler and physical inventory disagree");
                if(arrived.isEmpty() && before==0)return 0;
                if(!ItemStack.isSameItemSameTags(sample,arrived))throw new IllegalStateException("Changed delivery stack");
                return arrived.getCount()-before;
            });
            checkWrite(server,job,target);
            l.end(e,writing,actual);
            if(actual>0){target.setChanged();s.menu().broadcastChanges();}
        }catch(RuntimeException failed){
            var current=e.deliveries.get(g.offer().key());
            if(l.get(e.site.key())==e && current!=null){
                if(current.state()==WRITING)l.stop(e,current,UNCERTAIN);
                else if(current.waiting())l.stop(e,current,STOPPED);
            }
            ExpeditionBridge.LOGGER.warn("Exterior first-open award interrupted. No retry.",failed);
        }finally{if(guarded)Cargo.endWrite(s.box());}
    }
    public static final class RewardEvents {
        @SubscribeEvent public void close(net.minecraftforge.event.entity.player.PlayerContainerEvent.Close event){
            if(event.getEntity() instanceof ServerPlayer p && p.containerMenu==event.getContainer())
                ((MenuWindow.Scope)(Object)p).expedition$changedMenu();
        }
        @SubscribeEvent public void tick(TickEvent.ServerTickEvent event){
            if(event.phase!=TickEvent.Phase.END)return;
            var server=event.getServer();var queue=QUEUES.get(server);if(queue==null)return;
            for(int left=queue.size();left>0;left--){
                var job=queue.removeFirst();
                if(due(server.getTickCount(),job.tick,job.grant.offer().delay()))deliver(server,job);
                else {
                    Proof status;
                    try{status=job.session.current(server);}
                    catch(RuntimeException invalid){job.ledger.stop(job.entry,job.grant,STOPPED);continue;}
                    if(status!=Proof.CHECKED)job.ledger.detach(job.entry,job.grant,status);
                    else queue.addLast(job);
                }
            }
            if(queue.isEmpty())QUEUES.remove(server);
        }
        @SubscribeEvent public void stopping(ServerStoppingEvent event){
            TransportProbe.clear(event.getServer());
            var queue=QUEUES.remove(event.getServer());
            if(queue!=null)for(var job:queue)job.ledger.stop(job.entry,job.grant,STOPPED);
        }
    }
}
