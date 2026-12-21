package dev.expedition.bridge.content.wda;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.nbt.*;
import java.util.*;

/** One input, actual ordered outputs. Branches are disjoint from all normal
 * event numbers. Split the original value in 1/36 point units, never add value. */
record YieldPlan(List<Output> products) {
    record Output(CompoundTag item,int count){}
    YieldPlan {
        products=List.copyOf(products);
        if(products.isEmpty()||products.size()>16)throw new IllegalArgumentException("Unexpected output count");
        int bytes=0;
        for(var p:products){
            var n=p.item;
            String id=n.getString("id");
            bytes+=n.sizeInBytes();
            if(bytes>8192 || p.count<1 || p.count>64 || n.getInt("Count")!=1 || id.length()>160
                    || !id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+") || id.equals("minecraft:air"))
                throw new IllegalArgumentException("Invalid product");
        }
    }
    int units(){return products.stream().mapToInt(Output::count).sum();}
    static int branch(int event,int index){return event+RewardReceipts.MAX*index;}
    static long share(long total,int units,int offset,int count){
        if(total<0||units<1||offset<0||count<=0||offset>units-count)
            throw new IllegalArgumentException("Invalid share");
        return Math.multiplyExact(total,offset+count)/units-Math.multiplyExact(total,offset)/units;
    }
    CompoundTag save(){
        var list=new ListTag();
        for(var p:products){
            var n=new CompoundTag();n.put("Item",p.item.copy());n.putInt("Units",p.count);list.add(n);
        }
        var out=new CompoundTag();out.put("Products",list);return out;
    }
    static YieldPlan read(CompoundTag n){
        var list=n.getList("Products",Tag.TAG_COMPOUND);
        if(list.size()>16)throw new IllegalArgumentException("Too many products");
        var items=new ArrayList<Output>();
        for(int i=0;i<list.size();i++){
            var p=list.getCompound(i);items.add(new Output(p.getCompound("Item"),p.getInt("Units")));
        }
        var plan=new YieldPlan(items);
        if(!plan.save().equals(n))throw new IllegalArgumentException("Malformed product list");
        return plan;
    }
    JsonArray report(){
        var a=new JsonArray();
        for(var p:products){
            var n=new JsonObject();n.addProperty("item",p.item.getString("id"));n.addProperty("count",p.count);a.add(n);
        }
        return a;
    }
}
