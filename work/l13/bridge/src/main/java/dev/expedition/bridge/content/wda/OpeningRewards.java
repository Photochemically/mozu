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
            return MenuWindow.request(player,menu,source,item,To.valueOf(destination),count,delayTicks);
        }catch(RuntimeException invalid){return false;}
    }
    private record Job(ServerPlayer player,AbstractContainerMenu menu,Container box,ExteriorLedger ledger,
                       ExteriorLedger.Entry entry,OpeningGrant grant,int tick) {}
    private static final int MAX_PENDING=256;
    private static final Map<MinecraftServer,Deque<Job>> QUEUES=new IdentityHashMap<>();
    static void dispatch(ServerPlayer player,AbstractContainerMenu menu,Container box,ExteriorLedger ledger,
                         ExteriorLedger.Entry entry,Collection<Offer> requests){
        var server=player.serverLevel().getServer();
        // Seal the entire manifest before the first inventory callback can open a nested menu or save.
        var jobs=new ArrayList<Job>(requests.size());
        for(var offer:requests){
            var grant=ledger.enqueue(entry,offer);
            if(grant!=null)jobs.add(new Job(player,menu,box,ledger,entry,grant,server.getTickCount()));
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
    private static boolean valid(MinecraftServer server,Job job){
        var p=job.player;
        if(server.getPlayerList().getPlayer(p.getUUID())!=p || !p.isAlive() || p.isRemoved() || p.isSpectator()
                || !job.entry.acceptsDelivery() || p.hasDisconnected()
                || p.containerMenu!=job.menu || !MenuWindow.connected(p,job.menu,job.box)
                || !job.menu.stillValid(p) || job.ledger.get(job.entry.site.key())!=job.entry
                || job.entry.deliveries.get(job.grant.offer().key())!=job.grant)return false;
        try{DevelopmentWorldGate.require(server.getWorldPath(LevelResource.ROOT));return true;}
        catch(Exception missing){return false;}
    }
    private static void deliver(MinecraftServer server,Job job){
        var l=job.ledger;var e=job.entry;var g=job.grant;
        try{
            if(!valid(server,job)){l.stop(e,g,DETACHED);return;}
            var o=g.offer();
            var item=ForgeRegistries.ITEMS.getValue(new ResourceLocation(o.item()));
            if(item==null){l.stop(e,g,STOPPED);return;}
            var sample=new ItemStack(item);
            if(sample.isEmpty() || sample.hasTag() || sample.getMaxStackSize()!=64
                    || !o.item().equals(Objects.toString(ForgeRegistries.ITEMS.getKey(item),""))){
                l.stop(e,g,STOPPED);return;
            }
            Container target=o.to()==To.PLAYER?job.player.getInventory():job.box;
            int size=o.to()==To.PLAYER?job.player.getInventory().items.size():target.getContainerSize();
            if(size!=(o.to()==To.PLAYER?36:27) || target.getMaxStackSize()!=64){
                l.stop(e,g,STOPPED);return;
            }
            // Hold BEFORE mutation: a nested open cannot reuse these units. Never retry an uncertain write.
            var writing=l.start(e,g);
            if(writing.state()==CAPPED)return;
            int actual=SupplyWriter.insert(size,64,writing.permitted(e.mode),i->{
                var old=target.getItem(i);
                if(!target.canPlaceItem(i,sample) || o.to()==To.BOX
                        && HandlerPath.writable(job.menu,job.box,i,sample)==null)return -1;
                if(old.isEmpty())return 0;
                return old.getCount()<64 && ItemStack.isSameItemSameTags(sample,old)?64-old.getCount():-1;
            },(i,space,add)->{
                var old=target.getItem(i);
                int before=64-space;
                if(job.player.containerMenu!=job.menu || !MenuWindow.connected(job.player,job.menu,job.box)
                        || (before==0?!old.isEmpty():old.getCount()!=before || !ItemStack.isSameItemSameTags(old,sample)))
                    throw new IllegalStateException("Destination changed");
                int expected=add;
                if(o.to()==To.BOX)expected=HandlerPath.put(HandlerPath.writable(job.menu,job.box,i,sample),sample,before,add);
                else target.setItem(i,sample.copyWithCount(before+add));
                var arrived=target.getItem(i);
                if(o.to()==To.BOX && arrived.getCount()!=before+expected)
                    throw new IllegalStateException("Handler and physical inventory disagree");
                if(arrived.isEmpty() && before==0)return 0;
                if(!ItemStack.isSameItemSameTags(sample,arrived))throw new IllegalStateException("Changed delivery stack");
                return arrived.getCount()-before;
            });
            l.end(e,writing,actual);
            if(actual>0){target.setChanged();job.menu.broadcastChanges();}
        }catch(RuntimeException failed){
            var current=e.deliveries.get(g.offer().key());
            if(l.get(e.site.key())==e && current!=null){
                if(current.state()==WRITING)l.stop(e,current,UNCERTAIN);
                else if(current.waiting())l.stop(e,current,STOPPED);
            }
            ExpeditionBridge.LOGGER.warn("Exterior first-open award interrupted. No retry.",failed);
        }
    }
    public static final class RewardEvents {
        @SubscribeEvent public void tick(TickEvent.ServerTickEvent event){
            if(event.phase!=TickEvent.Phase.END)return;
            var server=event.getServer();var queue=QUEUES.get(server);if(queue==null)return;
            for(int left=queue.size();left>0;left--){
                var job=queue.removeFirst();
                if(due(server.getTickCount(),job.tick,job.grant.offer().delay()))deliver(server,job);
                else if(job.player.containerMenu!=job.menu || job.player.isRemoved())job.ledger.stop(job.entry,job.grant,DETACHED);
                else queue.addLast(job);
            }
            if(queue.isEmpty())QUEUES.remove(server);
        }
        @SubscribeEvent public void stopping(ServerStoppingEvent event){
            var queue=QUEUES.remove(event.getServer());
            if(queue!=null)for(var job:queue)job.ledger.stop(job.entry,job.grant,STOPPED);
        }
    }
}
