package dev.expedition.exchange;

import java.util.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/** Edit only a vanilla enchantment level and, for anvil work, the prior work penalty.
 * Never rebuild a list from getAllEnchantments: virtual effects must not become permanent. */
final class ArmorTags {
    private ArmorTags() {}
    static Map<String,Integer> read(CompoundTag tag) {
        if(tag==null)return Map.of();
        if(tag.sizeInBytes()>GearCheck.MAX_BYTES || tag.contains("StoredEnchantments")
                || EnhancementSafety.gems(tag.get("affix_data"))==EnhancementSafety.State.INVALID)return null;
        for(String name:List.of("Damage","RepairCost"))
            if(tag.contains(name) && (!tag.contains(name,Tag.TAG_INT) || tag.getInt(name)<0))return null;
        if(!tag.contains("Enchantments"))return Map.of();
        if(!(tag.get("Enchantments") instanceof ListTag list) || list.size()>64)return null;
        var levels=new HashMap<String,Integer>();
        for(Tag entry:list){
            if(!(entry instanceof CompoundTag e) || !e.contains("id",Tag.TAG_STRING)
                    || !e.contains("lvl",Tag.TAG_SHORT))return null;
            String key=e.getString("id");
            int level=e.getShort("lvl");
            if(level<1 || level>255 || !key.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")
                    || levels.putIfAbsent(key,level)!=null)return null;
        }
        return levels;
    }

    static CompoundTag apply(CompoundTag input,Tempering.Mark mark,Integer newPrior) {
        var levels=read(input);
        if(levels==null || mark.rank()<1 || mark.rank()>4)return null;
        int old=levels.getOrDefault(mark.enchantment(),0);
        if(newPrior==null ? !levels.isEmpty() : (newPrior<1 || old+1!=mark.rank()))return null;
        var out=input==null?new CompoundTag():input.copy();
        var list=out.getList("Enchantments",Tag.TAG_COMPOUND);
        if(old==0){
            var entry=new CompoundTag();
            entry.putString("id",mark.enchantment());
            entry.putShort("lvl",(short)mark.rank());
            list.add(entry);
        } else for(Tag entry:list){
            var e=(CompoundTag)entry;
            if(mark.enchantment().equals(e.getString("id")))e.putShort("lvl",(short)mark.rank());
        }
        out.put("Enchantments",list);
        if(newPrior!=null)out.putInt("RepairCost",newPrior);
        return read(out)==null?null:out;
    }
}
