package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.ExteriorStructure;
import dev.expedition.bridge.domain.ExteriorStructure.Source;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.*;
import java.util.*;

/** Private to one signed building fill. No global rolls, RNG changes, persistent NBT edits or player lookups. */
public final class ApoTrace {
    public interface Scope {
        ApoTrace expedition$trace();
        void expedition$trace(ApoTrace value);
    }
    record Mark(Source source,ItemStack base,ItemStack after) {}
    private final IdentityHashMap<ItemStack,ItemStack> originals=new IdentityHashMap<>();
    private final IdentityHashMap<ItemStack,Mark> changes=new IdentityHashMap<>();
    private boolean started,closed;
    private int uncertain;
    final RawLoot raw;
    private ApoTrace(LootTable table) {raw=new RawLoot(RawLoot.id(table));}
    public static void begin(Container box,LootTable table,long seed,LootContext ctx) {
        if(ExteriorFill.observes(box,table,seed,ctx))
            ((Scope)(Object)ctx).expedition$trace(new ApoTrace(table));
    }
    static ApoTrace detach(LootContext ctx) {
        var scope=(Scope)(Object)ctx;
        var trace=scope.expedition$trace();scope.expedition$trace(null);return trace;
    }
    static String rarity(ItemStack stack) {
        var n=stack.getTag();
        return n==null?"":n.getCompound("affix_data").getString("rarity");
    }
    public static void original(List<ItemStack> items,LootContext ctx) {
        var trace=((Scope)(Object)ctx).expedition$trace();
        if(trace==null || trace.started || items.size()>512)return;
        trace.started=true;
        for(var stack:items)if(stack.getCount()==1 && rarity(stack).isEmpty() && !trace.changes.containsKey(stack))
            trace.originals.put(stack,stack.copy());
    }
    public static void converted(List<ItemStack> items,LootContext ctx) {
        var trace=((Scope)(Object)ctx).expedition$trace();
        if(trace==null || !trace.started || trace.closed)return;
        trace.closed=true;
        for(var stack:items) {
            var original=trace.originals.get(stack);
            if(original!=null && !rarity(stack).isEmpty())trace.mark(stack,original,Source.CONVERSION);
        }
        trace.originals.clear();
    }
    public static void appended(ItemStack stack,LootContext ctx,boolean gem) {
        var trace=((Scope)(Object)ctx).expedition$trace();
        if(trace!=null)trace.mark(stack,null,gem?Source.GEM:Source.EXTRA);
    }
    private void mark(ItemStack stack,ItemStack original,Source source) {
        if(stack.getCount()!=1 || ExteriorStructure.rank(rarity(stack))<0 || changes.containsKey(stack)
                || (original!=null && original.getItem()!=stack.getItem())) {
            changes.remove(stack);uncertain++;return;
        }
        changes.put(stack,new Mark(source,original,stack.copy()));
    }
    static <T> boolean attributable(List<T> generated,T value,boolean unchanged) {
        return unchanged && GemFill.uniqueIndex(generated,value)>=0;
    }
    Mark claim(List<ItemStack> generated,ItemStack stack) {
        var result=changes.remove(stack);
        if(result!=null) {
            if(attributable(generated,stack,stack.getCount()==1 && ItemStack.isSameItemSameTags(result.after,stack)))return result;
            uncertain++;
        }
        return null;
    }
    int unresolved(){return Math.min(512,uncertain+changes.size());}
}
