package dev.expedition.exchange;

import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/** One private reminder per threshold crossing, opt-in for this login only. */
public final class RepairWatch {
    static final List<EquipmentSlot> SLOTS=List.of(EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS,
        EquipmentSlot.FEET,EquipmentSlot.MAINHAND,EquipmentSlot.OFFHAND);
    static String place(EquipmentSlot slot){
        return switch(slot){
            case HEAD -> "头部";case CHEST -> "胸部";case LEGS -> "腿部";case FEET -> "足部";
            case MAINHAND -> "主手";case OFFHAND -> "副手";
        };
    }
    record Wear(String id,int max,int damage){
        int left(){return max-damage;}
        int band(){return left()==0?3:(long)left()*20<=max?2:(long)left()*5<=max?1:0;}
        boolean alert(Wear previous){
            return band()>0 && (previous==null || !previous.id.equals(id) || band()>previous.band());
        }
        String label(){return (band()==3?"耗尽 ":band()==2?"危急 ":band()==1?"偏低 ":"")+left()+"/"+max;}
    }
    static boolean read(com.google.gson.JsonElement file){
        var root=file.getAsJsonObject();
        Catalog.fields(root,"schema","low","critical");
        Catalog.integer(root,"schema",1);
        Catalog.require(Catalog.integer(root,"low",20)==20 && Catalog.integer(root,"critical",5)==5,"Unexpected durability thresholds");
        return true;
    }
    static boolean safe(ItemStack stack){
        return stack.getTag()==null || stack.getTag().sizeInBytes()<=GearCheck.MAX_BYTES;
    }
    static Wear inspect(ItemStack copy){
        if(copy.getCount()!=1 || !copy.isDamageableItem())return null;
        int max=copy.getMaxDamage(),damage=copy.getDamageValue();
        if(max<1 || max>10000000 || damage<0 || damage>max)return null;
        return new Wear(SilentParts.key(copy),max,damage);
    }
    private static final Map<UUID,EnumMap<EquipmentSlot,Wear>> users=new HashMap<>();
    static boolean active(ServerPlayer p){return users.containsKey(p.getUUID());}
    static int set(ServerPlayer p,boolean on){
        if(on && !Exchange.loaded.roster())return Exchange.fail(p,"整套维修未启用");
        if(on)users.computeIfAbsent(p.getUUID(),key->new EnumMap<>(EquipmentSlot.class));
        else users.remove(p.getUUID());
        p.sendSystemMessage(Component.literal(on?"本次在线开启耐久提醒 · 20%、5% 和耗尽时提示":"已关闭耐久提醒"));
        return 1;
    }
    static void stop(){users.clear();}
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent e){
        if(e.getEntity() instanceof ServerPlayer p)users.remove(p.getUUID());
    }
    @SubscribeEvent public static void tick(TickEvent.PlayerTickEvent e){
        if(e.phase!=TickEvent.Phase.END || !(e.player instanceof ServerPlayer p) || users.isEmpty()
                || Math.floorMod(p.tickCount+p.getId(),20)!=0 || p.isSpectator() || !p.isAlive())return;
        var last=users.get(p.getUUID());
        if(last==null)return;
        var alarm=new StringJoiner("、");
        for(var slot:SLOTS){
            var live=p.getItemBySlot(slot);
            Wear wear=null;
            try {
                if(!live.isEmpty() && live.getCount()==1 && safe(live))wear=inspect(live.copy());
            }catch(RuntimeException invalid){continue;}
            if(wear==null){last.remove(slot);continue;}
            if(wear.alert(last.put(slot,wear)))alarm.add(place(slot)+" "+wear.label());
        }
        if(alarm.length()>0)p.sendSystemMessage(Component.literal("耐久 · "+alarm).withStyle(ChatFormatting.GOLD)
            .append(Exchange.action("备料","service set")).append(Exchange.action("关闭","service watch off")));
    }
}
