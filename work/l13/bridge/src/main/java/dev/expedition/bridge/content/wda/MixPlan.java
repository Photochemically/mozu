package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import net.minecraft.nbt.*;
import java.util.*;

/** New output units only. Each previous stack, if present, remains in its own
 * slot. Input and carry bundle numbers must be pairwise disjoint. */
record MixPlan(List<Debit> inputs,YieldPlan outputs,List<Integer> prior) {
    record Debit(int bundle,int units){}
    MixPlan {
        inputs=List.copyOf(inputs);prior=List.copyOf(prior);
        if(inputs.isEmpty()||inputs.size()>18||prior.size()!=outputs.products().size())
            throw new IllegalArgumentException("Invalid mix dimensions");
        var ids=new HashSet<Integer>();
        for(var row:inputs)if(row.bundle<=0||row.units<1||row.units>64||!ids.add(row.bundle))
            throw new IllegalArgumentException("Duplicate or invalid input");
        for(int id:prior)if(id<0||id!=0&&!ids.add(id))throw new IllegalArgumentException("Invalid carry");
    }
    CompoundTag save(){
        var n=outputs.save();
        n.putIntArray("Debits",inputs.stream().flatMapToInt(p->java.util.stream.IntStream.of(p.bundle,p.units)).toArray());
        n.putIntArray("Prior",prior);return n;
    }
    static MixPlan read(CompoundTag tag){
        int[] rows=tag.getIntArray("Debits");
        if(rows.length>36||(rows.length&1)!=0)throw new IllegalArgumentException("Invalid recipe inputs");
        var d=new ArrayList<Debit>();
        for(int i=0;i<rows.length;i+=2)d.add(new Debit(rows[i],rows[i+1]));
        var y=tag.copy();y.remove("Debits");y.remove("Prior");
        var plan=new MixPlan(d,YieldPlan.read(y),Arrays.stream(tag.getIntArray("Prior")).boxed().toList());
        if(!plan.save().equals(tag))throw new IllegalArgumentException("Invalid recipe record");
        return plan;
    }
    void report(JsonObject n){
        var list=new JsonArray();
        for(var d:inputs){var p=new JsonObject();p.addProperty("bundle",d.bundle);p.addProperty("units",d.units);list.add(p);}
        n.add("inputs",list);
        var products=outputs.report();
        for(int i=0;i<prior.size();i++)products.get(i).getAsJsonObject().addProperty("prior",prior.get(i));
        n.add("products",products);
    }
}
