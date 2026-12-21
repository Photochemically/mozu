package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import net.minecraft.nbt.*;
import java.util.*;

/** Complete slot proof. Optional counts follow first-seen destination order, never FIFO. */
record DrainPlan(List<Integer> receipts,int ordinary,List<Integer> targets) {
    DrainPlan(List<Integer> receipts,int ordinary){this(receipts,ordinary,List.of());}
    DrainPlan {
        receipts=List.copyOf(receipts);
        if(receipts.isEmpty()||receipts.size()>64||ordinary<0||ordinary>=64)
            throw new IllegalArgumentException("Invalid slot manifest");
        targets=List.copyOf(targets);
        if(targets.size()==1||targets.size()>64||targets.stream().anyMatch(n->n<1||n>64)
                ||targets.stream().mapToInt(Integer::intValue).sum()>64)
            throw new IllegalArgumentException("Invalid split inventory counts");
        int last=0;
        for(int n:receipts){
            if(n<=last||n>RewardReceipts.MAX)throw new IllegalArgumentException("Invalid receipt order");
            last=n;
        }
    }
    CompoundTag save(){
        var tag=new CompoundTag();tag.putInt("Ordinary",ordinary);
        if(!targets.isEmpty())tag.putIntArray("Targets",targets.stream().mapToInt(Integer::intValue).toArray());
        tag.putIntArray("Loads",receipts.stream().mapToInt(Integer::intValue).toArray());
        return tag;
    }
    static DrainPlan read(CompoundTag tag){
        var ids=tag.getIntArray("Loads");
        if(ids.length>64)throw new IllegalArgumentException("Invalid slot size");
        var targets=tag.getIntArray("Targets");
        if(targets.length>64)throw new IllegalArgumentException("Too many destinations");
        var plan=new DrainPlan(Arrays.stream(ids).boxed().toList(),tag.getInt("Ordinary"),Arrays.stream(targets).boxed().toList());
        if(!plan.save().equals(tag))throw new IllegalArgumentException("Invalid manifest tag");
        return plan;
    }
    void report(JsonObject out){
        var list=new JsonArray();receipts.forEach(list::add);
        if(!targets.isEmpty()){
            var counts=new JsonArray();targets.forEach(counts::add);out.add("targets",counts);
        }
        out.add("loads",list);out.addProperty("ordinary",ordinary);
    }
}
