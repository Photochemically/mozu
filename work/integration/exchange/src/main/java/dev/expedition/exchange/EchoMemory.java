package dev.expedition.exchange;

import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

/** Pure validation on copies. Leave stacks and capability-bearing items untouched. */
final class EchoMemory {
    static ListTag oldLore(){
        var lore=new ListTag();
        for(String text:new String[]{"对空使用 · 缓降 10 秒、速度 8 秒","冷却 45 秒，海与灰共鸣后 25 秒","用作普通回响碎片合成会消耗遗物"})
            lore.add(StringTag.valueOf(Component.Serializer.toJson(Component.literal(text).withStyle(ChatFormatting.GRAY))));
        return lore;
    }
    static CompoundTag upgrade(CompoundTag saved){
        if(!"minecraft:echo_shard".equals(saved.getString("id")) || !saved.contains("Count",net.minecraft.nbt.Tag.TAG_BYTE)
                || saved.getByte("Count")!=1 || !WorldRules.relic(saved.getCompound("tag")) || saved.contains("ForgeCaps"))return null;
        var fresh=saved.copy();
        fresh.putString("id","expedition_exchange:weightless_echo");
        var tag=fresh.getCompound("tag");
        tag.remove(WorldRules.RELIC);
        var display=tag.getCompound("display");
        if(oldLore().equals(display.get("Lore")))display.remove("Lore");
        if(display.isEmpty() && tag.contains("display",net.minecraft.nbt.Tag.TAG_COMPOUND))tag.remove("display");
        if(tag.isEmpty())fresh.remove("tag");
        return fresh;
    }
    static Vec3 brake(Vec3 v){
        return v.y<0?new Vec3(v.x*.12,Math.max(v.y,-.08),v.z*.12):v;
    }
}
