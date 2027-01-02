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
    private record Mark(Sample sample,GearFeedback.View view,SilentParts.View parts,WorkLog work,TemperReceipt.Note temper) {}
    // Identity only. Moving, re-crafting or swapping the stack can terminate a sampling window.
    static final class WorkLog {
        private final java.lang.ref.WeakReference<Object> target;
        private long attempts,saved;
        WorkLog(Object item){target=new java.lang.ref.WeakReference<>(item);}
        void record(Object item,boolean reduced) {
            if(item!=null && target.get()==item){attempts++;if(reduced)saved++;}
        }
        String message() {
            return attempts==0?"":"记录时原物件共判定 "+attempts+" 次，基础损耗少计 "+saved+" 点。仅统计同一物件，换件或移槽后请重新记录。";
        }
    }
    static void worked(ServerPlayer p,Object item,boolean reduced) {
        var mark=baseline.get(p.getUUID());
        if(mark!=null && mark.work()!=null)mark.work().record(item,reduced);
    }
    private static final Map<UUID,Mark> baseline=new HashMap<>();

    record Sample(String item, int enchantability, int durability, int damage, int prior, Tag enchants, Tag affixes) {
        static Sample read(String item, int value, int durability, CompoundTag root) {
            if(durability<=0 || (!item.startsWith("silentgear:") && !Maintenance.accepts(item) && !RelicWorkshop.accepts(item)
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
        var hand=player.getMainHandItem();
        String key=BuiltInRegistries.ITEM.getKey(hand.getItem()).toString();
        if (!key.startsWith("silentgear:") && !Exchange.loaded.tempering().targets().containsKey(key) && !Exchange.loaded.service().targets().containsKey(key)
                && (hand.getTag()==null || !hand.getTag().contains("affix_data",Tag.TAG_COMPOUND)))
            return reply(player,"请主手持有寂静装备、工业维护装备或有神化数据的耐久装备。",0);
        // Some integrations create empty tags in their getters. Query only a copy.
        var copy=hand.copy();
        Sample now=Sample.read(key,copy.getEnchantmentValue(),copy.getMaxDamage(),hand.getTag());
        if (now==null) return reply(player,"需要有耐久的装备，且强化数据格式与大小正常。",0);
        if (action.equals("mark")) {
            var parts=SilentParts.inspect(hand,true);
            var work=parts!=null && parts.layout().tool()?new WorkLog(hand):null;
            var temper=TemperReceipt.capture(player,hand);
            baseline.put(id,new Mark(now,GearFeedback.read(hand),parts,work,temper));
            player.sendSystemMessage(Component.literal("已记录 ").append(hand.getItem().getDescription())
                .append(temper==null?"，退出服务器后清除。改动后拿同一件装备":"，十分钟内可比一次强化的净消耗。改动后拿同一件装备").append(Exchange.action("比较","gear compare")));
            return 1;
        }
        if (action.equals("compare")) {
            var mark=baseline.get(id);
            if (mark==null) return reply(player,"请先执行 /mozu gear mark。",0);
            var old=mark.sample();
            if (!old.item().equals(key)) return reply(player,"装备种类与记录不符，已保留原对照。",0);
            reply(player,old.diff(now)+"请确认是同一件装备。",1);
            GearFeedback.report(player,old,mark.view(),now,GearFeedback.read(hand));
            TemperReceipt.report(player,mark.temper(),hand);
            PartGuide.compare(player,mark.parts(),SilentParts.inspect(hand,true));
            if(mark.work()!=null && !mark.work().message().isEmpty())reply(player,mark.work().message(),1);
            return 1;
        }
        var header=Component.literal("附魔值 "+now.enchantability()+" · 耐久 "+
                Math.max(0,now.durability()-now.damage())+"/"+now.durability()+" · 铁砧既有费用 "+now.prior());
        if(!AdventureDesk.assists(player)){
            if(SilentParts.accepts(key) && SilentParts.active())header.append(Exchange.action("部件专长","gear parts"));
            if(Exchange.loaded.sets().parts().containsKey(key))header.append(Exchange.action("试搭","gear set"));
            if(Exchange.loaded.tempering().targets().containsKey(key))header.append(Exchange.action("铁砧强化","gear enhance"));
            player.sendSystemMessage(header.append(Exchange.action("工具","tools all")));
            GearFeedback.report(player,null,null,now,GearFeedback.read(hand));
            return 1;
        }
        if(Exchange.loaded.loadout())header.append(Exchange.action("换装对照","gear swap"));
        if(GearPlanMenu.enabled())header.append(Exchange.action("维修或换装","gear plan"));
        if(PartFit.enabled() && SilentParts.accepts(key))header.append(Exchange.action("部件试装","gear fit"));
        if(SilentParts.accepts(key) && SilentParts.active())header.append(Exchange.action("部件专长","gear parts"));
        if(Exchange.loaded.sets().parts().containsKey(key))header.append(Exchange.action("试搭","gear set"));
        if(baseline.containsKey(id))header.append(Exchange.action("比较","gear compare")).append(Exchange.action("清除","gear clear"));
        else header.append(Exchange.action("记录","gear mark"));
        if(Exchange.loaded.tempering().targets().containsKey(key))header.append(Exchange.action("铁砧强化","gear enhance"));
        if((Exchange.loaded.service().targets().containsKey(key) || SilentParts.accepts(key) && SilentParts.active()) && copy.isDamaged())
            header.append(Exchange.action("维修","service"));
        if(Exchange.catalog().orders().stream().anyMatch(o->MasterBooks.BOOK.equals(o.result().item())))
            header.append(Exchange.action("查适配","orders hand"));
        if(copy.isEnchanted() || now.affixes()!=null)header.append(Exchange.action("拆解估算","yield"));
        player.sendSystemMessage(header);
        GearFeedback.report(player,null,null,now,GearFeedback.read(hand));
        return 1;
    }

    private static int reply(ServerPlayer player,String text,int status) {
        player.sendSystemMessage(Component.literal(text));
        return status;
    }
    private static void forgetFee(PlayerEvent event){
        if(event.getEntity() instanceof ServerPlayer p)
            baseline.computeIfPresent(p.getUUID(),(id,mark)->new Mark(mark.sample(),mark.view(),mark.parts(),mark.work(),null));
    }
    @SubscribeEvent public static void dimension(PlayerEvent.PlayerChangedDimensionEvent event){forgetFee(event);}
    @SubscribeEvent public static void respawn(PlayerEvent.PlayerRespawnEvent event){forgetFee(event);}
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            baseline.remove(player.getUUID());
            FitReceipt.forget(player.getUUID());
        }
    }
    @SubscribeEvent public static void stopped(ServerStoppedEvent event) { baseline.clear();FitReceipt.clear(); }
}
