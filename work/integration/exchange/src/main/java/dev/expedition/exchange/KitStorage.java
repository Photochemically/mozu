package dev.expedition.exchange;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;

/** Protect the kit contents even when another resource pack enables dynamic IE recycling. */
public final class KitStorage {
    private KitStorage() {}
    public static boolean occupied(ItemStack stack) {
        var tag=stack.getTag();
        return tag!=null && tag.contains("Storage") && occupied(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(),tag);
    }
    static boolean occupied(String id,CompoundTag tag) {
        return switch(id) {
            case "silentgear:very_crude_repair_kit","silentgear:crude_repair_kit","silentgear:sturdy_repair_kit",
                 "silentgear:crimson_repair_kit","silentgear:azure_repair_kit" ->
                tag!=null && tag.contains("Storage")
                    && (!(tag.get("Storage") instanceof CompoundTag contents) || !contents.isEmpty());
            default -> false;
        };
    }
}
