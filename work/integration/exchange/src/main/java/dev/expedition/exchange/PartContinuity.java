package dev.expedition.exchange;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.item.ItemStack;

/** Validate the result copy, never the live inventory. A missing enchantment is not a license
 * to grant it again. In particular a removed part must lose its trait enchantments. */
public final class PartContinuity {
    private PartContinuity() {}

    public static ItemStack fromGrid(CraftingContainer grid,ItemStack out) {
        if(out.isEmpty()) return out;
        ItemStack base=ItemStack.EMPTY;
        for(int slot=0;slot<grid.getContainerSize();slot++) {
            var stack=grid.getItem(slot);
            if(stack.isEmpty() || stack.getItem()!=out.getItem()) continue;
            if(!base.isEmpty()) return ItemStack.EMPTY;
            base=stack;
        }
        return check(base,out);
    }

    public static ItemStack check(ItemStack base,ItemStack out) {
        if(out.isEmpty() || !base.hasTag()) return out;
        if(base.getItem()!=out.getItem() || base.getCount()!=1 || out.getCount()!=1) return ItemStack.EMPTY;
        var origin=base.getTag();
        if(!origin.contains("Enchantments") && !origin.contains("affix_data")) return out;
        var copy=out.copy();
        return retain(origin,copy.getTag())?copy:ItemStack.EMPTY;
    }

    private static Map<String,CompoundTag> ordinary(CompoundTag data) {
        var entries=new LinkedHashMap<String,CompoundTag>();
        if(data==null || !data.contains("Enchantments")) return entries;
        if(!(data.get("Enchantments") instanceof ListTag list) || list.size()>256
                || list.sizeInBytes()>GearCheck.MAX_BYTES) return null;
        var seen=new HashSet<String>();
        for(Tag value:list) {
            if(!(value instanceof CompoundTag e) || !e.contains("id",Tag.TAG_STRING)
                    || !e.contains("lvl",Tag.TAG_ANY_NUMERIC)) return null;
            if(e.contains("SGearTrait") && !e.contains("SGearTrait",Tag.TAG_STRING)) return null;
            var id=e.getString("id");
            if(id.isBlank() || !seen.add(id) || e.getInt("lvl")<=0 || e.getDouble("lvl")!=e.getInt("lvl")) return null;
            var trait=e.getString("SGearTrait");
            if(!trait.isEmpty()) {
                // EnchantmentTrait.removeTraitEnchantments only drops a positive source level.
                int cut=trait.indexOf('#');
                if(cut<=0 || cut!=trait.lastIndexOf('#')) return null;
                try {
                    if(Integer.parseInt(trait.substring(cut+1))<=0) return null;
                } catch(NumberFormatException invalid) {
                    return null;
                }
                continue;
            }
            entries.put(id,e);
        }
        return entries;
    }

    // Return false to suppress an unsafe preview. Only equal real enchantments may recover
    // missing per-entry metadata stripped by the native id/lvl rewrite.
    static boolean retain(CompoundTag source,CompoundTag result) {
        var affix=source.get("affix_data");
        if(affix!=null && (!(affix instanceof CompoundTag) || result==null
                || !Objects.equals(affix,result.get("affix_data")))) return false;
        return mergeOrdinary(source,result);
    }

    // Native stat recalculation can run again after crafting. Enrich its fresh list only
    // when the ordinary set is unchanged. Do not veto the mod's own removal/config policy.
    public static void rebuild(CompoundTag source,ListTag next) {
        if(source==null || next.isEmpty() || !source.contains("Enchantments",Tag.TAG_LIST)) return;
        var wrapper=new CompoundTag();
        wrapper.put("Enchantments",next);
        mergeOrdinary(source,wrapper);
    }

    private static boolean mergeOrdinary(CompoundTag source,CompoundTag result) {
        var old=ordinary(source);
        var now=ordinary(result);
        if(old==null || now==null || !old.keySet().equals(now.keySet())) return false;
        for(var entry:old.entrySet()) {
            var next=now.get(entry.getKey());
            var prev=entry.getValue();
            if(next==null || prev.getInt("lvl")!=next.getInt("lvl")) return false;
            for(var key:prev.getAllKeys()) {
                if(key.equals("id") || key.equals("lvl") || key.equals("SGearTrait")) continue;
                if(next.contains(key) && !next.get(key).equals(prev.get(key))) return false;
            }
        }
        old.forEach((id,prev)->{
            var next=now.get(id);
            for(var key:prev.getAllKeys())
                if(!key.equals("SGearTrait") && !next.contains(key)) next.put(key,prev.get(key).copy());
        });
        return true;
    }
}
