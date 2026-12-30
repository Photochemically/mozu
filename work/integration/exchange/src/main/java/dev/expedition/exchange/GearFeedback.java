package dev.expedition.exchange;

import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.ModList;

/** Item-local modifiers in the normal slot, not player totals or predictions of triggered effects. */
final class GearFeedback {
    private GearFeedback() {}
    record Key(String name,AttributeModifier.Operation op) {}
    record Stats(String slot,Map<Key,Double> values) {}
    record Sockets(int usable,Component quality) {}
    record View(Stats stats,Sockets sockets) {}

    static double accumulate(AttributeModifier.Operation op,double current,double n) {
        double value=op==AttributeModifier.Operation.MULTIPLY_TOTAL?(1+current)*(1+n)-1:current+n;
        if(!Double.isFinite(value))throw new IllegalArgumentException("Non-finite modifier");
        return value;
    }
    static String value(AttributeModifier.Operation op,double n) {
        double scaled=op==AttributeModifier.Operation.ADDITION?n:n*100;
        return (scaled<0?"−":scaled>0?"+":"")+YieldPreview.decimal(Math.abs(scaled))+
            (op==AttributeModifier.Operation.ADDITION?"":"%");
    }
    private static Stats attributes(ItemStack stack,EquipmentSlot where) {
        var slot=where==null?LivingEntity.getEquipmentSlotForItem(stack):where;
        if(stack.isEmpty())return new Stats(slot.getName(),Map.of());
        var totals=new LinkedHashMap<Key,Double>();
        var seen=new HashSet<Map.Entry<String,UUID>>();
        var entries=stack.getAttributeModifiers(slot).entries();
        if(entries.size()>128)return null;
        for(var pair:entries) {
            var mod=pair.getValue();
            var name=pair.getKey().getDescriptionId();
            // Duplicate UUIDs compete in AttributeInstance. A sum would exaggerate the result.
            if(!seen.add(Map.entry(name,mod.getId())))return null;
            var k=new Key(name,mod.getOperation());
            totals.put(k,accumulate(k.op,totals.getOrDefault(k,0D),mod.getAmount()));
        }
        return new Stats(slot.getName(),Collections.unmodifiableMap(totals));
    }

