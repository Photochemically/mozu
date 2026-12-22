package dev.expedition.bridge.worldgen;

import java.util.*;
import java.util.function.LongConsumer;

/** Only transient failures before an attempt. The world journal, never this
 * short-lived timer, decides which work is allowed on a subsequent load. */
public final class EntranceRetries {
    private final LinkedHashMap<Long,Long> due=new LinkedHashMap<>();
    private final Map<Long,Integer> attempts=new HashMap<>();
    public void later(long chunk,long now) {
        if(due.containsKey(chunk))return;
        if(attempts.merge(chunk,1,Integer::sum)>3){cancel(chunk);return;}
        due.put(chunk,now+20);
    }
    public void cancel(long chunk){attempts.remove(chunk);due.remove(chunk);}
    public void resume(long now,LongConsumer ready){
        if(due.isEmpty())return;
        var it=due.entrySet().iterator();var first=it.next();
        if(first.getValue()>now)return;
        long key=first.getKey();it.remove();ready.accept(key);
    }
}
