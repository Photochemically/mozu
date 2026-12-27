package dev.expedition.bridge.domain;

import java.util.*;
import java.util.function.IntSupplier;

public final class TravelLedger {
    public static final class ArrivalNotClearedException extends IllegalStateException {
        public ArrivalNotClearedException(){super("Previous transit must finish and clear the portal trigger before another transit");}
    }
    private final Map<UUID,TravelOperation> active=new LinkedHashMap<>();
    // Server-thread only. Forge callbacks may synchronously attempt another trip during teleportTo.
    // Never persist this guard: only a committed arrival or an outstanding draw survives restart.
    private final Map<UUID,TravelOperation> moving=new HashMap<>();
    public boolean moving(UUID player){return moving.containsKey(player);}
    public boolean acquire(UUID player,TravelOperation op){
        return op!=null && owned(player,op.id())==op && op.state()==TravelOperation.State.PREPARED
                && !hasLanded(player) && moving.putIfAbsent(player,op)==null;
    }
    public void release(TravelOperation op){moving.remove(op.player(),op);}
    // One draw per player, instance and direction. Independent of the exit used to retry.
    private record RouteKey(UUID portal,TravelRoute route) {}
    private final Map<UUID,Map<RouteKey,TravelOperation>> byPlayer=new HashMap<>();
    public Collection<TravelOperation> operations(){return List.copyOf(active.values());}
    public TravelOperation owned(UUID player,UUID id) {
        var op=active.get(id);
        return op!=null&&op.player().equals(player)?op:null;
    }
    public TravelOperation pending(UUID player,UUID portal,TravelRoute route) {
        var routes=byPlayer.get(player);
        if(routes==null)return null;
        var op=routes.get(new RouteKey(portal,route));
        return op!=null&&op.state()==TravelOperation.State.PREPARED?op:null;
    }
    public void restore(TravelOperation op) {
        if(active.containsKey(op.id()))throw new IllegalArgumentException("Duplicate transit identity");
        var routes=byPlayer.computeIfAbsent(op.player(),k->new HashMap<>());
        if(routes.putIfAbsent(new RouteKey(op.portal(),op.route()),op)!=null)
            throw new IllegalArgumentException("Duplicate transit for this player, portal and route");
        active.put(op.id(),op);
    }
    public TravelOperation begin(UUID player,UUID portal,TravelRoute route,PortalRecord.Site source,
                                 PortalRecord.Site anchor,IntSupplier draw) {
        if(moving(player))throw new ArrivalNotClearedException();
        var routes=byPlayer.get(player);
        if(routes!=null){
            var existing=routes.get(new RouteKey(portal,route));
            // Only an exact duplicate of the completed callback may pass the arrival guard.
            if(existing!=null&&existing.state()==TravelOperation.State.LANDED&&existing.matches(portal,route,source))return existing;
            if(hasLanded(player))throw new ArrivalNotClearedException();
            if(existing!=null)return existing;
        }
        int sample=route.limboBasisPoints()==0?9999:draw.getAsInt();
        if(sample<0 || sample>=10000)throw new IllegalArgumentException("Invalid probability sample");
        var outcome=sample<route.limboBasisPoints()?TravelOperation.Outcome.LIMBO:TravelOperation.Outcome.DESTINATION;
        var op=new TravelOperation(UUID.randomUUID(),player,portal,route,source,anchor,outcome,TravelOperation.State.PREPARED,null,0);
        restore(op);return op;
    }
    public boolean hasLanded(UUID player) {
        var routes=byPlayer.get(player);
        if(routes!=null)for(var op:routes.values())if(op.state()==TravelOperation.State.LANDED)return true;
        return false;
    }
    public boolean releaseIfClear(UUID player,boolean clearOfTriggers,long now) {
        var routes=byPlayer.get(player);
        if(routes==null||!clearOfTriggers)return false;
        boolean changed=false;
        for(var it=routes.values().iterator();it.hasNext();){
            var op=it.next();
            if(!op.mayRelease(true,now))continue;
            it.remove();active.remove(op.id());changed=true;
        }
        if(routes.isEmpty())byPlayer.remove(player);
        return changed;
    }
}
