package dev.expedition.exchange;

import java.util.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.ModList;
import net.silentchaos512.gear.api.stats.ItemStats;
import net.silentchaos512.gear.gear.part.PartData;
import net.silentchaos512.gear.util.GearData;
import net.silentchaos512.gear.util.GearHelper;
import static dev.expedition.exchange.Weaves.*;

/** All native reads use a copy. Silent Gear getters can create tags, even on preview. */
final class SilentParts {
    static final Set<String> TOOLS=Set.of("silentgear:pickaxe","silentgear:shovel","silentgear:hoe");
    static final List<String> ARMOR=List.of("silentgear:boots","silentgear:leggings","silentgear:chestplate","silentgear:helmet");
    static boolean accepts(String id){return TOOLS.contains(id) || ARMOR.contains(id);}
    static String key(ItemStack item){return BuiltInRegistries.ITEM.getKey(item.getItem()).toString();}
    static boolean active(){return !Exchange.loaded.weaves().rules().isEmpty() && ModList.get().isLoaded("silentgear");}

    static int available(Weaves rules) {
        if(!active())return 0;
        return rules.countAvailable(Native::loaded);
    }

    // MaterialList silently discards unknown entries. Never let a missing material turn a blend into a pure part.
    record Pure(Material material,int count) {}
    static Pure pure(Slot slot,CompoundTag tag) {
        if(tag==null)return null;
        var materials=tag.getList("Materials",Tag.TAG_COMPOUND);
        if(materials.isEmpty() || materials.size()>16)return null;
        Material found=null;
        int count=0;
        for(int i=0;i<materials.size();i++) {
            var row=materials.getCompound(i);
            var mat=Material.from(row.getString("ID"));
            if(mat==null || !mat.slots.contains(slot) || found!=null && found!=mat)return null;
            found=mat;
            int n=row.contains("Count")?row.getInt("Count"):1;
            if(n<1 || n>16 || row.contains("Count") && !row.contains("Count",Tag.TAG_BYTE))return null;
            count+=n;
        }
        if(count>(slot==Slot.main?16:slot==Slot.rod?2:1))return null;
        return new Pure(found,count);
    }

    static int size(CompoundTag tag) {
        if(tag==null || tag.sizeInBytes()>GearCheck.MAX_BYTES)return 0;
        int count=tag.getCompound("SGear_Data").getCompound("Construction").getList("Parts",Tag.TAG_COMPOUND).size();
        return count<=24?count:0;
    }
    record View(Layout layout,float work,float repair) {}
    // A field kit needs a working helmet, even when the optional specialty rules are disabled.
    static boolean soundHelmet(ItemStack item) {
        if(!ModList.get().isLoaded("silentgear") || !key(item).equals("silentgear:helmet") || item.getCount()!=1)return false;
        int count=size(item.getTag());
        if(count==0)return false;
        try {return Native.sound(item.copy(),count);}
        catch(RuntimeException malformed){return false;}
    }
    static View inspect(ItemStack item,boolean details) {
        var id=key(item);
        if(!accepts(id) || item.getCount()!=1 || !active())return null;
        int count=size(item.getTag());
        if(count==0)return null;
        try {return Native.view(item.copy(),TOOLS.contains(id),count,details);}
        catch(RuntimeException malformed){return null;}
    }
    static Part loose(ItemStack item) {
        if(item.isEmpty())return null;
        boolean substitute=key(item).equals("mutantmonsters:mutant_skeleton_limb");
        var slot=substitute?Slot.rod:Slot.from(key(item));
        if(slot==null || slot==Slot.main || !active() || item.getTag()==null && !substitute
                || item.getTag()!=null && item.getTag().sizeInBytes()>GearCheck.MAX_BYTES)return null;
        try {return Native.loose(item.copy(),slot,substitute);}
        catch(RuntimeException malformed){return null;}
    }

    private static final class Native {
        static boolean sound(ItemStack copy,int count) {
            return !GearData.isExampleGear(copy) && !GearData.hasLockedStats(copy) && !GearHelper.isBroken(copy)
                && GearHelper.isValidGear(copy) && GearData.getConstructionParts(copy).size()==count;
        }
        static boolean loaded(Material material) {
            var key=net.minecraft.resources.ResourceLocation.parse(material.id());
            var found=net.silentchaos512.gear.gear.material.MaterialManager.get(key);
            return found!=null && key.equals(found.getId());
        }
        static Part resolve(PartData part,Slot slot) {
            var stack=part.getCraftingItem();
            var mat=pure(slot,stack.getTag());
            if(mat==null || !key(stack).equals(part.getId().toString()) || stack.isEmpty())return null;
            var materials=part.getMaterials();
            if(materials.size()!=mat.count)return null;
            var grade=Quality.MAX;
            for(var instance:materials) {
                if(!instance.getMaterialId().toString().equals(mat.material.id()) || !instance.allowedInPart(part.getType()))return null;
                grade=Quality.lower(grade,Quality.valueOf(instance.getGrade().name()));
            }
            return new Part(slot,mat.material,grade);
        }
        static Part loose(ItemStack item,Slot slot,boolean substitute) {
            var part=PartData.from(item,substitute);
            return part!=null && Slot.from(part.getType().getName().toString())==slot ? resolve(part,slot):null;
        }
        static View view(ItemStack copy,boolean tool,int expected,boolean details) {
            if(GearData.isExampleGear(copy) || GearData.hasLockedStats(copy) || GearHelper.isBroken(copy)
                    || tool && (GearHelper.isUnbreakable(copy) || !copy.isDamageableItem())
                    || !GearHelper.isValidGear(copy))return null;
            var parts=GearData.getConstructionParts(copy);
            if(parts.size()!=expected)return null;
            var used=EnumSet.noneOf(Slot.class);
            var selected=new EnumMap<Slot,Material>(Slot.class);
            var grades=new EnumMap<Slot,Quality>(Slot.class);
            for(var part:parts) {
                var slot=Slot.from(part.getType().getName().toString());
                if(slot==null)continue;
                if(!used.add(slot) || !slot.accepts(tool))return null;
                var value=resolve(part,slot);
                if(value!=null) {
                    selected.put(slot,value.mat());
                    if(value.grade()!=Quality.NONE)grades.put(slot,value.grade());
                }
            }
            if(!used.contains(Slot.main) || tool && !used.contains(Slot.rod))return null;
            return new View(new Layout(tool,selected,grades),
                !details?0:GearData.getStat(copy,tool?ItemStats.HARVEST_SPEED:ItemStats.MAGIC_ARMOR),
                !details?0:GearData.getStat(copy,ItemStats.REPAIR_EFFICIENCY));
        }
    }
}