    static View read(ItemStack source) { return read(source,null); }
    private static View read(ItemStack source,EquipmentSlot slot) {
        Stats stats=null;
        Sockets sockets=null;
        try {stats=attributes(source.copy(),slot);}
        catch(RuntimeException | LinkageError unsupported){ /* omit only the unavailable comparison */ }
        if(!source.isEmpty() && ModList.get().isLoaded("apotheosis")) {
            try {sockets=Apoth.read(source.copy());}
            catch(RuntimeException | LinkageError unsupported){ /* no invented zero when a hook fails */ }
        }
        return new View(stats,sockets);
    }
    private static final class Apoth {
        static Sockets read(ItemStack copy) {
            if(!dev.shadowsoffire.apotheosis.Apotheosis.enableAdventure)return null;
            int n=dev.shadowsoffire.apotheosis.adventure.socket.SocketHelper.getSockets(copy);
            if(n<0||n>256)return null;
            var quality=dev.shadowsoffire.apotheosis.adventure.affix.AffixHelper.getRarity(copy);
            return new Sockets(n,quality.isBound()?quality.get().toComponent():Component.literal("无已识别稀有度"));
        }
    }
    static int filled(Tag data) {
        if(EnhancementSafety.gems(data)==EnhancementSafety.State.INVALID)return -1;
        if(!(data instanceof CompoundTag tag))return 0;
        int count=0;
        for(Tag gem:tag.getList("gems",Tag.TAG_COMPOUND)){
            var entry=(CompoundTag)gem;
            if(!entry.isEmpty() && !"minecraft:air".equals(entry.getString("id")))count++;
        }
        return count;
    }
    static Map<String,Integer> levels(Tag enchants) {
        var result=new LinkedHashMap<String,Integer>();
        if(enchants==null)return result;
        if(!(enchants instanceof ListTag list)||list.size()>64)return null;
        for(var tag:list) {
            if(!(tag instanceof CompoundTag e) || !e.contains("lvl",Tag.TAG_ANY_NUMERIC))return null;
            String id=e.getString("id");
            int level=e.getInt("lvl");
            if(level<1 || level>255 || level!=e.getDouble("lvl") || id.length()>256 ||
                    !id.contains(":") || ResourceLocation.tryParse(id)==null || result.put(id,level)!=null)return null;
        }
        return result;
    }
    private static Component socketLine(View view,Tag affixes) {
        if(view.sockets==null)return Component.literal("动态孔位未核验");
        int n=filled(affixes);
        String label=n<0?"镶嵌记录异常":"已镶 "+n;
        return Component.empty().append(view.sockets.quality).append(" · "+label+" / 可用孔位 "+view.sockets.usable);
    }
    private static void enchantments(List<Component> lines,Tag before,Tag now,boolean comparing) {
        var old=levels(before);
        var current=levels(now);
        if(old==null || current==null){lines.add(Component.literal("附魔记录无法逐项核对"));return;}
        var names=new TreeSet<>(old.keySet());
        names.addAll(current.keySet());
        for(String key:names) {
            int from=old.getOrDefault(key,0),to=current.getOrDefault(key,0);
            if(from==to)continue;
            var ench=BuiltInRegistries.ENCHANTMENT.getOptional(ResourceLocation.parse(key));
            var label=ench.isPresent()?Component.translatable(ench.get().getDescriptionId()):Component.literal("未识别附魔");
            lines.add(label.append(!comparing?" "+to:" "+from+" → "+to));
        }
    }
    static List<Component> attributes(Stats old,Stats now,boolean comparing) {
        if(now==null || comparing && old==null)return List.of(Component.literal("装备属性未核验"));
        if(comparing && !old.slot.equals(now.slot))return List.of(Component.literal("装备槽位改变，请分别查看属性"));
        var keys=new LinkedHashSet<Key>(now.values.keySet());
        if(comparing)keys.addAll(old.values.keySet());
        var rows=new ArrayList<Component>();
        for(var key:keys) {
            double from=comparing?old.values.getOrDefault(key,0D):0,to=now.values.getOrDefault(key,0D);
            if(Math.abs(from-to)<1e-9)continue;
            String kind=switch(key.op) {
                case ADDITION -> "";
                case MULTIPLY_BASE -> "（基础）";
                case MULTIPLY_TOTAL -> "（总乘）";
            };
            rows.add(Component.translatable(key.name).append(kind+" "+
                    (comparing?value(key.op,from)+" → ":"")+value(key.op,to)));
        }
        return rows;
    }
    static void report(ServerPlayer player,GearCheck.Sample before,View old,GearCheck.Sample now,View live) {
        if(before!=null || live.sockets!=null || now.affixes()!=null) {
            var line=Component.empty();
            if(before!=null)line.append(socketLine(old,before.affixes())).append(" → ");
            player.sendSystemMessage(line.append(socketLine(live,now.affixes())));
        }
        var details=new ArrayList<Component>();
        enchantments(details,before==null?null:before.enchants(),now.enchants(),before!=null);
        details.addAll(attributes(old==null?null:old.stats,live.stats,before!=null));
        send(player,before==null?"附魔与常用槽位修正 · ":"变化 · ",details);
    }

    // Always query the projected slot, even if the item in the selected hand normally
    // belongs on the head. A carried helmet contributes no helmet modifiers to the hand.
    static void previewSlot(ServerPlayer player,EquipmentSlot slot,ItemStack before,ItemStack after) {
        if(!RepairWatch.safe(before) || !RepairWatch.safe(after))return;
        String where=RepairWatch.place(slot);
        var old=read(before,slot);
        var next=read(after,slot);
        var a=before.getTag();
        var b=after.getTag();
        var details=new ArrayList<Component>();
        enchantments(details,a==null?null:a.get("Enchantments"),b==null?null:b.get("Enchantments"),true);
        details.addAll(attributes(old.stats,next.stats,true));
        var left=a==null?null:a.get("affix_data");
        var right=b==null?null:b.get("affix_data");
        if(left!=null || right!=null || old.sockets!=null && old.sockets.usable>0 || next.sockets!=null && next.sockets.usable>0){
            var line=Component.literal(where+"神化 · ");
            line.append(before.isEmpty()?Component.literal("空位"):socketLine(old,left)).append(" → ");
            line.append(after.isEmpty()?Component.literal("空位"):socketLine(next,right));
            player.sendSystemMessage(line);
        }
        send(player,where+"附魔与单件属性 · ",details);
    }
    private static void send(ServerPlayer player,String heading,List<Component> details) {
        if(details.isEmpty())return;
        var row=Component.literal(heading);
        var overflow=Component.empty();
        for(int i=0;i<details.size();i++){
            if(i<3)row.append(i==0?"":"，").append(details.get(i));
            else overflow.append(i==3?"":"\n").append(details.get(i));
        }
        if(details.size()>3)row.append(Component.literal(" 另 "+(details.size()-3)+" 项").withStyle(style->
            style.withColor(ChatFormatting.AQUA).withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,overflow))));
        player.sendSystemMessage(row);
    }
}
