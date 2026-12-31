package dev.expedition.exchange;

import java.util.*;
import java.util.function.ToIntFunction;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.animal.*;
import net.minecraft.world.item.Items;
import static dev.expedition.exchange.PasturePlan.*;

/** No ticks, interactions, block reads, entity tags or persistent state. Only inspect loaded pens on request. */
final class PastureDesk {
    private PastureDesk(){}
    private static final Map<Class<?>,Herd> TYPES=Map.of(Cow.class,Herd.COW,Sheep.class,Herd.SHEEP,
        Pig.class,Herd.PIG,Rabbit.class,Herd.RABBIT,Chicken.class,Herd.CHICKEN);

    static Map<Herd,Group> nearby(ServerPlayer player,int radius){
        if(radius<1 || radius>8)throw new IllegalArgumentException();
        var groups=new EnumMap<Herd,Group>(Herd.class);
        for(var a:player.level().getEntitiesOfClass(Animal.class,player.getBoundingBox().inflate(radius),
                a->TYPES.containsKey(a.getClass()) && a.isAlive() && !a.isInvisibleTo(player)
                    && player.distanceToSqr(a)<=radius*radius)){
            var h=TYPES.get(a.getClass());
            groups.put(h,groups.getOrDefault(h,Group.EMPTY).add(a.getAge(),a.canFallInLove(),
                a instanceof Sheep s && s.readyForShearing()));
        }
        return groups;
    }

    static ToIntFunction<String> pantry(ServerPlayer player){
        Map<String,Integer> stock=new HashMap<>();
        ToIntFunction<String> count=id->stock.computeIfAbsent(id,
            key->TradeDesk.count(player,Exchange.stack(new Catalog.Bundle(key,1))));
        if(!player.isHolding(Items.LEAD)){
            if(!player.isHolding(Items.SHEARS))player.sendSystemMessage(Component.literal("手持拴绳可给附近牲畜留料，手持剪刀可查新屋用料。").withStyle(ChatFormatting.GRAY));
            return count;
        }
        var groups=nearby(player,8);
        var plan=allocate(groups,count);
        if(plan.groups().isEmpty()){
            player.sendSystemMessage(Component.literal("八格内没看到成年牛、羊、鸡、猪或兔。").withStyle(ChatFormatting.GRAY));
            return count;
        }
        var tip=Component.literal("按八格内成年牲畜估算，未检查围栏和实际配对。");
        for(var row:plan.groups()){
            var h=row.herd();
            var g=row.group();
            tip.append("\n"+h.label+" "+g.adults()+" 只 · 待配 "+g.ready()/2+" 对，备齐 "+row.pairs()+" 对");
            for(var entry:row.feed().entrySet())
                tip.append("  ").append(TradeDesk.total(new Catalog.Bundle(entry.getKey(),1),entry.getValue()));
            if(h==Herd.SHEEP)tip.append("\n可剪毛 "+g.fleece()+" 只，颜色和产量以实际收获为准。");
            if(h==Herd.COW)tip.append("\n挤奶可带空桶，主背包有 "+count.applyAsInt("minecraft:bucket")+" 个。");
        }
        tip.append("\n整对分料。另留两根胡萝卜、瓜种和甜菜种各两份。")
            .append("\n不使用金胡萝卜、火把花种子或副手库存。");
        player.sendSystemMessage(Component.literal("牧场 · 可给 "+plan.pairs()+" 对留料 [看明细]").withStyle(s->
            s.withColor(ChatFormatting.AQUA).withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,tip))));
        // Only remove feed here. FarmOrders and KitchenPrep each apply their own reserve once.
        return id->plan.remaining(id,count.applyAsInt(id));
    }
}
