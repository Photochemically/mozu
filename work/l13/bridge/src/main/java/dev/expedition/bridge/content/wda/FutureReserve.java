package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import dev.expedition.bridge.domain.ExteriorStructure;
import java.util.*;
import net.minecraft.nbt.CompoundTag;
import static dev.expedition.bridge.content.wda.ExteriorLedger.*;

/** The current uncommitted balance already excludes every unopened share.
 * For high-risk buildings also leave enough for every remaining carry ceiling.
 * This is a limit on optional supplies, never a second charge to the pool. */
record FutureReserve(int free,int locked,List<Integer> pending) {
    FutureReserve{
        pending=List.copyOf(pending);
        if(free<0||locked<0||pending.size()>255)throw new IllegalArgumentException("Invalid reserve");
    }
    int available(){return Math.max(0,free-locked);}
    private static int carry(Entry e){
        var r=e.risk;
        return ExteriorStructure.available(r,e.share,r.limit36(),r.dynamic36()).total()-e.share.base36();
    }
    static FutureReserve measure(Entry current){
        var p=Objects.requireNonNull(current.pool);
        boolean protect=p.entries.stream().anyMatch(e->e.risk.grade()>=4);
        int free=p.limits.cap36(),locked=0;
        var pending=new ArrayList<Integer>();
        for(int i=0;i<p.entries.size();i++){
            var e=p.entries.get(i);
            free=Math.subtractExact(free,e.committed());
            if(e.pending()){
                pending.add(i);
                if(protect)locked=Math.addExact(locked,carry(e));
            }
        }
        var receipt=new FutureReserve(free,locked,pending);
        receipt.verify(current);
        return receipt;
    }
    void verify(Entry current){
        var p=Objects.requireNonNull(current.pool);
        boolean protect=p.entries.stream().anyMatch(e->e.risk.grade()>=4);
        int prev=-1,max=p.limits.cap36(),expected=0;
        for(int i:pending){
            if(i<=prev || i>=p.entries.size() || p.entries.get(i)==current)
                throw new IllegalArgumentException("Invalid pending index");
            var e=p.entries.get(i);
            max-=e.share.base36();
            if(protect)expected+=carry(e);
            prev=i;
        }
        for(int i=0,k=0;i<p.entries.size();i++){
            if(k<pending.size() && pending.get(k)==i)k++;
            else if(p.entries.get(i).pending())throw new IllegalArgumentException("Lost future slot");
        }
        if(locked!=expected || free>max)throw new IllegalArgumentException("Invalid future balance");
    }
    CompoundTag save(){
        var n=new CompoundTag();n.putInt("Free",free);n.putInt("Locked",locked);
        n.putIntArray("Pending",pending);return n;
    }
    static FutureReserve read(CompoundTag n){
        int[] a=n.getIntArray("Pending");
        if(a.length>255)throw new IllegalArgumentException("Too many slots");
        return new FutureReserve(n.getInt("Free"),n.getInt("Locked"),Arrays.stream(a).boxed().toList());
    }
    JsonObject report(){
        var o=new JsonObject();o.addProperty("free36",free);o.addProperty("locked36",locked);
        var ids=new JsonArray();pending.forEach(ids::add);o.add("pending",ids);return o;
    }
}
