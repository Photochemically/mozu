package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.CityReward;
import net.minecraft.nbt.*;
import java.util.*;
import java.util.function.BiPredicate;

/** Exact unvisited personal stacks only. The payload never enters a snapshot or command response. */
final class PersonalParcel {
    enum Status { READY, WRITING, CLAIMED, UNCERTAIN }
    record Part<T>(T key,int quantity,int price) {
        Part {
            Objects.requireNonNull(key);
            if(quantity<1 || quantity>64 || price<0 || price>720*36)throw new IllegalArgumentException("Invalid offer");
        }
    }
    // Exact multiset difference, including tags and split stacks. No recovery by item ID alone.
    static <T> int match(List<Part<T>> missing,List<Part<T>> suffix,BiPredicate<T,T> same){
        if(missing.isEmpty() || suffix.isEmpty() || missing.size()>512 || suffix.size()>36)return -1;
        int[] left=missing.stream().mapToInt(Part::quantity).toArray();
        int hold=0;
        for(var stack:suffix){
            int n=stack.quantity;
            for(int i=0;i<left.length && n>0;i++){
                var row=missing.get(i);
                if(left[i]==0 || !same.test(row.key,stack.key))continue;
                int take=Math.min(left[i],n);
                left[i]-=take;n-=take;hold+=take*row.price;
            }
            if(n!=0)return -1;
        }
        for(int n:left)if(n>0)return -1;
        return hold;
    }
    private final UUID owner;
    private final ListTag stacks;
    final int count,debit;
    private Status status;
    private PersonalParcel(UUID owner,ListTag stacks,int count,int debit,Status status){
        this.owner=Objects.requireNonNull(owner);this.stacks=stacks.copy();
        this.count=count;this.debit=debit;this.status=status;
    }
    static PersonalParcel reserve(UUID owner,String table,ListTag payload,int count,int debit){
        var p=new PersonalParcel(owner,payload,count,debit,Status.READY);
        if(!p.valid(table))throw new IllegalArgumentException("Invalid personal contents");
        return p;
    }
    boolean valid(String root){
        if(stacks.isEmpty() || stacks.size()>36 || stacks.sizeInBytes()>131072 || count<1 || count>36*64
                || debit<0 || debit>count*720*36)return false;
        int n=0;
        for(int i=0;i<stacks.size();i++){
            var stack=stacks.getCompound(i);
            if(!CityReward.personal(root,true,stack.getString("id")) || !stack.contains("Count",Tag.TAG_BYTE)
                    || stack.getByte("Count")<1 || stack.getByte("Count")>64)return false;
            n+=stack.getByte("Count");
        }
        return count==n;
    }
    Status status(){return status;}
    boolean owns(UUID viewer){return owner.equals(viewer);}
    int slots(){return stacks.size();}
    ListTag contents(UUID viewer){
        if(!owns(viewer) || status!=Status.READY)throw new IllegalStateException("No available parcel");
        return stacks.copy();
    }
    void begin(UUID viewer){
        if(!owns(viewer) || status!=Status.READY)throw new IllegalStateException("Inactive parcel");
        status=Status.WRITING;
    }
    void finish(boolean verified){
        if(status!=Status.WRITING)throw new IllegalStateException("No pending write");
        status=verified?Status.CLAIMED:Status.UNCERTAIN;
    }
    // A completed player-side receipt can settle a stale ledger without handing out anything.
    boolean reconcile(UUID viewer,boolean completed){
        if(!owns(viewer) || status==Status.CLAIMED || status==Status.WRITING
                || !completed && status==Status.UNCERTAIN)return false;
        status=completed?Status.CLAIMED:Status.UNCERTAIN;
        return true;
    }
    com.google.gson.JsonObject report(){
        var o=new com.google.gson.JsonObject();o.addProperty("state",status.name());
        o.addProperty("stacks",slots());o.addProperty("count",count);o.addProperty("debit36",debit);return o;
    }
    CompoundTag save(){
        var n=new CompoundTag();n.putInt("Version",1);n.putUUID("Owner",owner);
        n.putString("State",status.name());n.putInt("Count",count);n.putInt("Debit",debit);
        n.put("Stacks",stacks.copy());return n;
    }
    static PersonalParcel load(CompoundTag n,String table){
        if(!n.contains("Version",Tag.TAG_INT) || n.getInt("Version")!=1 || !n.hasUUID("Owner")
                || !n.contains("Count",Tag.TAG_INT) || !n.contains("Debit",Tag.TAG_INT))
            throw new IllegalArgumentException("Invalid parcel");
        var p=reserve(n.getUUID("Owner"),table,n.getList("Stacks",Tag.TAG_COMPOUND),n.getInt("Count"),n.getInt("Debit"));
        var saved=Status.valueOf(n.getString("State"));
        p.status=saved==Status.WRITING?Status.UNCERTAIN:saved;
        return p;
    }
}
