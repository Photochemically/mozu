package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.CityReward;
import java.util.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.*;
import net.minecraftforge.registries.ForgeRegistries;

/** One top-level fill only. Observe the original split list before global modifiers, never reroll it. */
public final class RawLoot {
    private final String root;
    private final Segment segment;
    private List<ItemStack> rows;
    private Map<String,Integer> before;
    private final IdentityHashMap<ItemStack,ItemStack> marked=new IdentityHashMap<>();
    private boolean invalid;
    RawLoot(String id){root=id;segment=new Segment(id,CityReward.child(id));}
    static final class Segment {
        final String root,child;
        int depth,start=-1,end=-1;
        boolean invalid;
        Segment(String root,String child){this.root=root;this.child=child;}
        void enter(String id,int size) {
            if(depth==0 && !root.equals(id))invalid=true;
            if(depth==1 && !child.isEmpty() && child.equals(id)) {
                if(start>=0)invalid=true;
                start=size;
            }
            depth++;
        }
        void leave(String id,int size) {
            if(--depth<0)invalid=true;
            if(depth==1 && start>=0 && end<0) {
                if(!child.equals(id) || size<start)invalid=true;
                end=size;
            }
        }
        boolean valid(int size){return !invalid && depth==0 && start>=0 && end>=start && end<=size;}
    }
    private static RawLoot find(LootContext context) {
        var trace=((ApoTrace.Scope)(Object)context).expedition$trace();
        return trace==null?null:trace.raw;
    }
    static String id(LootTable table){return Objects.toString(table.getLootTableId(),"");}
    public static void begin(LootTable table,LootContext ctx,List<ItemStack> generated) {
        var trace=find(ctx);if(trace==null)return;
        if(trace.rows!=null || trace.before!=null || !trace.root.equals(id(table)))trace.invalid=true;
        else trace.rows=generated;
    }
    public static void child(LootTable table,LootContext ctx,boolean enter) {
        var trace=find(ctx);
        if(trace==null || trace.rows==null || trace.segment.child.isEmpty())return;
        if(enter)trace.segment.enter(id(table),trace.rows.size());
        else trace.segment.leave(id(table),trace.rows.size());
    }
    private static Map<String,Integer> tally(List<ItemStack> generated) {
        var result=new HashMap<String,Integer>();
        for(var stack:generated)if(!stack.isEmpty()) {
            if(stack.getCount()>64)return null;
            String id=Objects.toString(ForgeRegistries.ITEMS.getKey(stack.getItem()),"");
            if(id.isEmpty())return null;
            result.merge(id,stack.getCount(),Integer::sum);
        }
        return result;
    }
    public static void modifiers(LootTable table,LootContext ctx,List<ItemStack> generated) {
        var trace=find(ctx);if(trace==null)return;
        if(trace.rows!=generated || !trace.root.equals(id(table)) || generated.size()>512)trace.invalid=true;
        trace.rows=null;
        if(trace.invalid)return;
        trace.before=tally(generated);
        var seg=trace.segment;
        if(!seg.child.isEmpty() && !seg.valid(generated.size()))seg.invalid=true;
        if(!seg.child.isEmpty() && !seg.invalid)for(int i=seg.start;i<seg.end;i++){
            ItemStack stack=generated.get(i);
            if(!stack.isEmpty() && trace.marked.put(stack,stack.copy())!=null)seg.invalid=true;
        }
    }
    record Delta(int added,int removed,int eyes,int fruits,int bottles) {
        static Delta of(Map<String,Integer> before,Map<String,Integer> after) {
            int added=0,removed=0;
            for(var row:after.entrySet())added+=Math.max(0,row.getValue()-before.getOrDefault(row.getKey(),0));
            for(var row:before.entrySet())removed+=Math.max(0,row.getValue()-after.getOrDefault(row.getKey(),0));
            return new Delta(added,removed,gain(before,after,CityReward.EYE),gain(before,after,CityReward.FRUIT),
                    gain(after,before,CityReward.BOTTLE));
        }
        private static int gain(Map<String,Integer> before,Map<String,Integer> after,String key) {
            return Math.max(0,after.getOrDefault(key,0)-before.getOrDefault(key,0));
        }
    }
    Delta delta(List<ItemStack> generated) {
        if(invalid || before==null)return null;
        var after=tally(generated);
        return after==null?null:Delta.of(before,after);
    }
    // Require the original identity and count. Only a proven in-place affix conversion may change its tags.
    boolean match(List<ItemStack> generated,ItemStack stack,ApoTrace.Mark change) {
        var snapshot=marked.get(stack);
        if(snapshot==null)return false;
        var plain=change==null?stack:change.base();
        if(plain==null || !ApoTrace.attributable(generated,stack,snapshot.getCount()==plain.getCount()
                && ItemStack.isSameItemSameTags(snapshot,plain))) {segment.invalid=true;return false;}
        marked.remove(stack);return true;
    }
    boolean complete(){return !invalid && before!=null && segment.valid(512) && marked.isEmpty();}
}
