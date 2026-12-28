package dev.expedition.exchange;

import java.util.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/** Read-only comparison. Per-session, no item restoration, no raw item data in messages or logs. */
public final class GearCheck {
    static final int MAX_BYTES=65536;
    private static final Map<UUID,Sample> baseline=new HashMap<>();

    record Sample(String item, int enchantability, int durability, int damage, int prior, Tag enchants, Tag affixes) {
        static Sample read(String item, int value, int durability, CompoundTag root) {
            if(durability<=0 || (!item.startsWith("silentgear:") && !Maintenance.accepts(item)
                    && (root==null || !root.contains("affix_data",Tag.TAG_COMPOUND)))) return null;
            int damage=root==null?0:root.getInt("Damage");
            int prior=root==null?0:root.getInt("RepairCost");
            Tag enchants=root==null?null:root.get("Enchantments");
            Tag affixes=root==null?null:root.get("affix_data");
            if ((enchants!=null && enchants.getId()!=Tag.TAG_LIST)
                    || (affixes!=null && affixes.getId()!=Tag.TAG_COMPOUND)) return null;
            long bytes=(enchants==null?0L:enchants.sizeInBytes())+(affixes==null?0L:affixes.sizeInBytes());
            if (bytes>MAX_BYTES) return null;
            return new Sample(item,value,durability,damage,prior,enchants==null?null:enchants.copy(),affixes==null?null:affixes.copy());
        }

        String diff(Sample now) {
            if (!item.equals(now.item)) throw new IllegalArgumentException("Different item type");
            return "附魔值 "+enchantability+" → "+now.enchantability+"，最大耐久 "+durability+" → "+now.durability
                +"，损耗 "+damage+" → "+now.damage+"，铁砧既有费用 "+prior+" → "+now.prior
                +"。附魔"+change(enchants,now.enchants)+"，神化数据（含孔位与宝石）"+change(affixes,now.affixes)+"。"
                +detail(affixes,now.affixes);
        }

        private static String detail(Tag before,Tag after) {
            if(before==null && after==null) return "";
            var a=before instanceof CompoundTag t?t:new CompoundTag();
            var b=after instanceof CompoundTag t?t:new CompoundTag();
            return "已写入的孔位 "+a.getInt("sockets")+" → "+b.getInt("sockets")
                +"，宝石"+change(a.get("gems"),b.get("gems"))+"，词缀"+change(a.get("affixes"),b.get("affixes"))+"。";
        }

        private static String change(Tag before, Tag after) {
            if (!Objects.equals(before,after)) return "有变化";
            return before==null || (before instanceof ListTag l && l.isEmpty()) || (before instanceof CompoundTag t && t.isEmpty())
                ?"两次均无记录":"记录相同";
        }
    }

    static int inspect(ServerPlayer player, String action) {
        var id=player.getUUID();
        if (action.equals("clear")) {
            baseline.remove(id);
            return reply(player,"已清除本次对照。",1);
        }
        if (action.equals("mark")) baseline.remove(id);
        var hand=player.getMainHandItem();
        String key=BuiltInRegistries.ITEM.getKey(hand.getItem()).toString();
        if (!key.startsWith("silentgear:") && !Exchange.loaded.service().targets().containsKey(key)
                && (hand.getTag()==null || !hand.getTag().contains("affix_data",Tag.TAG_COMPOUND)))
            return reply(player,"请主手持有寂静装备、工业维护装备或有神化数据的耐久装备。",0);
        // Some integrations create empty tags in their getters. Query only a copy.
        var copy=hand.copy();
        Sample now=Sample.read(key,copy.getEnchantmentValue(),copy.getMaxDamage(),hand.getTag());
        if (now==null) return reply(player,"需要有耐久的装备，且强化数据格式与大小正常。",0);
        if (action.equals("mark")) {
            baseline.put(id,now);
            return reply(player,"已记录 "+key+"。换件、重铸或维护后，拿同一件装备执行 /mozu gear compare。退出服务器后记录清除。",1);
        }
        if (action.equals("compare")) {
            var old=baseline.get(id);
            if (old==null) return reply(player,"请先执行 /mozu gear mark。",0);
            if (!old.item().equals(key)) return reply(player,"装备种类与记录不符，已保留原对照。",0);
            return reply(player,old.diff(now)+"请确认比较的是同一件装备。",1);
        }
        return reply(player,"附魔值 "+now.enchantability()+"，最大耐久 "+now.durability()
            +"，损耗 "+now.damage()+"，铁砧既有费用 "+now.prior()
            +"。用 /mozu gear mark 记录，换件或维护后用 /mozu gear compare 核对。",1);
    }

    private static int reply(ServerPlayer player,String text,int status) {
        player.sendSystemMessage(Component.literal(text));
        return status;
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) baseline.remove(player.getUUID());
    }
    @SubscribeEvent public static void stopped(ServerStoppedEvent event) { baseline.clear(); }
}
