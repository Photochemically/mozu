package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import net.minecraft.nbt.*;
import java.util.*;

/** Proof of a whole hopper slot reaching one destination. No FIFO assumption. */
record DrainPlan(List<Integer> receipts,int ordinary) {
    DrainPlan {
        receipts=List.copyOf(receipts);
        if(receipts.isEmpty()||receipts.size()>64||ordinary<0||ordinary>=64)
            throw new IllegalArgumentException("Invalid slot manifest");
        int last=0;
        for(int n:receipts){
            if(n<=last||n>RewardReceipts.MAX)throw new IllegalArgumentException("Invalid receipt order");
            last=n;
        }
    }
    CompoundTag save(){
        var tag=new CompoundTag();tag.putInt("Ordinary",ordinary);
        tag.putIntArray("Loads",receipts.stream().mapToInt(Integer::intValue).toArray());
        return tag;
    }
    static DrainPlan read(CompoundTag tag){
        var ids=tag.getIntArray("Loads");
        if(ids.length>64)throw new IllegalArgumentException("Invalid slot size");
        var plan=new DrainPlan(Arrays.stream(ids).boxed().toList(),tag.getInt("Ordinary"));
        if(!plan.save().equals(tag))throw new IllegalArgumentException("Invalid manifest tag");
        return plan;
    }
    void report(JsonObject out){
        var list=new JsonArray();receipts.forEach(list::add);
        out.add("loads",list);out.addProperty("ordinary",ordinary);
    }
}
