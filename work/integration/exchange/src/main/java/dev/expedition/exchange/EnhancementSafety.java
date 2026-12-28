package dev.expedition.exchange;

import java.util.Objects;
import java.util.function.ToIntFunction;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.player.ItemTooltipEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/** Never refund or clone gems. Let Apotheosis withdraw them using its own recipe. */
public final class EnhancementSafety {
    private EnhancementSafety() {}

    enum State { EMPTY, INLAID, INVALID }

    static State gems(Tag data) {
        if(data==null) return State.EMPTY;
        if(!(data instanceof CompoundTag affix)) return State.INVALID;
        var raw=affix.get("gems");
        if(raw==null) return State.EMPTY;
        if(!(raw instanceof ListTag list) || list.size()>256 || list.sizeInBytes()>GearCheck.MAX_BYTES)
            return State.INVALID;
        boolean filled=false;
        for(var value:list) {
            if(!(value instanceof CompoundTag entry)) return State.INVALID;
            if(entry.isEmpty()) continue;
            if(!entry.contains("id",Tag.TAG_STRING) || !entry.contains("Count",Tag.TAG_ANY_NUMERIC))
                return State.INVALID;
            var id=entry.getString("id");
            if("minecraft:air".equals(id) && entry.getDouble("Count")==0 && entry.size()==2) continue;
            if(id.isBlank() || "minecraft:air".equals(id) || entry.getDouble("Count")!=1) return State.INVALID;
            filled=true;
        }
        return filled?State.INLAID:State.EMPTY;
    }

    public static boolean protectedInput(ItemStack input) {
        var root=input.getTag();
        return root!=null && (gems(root.get("affix_data"))!=State.EMPTY || KitStorage.occupied(input));
    }

    @SubscribeEvent
    public static void hint(ItemTooltipEvent event) {
        var item=event.getItemStack();
        var root=item.getTag();
        if(root==null) return;
        var state=gems(root.get("affix_data"));
        String hint=switch(state) {
            case INLAID -> "拆解前先用神化的摘除符石取下宝石。重铸可保留宝石。";
            case INVALID -> "镶嵌数据异常，已暂停拆解，请先检查原装备。";
            default -> KitStorage.occupied(item)?"拆解前请先取出维修材料。":null;
        };
        if(hint!=null) event.getToolTip().add(Component.literal(hint).withStyle(ChatFormatting.GOLD));
    }

    /** Both the native choice previews and the live result slot must pass. */
    public static ItemStack preview(ItemStack source,ItemStack result,ToIntFunction<ItemStack> sockets) {
        if(result.isEmpty()) return result;
        if(source.isEmpty() || source.getItem()!=result.getItem() || source.getCount()!=1 || result.getCount()!=1)
            return ItemStack.EMPTY;
        if(!preserves(source.getTag(),result.getTag())) return ItemStack.EMPTY;
        int before=sockets.applyAsInt(source),after=sockets.applyAsInt(result);
        return usableSockets(source.getTag(),before,after)?result:ItemStack.EMPTY;
    }

    // Apotheosis also posts GetItemSocketsEvent. An intact list alone cannot guarantee a usable gem.
    static boolean usableSockets(CompoundTag root,int before,int after) {
        if(before<0 || after<before) return false;
        if(root==null) return true;
        var list=root.getCompound("affix_data").getList("gems",Tag.TAG_COMPOUND);
        for(int i=after;i<list.size();i++) {
            var entry=list.getCompound(i);
            if(!entry.isEmpty() && !"minecraft:air".equals(entry.getString("id"))) return false;
        }
        return true;
    }

    // Only affix rolls, rarity, the generated name and additional sockets belong to the reroll.
    // Compare ordinary item data too, including mod parts, material grades and paid enchantments.
    static boolean preserves(CompoundTag source,CompoundTag result) {
        if(result==null || !result.contains("affix_data",Tag.TAG_COMPOUND)) return false;
        if(source==null) source=new CompoundTag();
        if(source.contains("affix_data") && !source.contains("affix_data",Tag.TAG_COMPOUND)) return false;
        var before=source.getCompound("affix_data");
        var after=result.getCompound("affix_data");
        if(gems(before)==State.INVALID || gems(after)==State.INVALID ||
                !Objects.equals(before.get("gems"),after.get("gems"))) return false;
        int old=sockets(before),now=sockets(after);
        if(old<0 || now<old || !after.contains("affixes",Tag.TAG_COMPOUND) ||
                !after.contains("rarity",Tag.TAG_STRING)) return false;
        for(String key:before.getAllKeys()) {
            if(key.equals("name") || key.equals("rarity") || key.equals("affixes") || key.equals("sockets")) continue;
            if(!before.get(key).equals(after.get(key))) return false;
        }
        for(String key:source.getAllKeys()) {
            if(!key.equals("affix_data") && !source.get(key).equals(result.get(key))) return false;
        }
        for(String key:result.getAllKeys()) {
            if(key.equals("affix_data") || source.contains(key)) continue;
            if(!key.equals("Damage") || result.getInt(key)!=0) return false;
        }
        return true;
    }

    private static int sockets(CompoundTag data) {
        if(!data.contains("sockets")) return 0;
        return data.contains("sockets",Tag.TAG_INT)?data.getInt("sockets"):-1;
    }
}
