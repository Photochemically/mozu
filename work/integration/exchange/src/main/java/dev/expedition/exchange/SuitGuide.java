package dev.expedition.exchange;

import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Equipable;
import static dev.expedition.exchange.ArmorSets.*;
import static dev.expedition.exchange.ArmorSets.Family.*;

/** Current and prospective armor slots only. Does not equip an item or promise a native shield. */
final class SuitGuide {
    private SuitGuide() {}

    static String summary(Result r) {
        var active=new StringJoiner(" · ");
        for(var f:Family.values()) {
            int amount=r.power(f);
            if(amount>0)active.add(f.title+r.count(f)+"件 "+f.effect(amount));
        }
        return active.length()==0?"尚未凑成同材两件":active.toString();
    }

    static String advice(Result r) {
        if(r.linked())return "已联动，科技两件的额外加成提高一半，不再叠加。";
        if(r.mixed()) {
            var need=new StringJoiner("，");
            for(boolean tech:new boolean[]{true,false}) {
                var f=r.pair(tech);
                if(!r.ready().contains(f))need.add(f==FARADAY?"把两件法拉第服都修到至少半耐久":"给一件"+f.title+"附上耐久");
            }
            return need+"，可将"+r.pair(true).title+"两件加成提高一半。";
        }
        if(r.count(ETHERIUM)==4)return "以太齐套。护盾还要满足原模组生命条件。";
        if(r.count(FARADAY)==4)return "法拉第齐套。原生低压防护不适用于所有电击。";
        if(r.count(NETHERITE)==2)return "耐热不等于免疫，原生防火还需背罐、余气和其余防具。";
        if(r.count(COPPER)==2)return "游速加成不供气。下沉和水底行走仍由潜水靴控制。";
        if(r.pair(true)!=null || r.pair(false)!=null)return "科技、神秘各穿一对可联动。点专长表查看条件。";
        return "两件有专长，四件加倍。潜水只配同材质头盔和靴子。";
    }

    static String loss(Result before,Result after) {
        var lost=new StringJoiner("、");
        for(var f:Family.values()) {
            if(before.power(f)>after.power(f))
                lost.add(f.title+(after.power(f)==0?"专长消失":"加成降低"));
        }
        if(before.linked() && !after.linked())lost.add("跨侧联动中断");
        if(before.count(ETHERIUM)==4 && after.count(ETHERIUM)<4)lost.add("以太护盾不再满足齐套条件");
        if(before.count(FARADAY)==4 && after.count(FARADAY)<4)lost.add("失去法拉第整套低压防护");
        return lost.toString();
    }

    private static void send(ServerPlayer p,String line,ChatFormatting color) {
        p.sendSystemMessage(Component.literal(line).withStyle(color));
    }

    static int show(ServerPlayer player,boolean list) {
        var rules=Exchange.loaded.sets();
        if(rules.parts().isEmpty()) {
            send(player,"防具混搭未启用，请用 /mozu check 检查配置。",ChatFormatting.GRAY);
            return 0;
        }
        if(list) {
            for(var f:Family.values()) {
                if(!rules.parts().containsKey(f.prefix+"_helmet"))continue;
                send(player,f.title+(f.diving()?"头盔和靴子":"两件")+" · "+f.effect(f.pair),
                        f.tech?ChatFormatting.AQUA:ChatFormatting.LIGHT_PURPLE);
            }
            player.sendSystemMessage(Component.literal("四件加倍。科技与神秘各一对，各一件附耐久，科技两件加成提高一半。法拉第改为两件均剩至少一半耐久。")
                    .append(Exchange.action("看当前","gear set")));
            return 1;
        }
        Outfit now=SuitEffects.worn(player,rules);
        var current=now.resolve();
        player.sendSystemMessage(Component.literal("身上 · "+summary(current)).withStyle(ChatFormatting.GOLD)
                .append(Exchange.action("专长表","gear set list")).append(Exchange.action("背包试搭","gear set bag")));
        if(Exchange.loaded.loadout())player.sendSystemMessage(Exchange.action("换装对照","gear swap"));
        send(player,advice(current),ChatFormatting.GRAY);
        var guard=LimboField.shore()?LimboGuard.read(Exchange.ledger(player)):LimboGuard.NONE;
        if(guard.echoes()>0)player.sendSystemMessage(Component.literal("合影 · "+guard.summary(current)+"，同类专长取高。")
            .append(Exchange.action("条件","limbo relics")));
        var hand=player.getMainHandItem();
        var armor=Equipable.get(hand);
        if(armor==null || !armor.getEquipmentSlot().isArmor()) {
            player.sendSystemMessage(Component.literal("主手拿一件防具，再点").append(Exchange.action("试搭","gear set")));
            return 1;
        }
        var where=armor.getEquipmentSlot();
        if(SuitBag.bound(player.getItemBySlot(where)) || SuitBag.bound(hand))
            send(player,"有绑定诅咒。下面仅为效果预览，请勿直接试穿。",ChatFormatting.RED);
        var slot=SuitEffects.slot(where);
        var part=SuitEffects.piece(rules,where,hand);
        var after=now.replace(slot,part).resolve();
        player.sendSystemMessage(Component.literal("试换"+slot.label+" · ").append(hand.getItem().getDescription())
                .append(" → "+summary(after)).withStyle(ChatFormatting.AQUA));
        if(!guard.summary(after).equals(guard.summary(current)))
            send(player,"试换后合影 · "+guard.summary(after),ChatFormatting.AQUA);
        var lost=loss(current,after);
        if(!lost.isEmpty())send(player,lost,ChatFormatting.RED);
        if(part==null)send(player,"主手物品不计入专长。预览只比较套装。",ChatFormatting.GRAY);
        else {
            var family=part.part().family();
            if(after.count(family)<2)send(player,"再配一件"+family.title+"可获"+family.effect(family.pair)+"。",ChatFormatting.GREEN);
            if(!advice(current).equals(advice(after)))send(player,advice(after),ChatFormatting.GRAY);
        }
        return 1;
    }
}
