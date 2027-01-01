package dev.expedition.exchange;

import java.util.*;
import java.util.function.Predicate;

/** Server thread only. A hint is never proof of entitlement. No player, stack or claim data held here. */
final class RewardInbox {
    static final int DELAY=24, MAX_WAIT=200;
    private final Map<UUID,Batch> pending=new HashMap<>();
    private final Map<UUID,Set<String>> shown=new HashMap<>();
    private record Batch(int start,Set<String> keys){}

    boolean waiting(UUID id){return pending.containsKey(id);}
    boolean known(UUID id,String key){return shown.getOrDefault(id,Set.of()).contains(key);}
    void queue(UUID id,int now,String key){
        if(known(id,key))return;
        pending.computeIfAbsent(id,k->new Batch(now,new LinkedHashSet<>())).keys.add(key);
    }
    private void remove(UUID id,String key){
        var batch=pending.get(id);
        if(batch!=null && batch.keys.remove(key) && batch.keys.isEmpty())pending.remove(id);
    }
    void seen(UUID id,String key){
        remove(id,key);
        shown.computeIfAbsent(id,k->new HashSet<>()).add(key);
    }
    void locked(UUID id,String key){
        remove(id,key);
        var keys=shown.get(id);
        if(keys!=null && keys.remove(key) && keys.isEmpty())shown.remove(id);
    }
    List<String> drain(UUID id,int now,boolean clear,Predicate<String> ready){
        var batch=pending.get(id);
        if(batch==null)return List.of();
        // A server tick counter can wrap. The window is measured from the first event, not the latest.
        int elapsed=now-batch.start;
        if(elapsed<DELAY || !clear && elapsed<MAX_WAIT)return List.of();
        pending.remove(id);
        var result=batch.keys.stream().filter(ready).toList();
        for(var key:result)seen(id,key);
        return result;
    }
    void leave(UUID id){pending.remove(id);shown.remove(id);}
    void reset(){pending.clear();shown.clear();}
}
