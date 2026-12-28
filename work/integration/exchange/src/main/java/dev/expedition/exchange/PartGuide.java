package dev.expedition.exchange;

import java.util.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import static dev.expedition.exchange.Weaves.*;

final class PartGuide {
    private static void say(ServerPlayer p,String line){p.sendSystemMessage(Component.literal(line));}

    static String stats(SilentParts.View view) {
        return String.format(Locale.ROOT,"%s %.2f · 修理效率 %.2f",
            view.layout().tool()?"采掘速度":"魔法护甲",view.work(),view.repair());
    }
    static String label(Layout layout) {
        List<String> names=new ArrayList<>();
        for(var slot:Slot.values())if(layout.slots().containsKey(slot))names.add(new Part(slot,layout.slots().get(slot)).label());
        return names.isEmpty()?"无专长用料":String.join("、",names);
    }
    static String outcome(Weaves table,Layout layout,Job job) {
        List<String> lines=new ArrayList<>();
        if(layout.tool())lines.add("此处省耗 "+table.chance(layout,job)+"%");
        for(var e:Effect.values()) {
            int rate=0;
            for(var r:table.rules())if(r.effect()==e && layout.matches(r))rate=Math.max(rate,r.rate());
            if(rate>0)lines.add(e.label+" "+rate+"%");
        }
        return lines.isEmpty()?"没有对应减伤":String.join(" · ",lines);
    }
    static void compare(ServerPlayer p,SilentParts.View before,SilentParts.View after) {
        if(before==null && after==null)return;
        if(before==null || after==null){say(p,"两次未能同时识别可用部件，跳过专长对照。");return;}
        if(!before.layout().equals(after.layout()))say(p,label(before.layout())+" → "+label(after.layout()));
        say(p,stats(before)+" → "+stats(after));
        // Compare both under today's conditions, rather than confusing a change of location with a part swap.
        var job=PartEffects.job(p,p.getMainHandItem());
        var table=Exchange.loaded.weaves();
        say(p,"同条件对照 · "+outcome(table,before.layout(),job)+" → "+outcome(table,after.layout(),job));
    }

