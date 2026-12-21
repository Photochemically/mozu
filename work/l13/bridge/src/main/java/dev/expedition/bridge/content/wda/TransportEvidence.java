package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import net.minecraft.nbt.*;
import java.util.*;
import java.util.function.IntFunction;

/** One physical half of a block inventory. Never expose raw slot tags in a diagnostic. */
final class TransportEvidence {
    enum Phase { TRACKED, MOUNTED, UNLOADING, LANDED, CHECKED, ERROR }
    enum Issue { UNSUPPORTED, WRONG_CARRIER, REPLACED, SOURCE_OCCUPIED, ACCOUNT_CHANGED, WRONG_DESTINATION }
    record Manifest(List<CompoundTag> slots,int count) {
        static Manifest read(int size,IntFunction<CompoundTag> read){
            if(size!=27)throw new IllegalArgumentException("Expected a physical inventory");
            var rows=new ArrayList<CompoundTag>(size);
            long bytes=0;
            int count=0;
            for(int i=0;i<size;i++){
                var tag=read.apply(i);
                if((bytes+=tag.sizeInBytes())>1024*1024)throw new IllegalArgumentException("Inventory too large");
                if(!tag.isEmpty()){
                    int n=tag.getByte("Count");
                    if(tag.getString("id").isEmpty() || !tag.contains("Count",Tag.TAG_BYTE) || n<=0 || n>64)
                        throw new IllegalArgumentException("Unverified inventory contents");
                    count+=n;
                }
                rows.add(tag.copy());
            }
            return new Manifest(List.copyOf(rows),count);
        }
        int changes(Manifest next){
            int changes=0;
            for(int i=0;i<slots.size();i++)if(!slots.get(i).equals(next.slots.get(i)))changes++;
            return changes;
        }
    }
    private final String sample,kind;
    private final String run=java.util.UUID.randomUUID().toString();
    private final List<Manifest> stages=new ArrayList<>();
    private Issue error;
    private boolean moved;
    Phase phase(){return error==null?Phase.values()[stages.size()-1]:Phase.ERROR;}
    TransportEvidence(String sample,String kind,Manifest origin){
        if(origin.count()==0)throw new IllegalArgumentException("空箱不足以验证库存搬运");
        this.sample=sample;this.kind=kind;stages.add(origin);
    }
    void fail(Issue issue){if(error==null)error=Objects.requireNonNull(issue);}
    void record(Phase required,Manifest value){
        if(required!=phase() || stages.size()>=4)throw new IllegalStateException("Unexpected inventory stage");
        stages.add(Objects.requireNonNull(value));
    }
    void finish(Manifest value,boolean moved,boolean originalGone,boolean sameBudget){
        if(phase()!=Phase.LANDED)throw new IllegalStateException("No landing");
        if(!sameBudget){fail(Issue.ACCOUNT_CHANGED);return;}
        if(moved && !originalGone){fail(Issue.SOURCE_OCCUPIED);return;}
        this.moved=moved;
        stages.add(value);
    }
    JsonObject report(){
        var out=new JsonObject();out.addProperty("run",run);out.addProperty("sample",sample);out.addProperty("kind",kind);
        out.addProperty("phase",phase().name());
        if(error!=null)out.addProperty("issue",error.name());
        var counts=new JsonArray();var changes=new JsonArray();
        for(int i=0;i<stages.size();i++){
            counts.add(stages.get(i).count);
            if(i>0)changes.add(stages.get(i-1).changes(stages.get(i)));
        }
        out.add("counts",counts);out.add("changedSlots",changes);
        if(phase()==Phase.CHECKED)out.addProperty("moved",moved);
        return out;
    }
}
