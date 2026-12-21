package dev.expedition.bridge.content.wda;

import com.google.gson.JsonObject;
import java.util.*;
import java.util.function.BiPredicate;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/** Observed only until synchronous server menu opening returns. No player inventory scan or item removal. */
record LateEvidence(Status status,int added,int removed,int unpriced,int value36,int debit36) {
    enum Status { NO_PLAYER, OUTSIDE_MENU, OBSERVING, UNBOUND, UNSUPPORTED, CLEAN, ADDED, MIXED }
    record Stack<T>(T key,int count,int unit){
        Stack {
            Objects.requireNonNull(key);
            if(count<1 || count>64 || unit<0 || unit>720*36)throw new IllegalArgumentException("Invalid stack");
        }
    }
    static LateEvidence empty(Status status){return new LateEvidence(status,0,0,0,0,0);}
    static <T> LateEvidence diff(List<Stack<T>> before,List<Stack<T>> after,BiPredicate<T,T> same,int headroom){
        if(before.size()>27 || after.size()>27 || headroom<0)throw new IllegalArgumentException("Invalid observation");
        int[] left=before.stream().mapToInt(Stack::count).toArray();
        int added=0,unknown=0,value=0;
        for(var row:after){
            int n=row.count;
            for(int i=0;i<left.length && n>0;i++){
                if(left[i]==0 || !same.test(row.key,before.get(i).key))continue;
                int matched=Math.min(left[i],n);left[i]-=matched;n-=matched;
            }
            added+=n;value+=n*row.unit;
            if(row.unit==0)unknown+=n;
        }
        int removed=Arrays.stream(left).sum();
        if(removed>0)return new LateEvidence(Status.MIXED,added,removed,unknown,value,0);
        return new LateEvidence(added>0?Status.ADDED:Status.CLEAN,added,0,unknown,value,Math.min(headroom,value));
    }
    boolean valid(boolean player,int limit,int base){
        if((status==Status.NO_PLAYER)==player || added<0 || added>27*64 || removed<0 || removed>27*64
                || unpriced<0 || unpriced>added || value36<added-unpriced || value36>(added-unpriced)*720*36
                || debit36<0 || debit36>Math.min(value36,Math.max(0,limit-base)))return false;
        return switch(status){
            case ADDED -> added>0 && removed==0;
            case MIXED -> removed>0 && debit36==0;
            default -> added==0 && removed==0;
        };
    }
    JsonObject report(){
        var o=new JsonObject();o.addProperty("status",status.name());o.addProperty("added",added);
        o.addProperty("removed",removed);o.addProperty("unpriced",unpriced);
        o.addProperty("value36",value36);o.addProperty("debit36",debit36);return o;
    }
    CompoundTag save(){
        var n=new CompoundTag();n.putInt("Version",1);n.putString("Status",status.name());
        n.putIntArray("Counts",new int[]{added,removed,unpriced,value36,debit36});return n;
    }
    static LateEvidence load(CompoundTag n){
        int[] a=n.getIntArray("Counts");
        if(!n.contains("Version",Tag.TAG_INT) || n.getInt("Version")!=1 || a.length!=5)
            throw new IllegalArgumentException("Corrupt menu receipt");
        return new LateEvidence(Status.valueOf(n.getString("Status")),a[0],a[1],a[2],a[3],a[4]);
    }
}