    record Option(Rule rule,List<Part> needed,Layout result,boolean here) {}
    static List<Option> options(Weaves table,Layout current,Job job,Set<Part> stock) {
        List<Option> possible=new ArrayList<>();
        for(var r:table.rules()) {
            if(current.tool()!=r.effect().tool || current.matches(r))continue;
            var needed=r.parts().stream().filter(part->!current.has(part)).toList();
            if(!stock.containsAll(needed))continue;
            Layout next=current;
            for(var part:needed)next=next.swap(part);
            boolean here=!current.tool() || job.meets(r.effect());
            if(current.tool()) {
                if(here && table.chance(next,job)<=table.chance(current,job))continue;
                if(!here && table.rules().stream().anyMatch(old->current.matches(old) && old.rate()>=r.rate()
                        && (old.effect()==Effect.WORK || old.effect()==r.effect())))continue;
            } else if(table.reduction(next,r.effect())<=table.reduction(current,r.effect()))continue;
            possible.add(new Option(r,needed,next,here));
        }
        possible.sort(Comparator.comparing(Option::here).reversed()
                .thenComparingInt(o->-o.rule.rate()).thenComparingInt(o->o.needed.size()));
        var seen=new HashSet<Layout>();
        return possible.stream().filter(o->seen.add(o.result)).toList();
    }
    static void armor(ServerPlayer p,Layout hand,Layout trial) {
        var table=Exchange.loaded.weaves();
        var now=PartEffects.worn(p);
        String worn=now.description(table);
        say(p,"身上的寂静专长 · "+worn);
        var item=p.getMainHandItem();
        var gear=net.minecraft.world.item.Equipable.get(item);
        if(hand==null && SilentParts.accepts(SilentParts.key(item)))return;
        if(gear==null || !gear.getEquipmentSlot().isArmor())return;
        var slot=gear.getEquipmentSlot();
        if(SuitBag.bound(item) || SuitBag.bound(p.getItemBySlot(slot)) || !item.copy().canEquip(slot,p)) {
            say(p,"存在绑定或穿戴限制，仅比较单件。");
            return;
        }
        var after=now.replace(slot.getIndex(),hand);
        say(p,"换上主手 · "+now.compare(table,after));
        if(trial!=null)say(p,"改用副手部件再穿 · "+now.compare(table,now.replace(slot.getIndex(),trial)));
    }
    static int bag(ServerPlayer p) {
        var view=SilentParts.inspect(p.getMainHandItem(),false);
        if(view==null)return invalid(p);
        var current=view.layout();
        var stock=new HashSet<Part>();
        for(var item:p.getInventory().items) {
            var part=SilentParts.loose(item);
            if(part!=null)stock.add(part);
        }
        var extra=SilentParts.loose(p.getOffhandItem());
        if(extra!=null)stock.add(extra);
        var table=Exchange.loaded.weaves();
        var job=PartEffects.job(p,p.getMainHandItem());
        var results=options(table,current,job,stock);
        Worn otherPieces=current.tool()?new Worn(Map.of()):PartEffects.worn(p).replace(
                SilentParts.ARMOR.indexOf(SilentParts.key(p.getMainHandItem())),null);
        if(!current.tool())results=results.stream().filter(o->o.rule.rate()>otherPieces.protection(table,o.rule.effect())).toList();
        say(p,"已有 · "+outcome(table,current,job));
        if(results.isEmpty())say(p,"背包与副手没有能提高专长的现成纯料部件。");
        else {
            say(p,"最多列四种搭配。仅试算专长，换下旧件会失去相应收益，装配以原配方为准。");
            for(var pick:results.stream().limit(4).toList()) {
                String items=String.join("＋",pick.needed.stream().map(Part::label).toList());
                say(p,(pick.here?"可配 · ":"换环境 · ")+items+" → "+outcome(table,pick.result,job));
            }
        }
        return 1;
    }
    static int invalid(ServerPlayer p) {
        say(p,"请主手持可用的寂静镐、锹、锄或四部位护甲。示例、锁定、损坏及不耗耐久的工具不参与。");
        return 0;
    }
    static int show(ServerPlayer p,boolean list) {
        if(!SilentParts.active()){say(p,"部件专长未启用。");return 0;}
        var table=Exchange.loaded.weaves();
        var view=SilentParts.inspect(p.getMainHandItem(),true);
        if(list) {
            say(p,"每项只取最高，配对需在同件上。下列为"+(view==null?"全部":view.layout().tool()?"采掘":"护甲")+"规则。");
            for(var rule:table.rules())if(view==null || view.layout().tool()==rule.effect().tool)
                say(p,(view!=null && view.layout().matches(rule)?"◆ ":"· ")+rule.label());
            return 1;
        }
        if(view==null) {
            armor(p,null,null);
            if(p.getMainHandItem().isEmpty()) {
                p.sendSystemMessage(Component.literal("主手拿成品可试配。").append(Exchange.action("专长表","gear parts list")));
                return 1;
            }
            return invalid(p);
        }
        var layout=view.layout();
        var job=PartEffects.job(p,p.getMainHandItem());
        say(p,label(layout)+" · "+stats(view));
        say(p,"当前 · "+outcome(table,layout,job));
        say(p,layout.tool()?"破坏方块时按最高一项判定，触发时基础损耗少 1，原生特性与耐久附魔仍另算。"
                :"同件配对，穿戴后同种减伤只取最高。可用不同部位防不同伤害。");
        var off=p.getOffhandItem();
        var part=SilentParts.loose(off);
        Layout trial=part!=null && part.slot().accepts(layout.tool())?layout.swap(part):null;
        if(!layout.tool())armor(p,layout,trial);
        if(trial!=null) {
            say(p,"试配 "+part.label()+" → "+outcome(table,trial,job)+"。仅试算专长，装配以原配方为准。");
        } else if(!off.isEmpty())say(p,"副手未识别到适配的纯料部件。请放制好的部件，主体需看成品。");
        p.sendSystemMessage(Component.literal("副手可试配").append(Exchange.action("背包搭配","gear parts bag"))
            .append(Exchange.action("专长表","gear parts list")).append(Exchange.action("记录","gear mark")));
        return 1;
    }
}
