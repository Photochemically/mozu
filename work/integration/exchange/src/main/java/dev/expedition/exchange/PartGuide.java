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
        for(var slot:Slot.values())if(layout.slots().containsKey(slot))names.add(new Part(slot,layout.slots().get(slot),layout.grade(slot)).label());
        return names.isEmpty()?"无专长用料":String.join("、",names);
    }
    static String outcome(Weaves table,Layout layout,Job job) {
        List<String> lines=new ArrayList<>();
        if(layout.tool())lines.add("此处省耗 "+table.chance(layout,job)+"%");
        for(var e:Effect.values()) {
            int rate=0;
            for(var r:table.rules())if(r.effect()==e)rate=Math.max(rate,layout.rate(r));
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

    // At most two slots. Try the fitted part and each distinct grade from the bag.
    // Among equally strong plans avoid needless swaps, then spend the least grade.
    private static List<Part> available(Layout current,Part target,Set<Part> stock) {
        var choices=new ArrayList<Part>();
        if(current.has(target))choices.add(new Part(target.slot(),target.mat(),current.grade(target.slot())));
        stock.stream().filter(p->p.slot()==target.slot() && p.mat()==target.mat())
            .filter(p->!current.has(target) || p.grade().points>current.grade(target.slot()).points)
            .sorted(Comparator.comparing(Part::grade)).forEach(choices::add);
        return choices;
    }
    static List<Part> preferred(Layout current,Rule rule,Set<Part> stock) {
        var first=available(current,rule.parts().get(0),stock);
        if(first.isEmpty())return List.of();
        List<Part> second=rule.parts().size()==2?available(current,rule.parts().get(1),stock):Collections.singletonList(null);
        int best=-1,price=Integer.MAX_VALUE;
        List<Part> chosen=List.of();
        for(var a:first)for(var b:second) {
            int gain=Math.min(4,a.grade().points+(b==null?0:b.grade().points));
            if(gain<best)continue;
            var needed=new ArrayList<Part>(2);
            if(!current.has(a) || current.grade(a.slot())!=a.grade())needed.add(a);
            if(b!=null && (!current.has(b) || current.grade(b.slot())!=b.grade()))needed.add(b);
            int cost=0;
            for(var p:needed)cost+=p.grade().ordinal();
            if(gain>best || needed.size()<chosen.size() || needed.size()==chosen.size() && cost<price) {
                best=gain;
                price=cost;
                chosen=needed;
            }
        }
        return chosen;
    }

    static String savings(Weaves table,Layout layout,Job job) {
        int rate=table.chance(layout,job);
        int plain=table.chance(new Layout(true,layout.slots()),job);
        return "此处每 1000 次有效判定预计少耗 "+rate*10+" 点基础耐久"
            +(rate>plain?"，其中品质贡献 "+(rate-plain)*10+" 点":"")+"。";
    }

    record Option(Rule rule,List<Part> needed,Layout result,boolean here) {}
    static List<Option> options(Weaves table,Layout current,Job job,Set<Part> stock) {
        List<Option> possible=new ArrayList<>();
        for(var r:table.rules()) {
            if(current.tool()!=r.effect().tool)continue;
            var changes=preferred(current,r,stock);
            if(changes.isEmpty())continue;
            Layout next=current;
            for(var change:changes)next=next.swap(change);
            int improved=next.rate(r);
            boolean here=!current.tool() || job.meets(r.effect());
            if(current.tool()) {
                if(here && table.chance(next,job)<=table.chance(current,job))continue;
                if(!here && table.rules().stream().anyMatch(old->current.matches(old) && current.rate(old)>=improved
                        && (old.effect()==Effect.WORK || old.effect()==r.effect())))continue;
            } else if(table.reduction(next,r.effect())<=table.reduction(current,r.effect()))continue;
            possible.add(new Option(r,List.copyOf(changes),next,here));
        }
        possible.sort(Comparator.comparing(Option::here).reversed()
                .thenComparingInt(o->-o.result.rate(o.rule)).thenComparingInt(o->o.needed.size()));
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
        var positions=PartFit.stock(LoadoutFrame.capture(p));
        var stock=new HashSet<>(positions.values());
        var table=Exchange.loaded.weaves();
        var job=PartEffects.job(p,p.getMainHandItem());
        var results=options(table,current,job,stock);
        Worn otherPieces=current.tool()?new Worn(Map.of()):PartEffects.worn(p).replace(
                SilentParts.ARMOR.indexOf(SilentParts.key(p.getMainHandItem())),null);
        if(!current.tool())results=results.stream().filter(o->o.result.rate(o.rule)>otherPieces.protection(table,o.rule.effect())).toList();
        say(p,"已有 · "+outcome(table,current,job));
        if(results.isEmpty())say(p,"背包与副手没有能提高专长的现成纯料部件。");
        else {
            say(p,"最多列四种搭配。仅试算专长，换下旧件会失去相应收益，装配以原配方为准。");
            for(var pick:results.stream().limit(4).toList()) {
                String items=String.join("＋",pick.needed.stream().map(Part::label).toList());
                var row=Component.literal((pick.here?"可配 · ":"换环境 · ")+items+" → "+outcome(table,pick.result,job));
                var selected=PartFitPlan.locate(pick.needed,positions);
                if(PartFit.enabled() && !selected.isEmpty())row.append(Exchange.action("试装整套",PartFitPlan.command(selected)));
                p.sendSystemMessage(row);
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
            say(p,"以下为基础值。E 到 C 加 1，B、A 加 2，S、SS 加 3，SSS 以上加 4 个百分点。配对限同件，合计最多加 4。下列为"+(view==null?"全部":view.layout().tool()?"采掘":"护甲")+"规则。");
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
        if(!layout.grades().isEmpty()) {
            var plain=new Layout(layout.tool(),layout.slots());
            say(p,"相同部件未分级时 · "+outcome(table,plain,job)+"。仅比较专长，每个部件按最低品质。");
        }
        if(layout.tool() && table.chance(layout,job)>0)say(p,savings(table,layout,job));
        say(p,layout.tool()?"破坏方块时按最高一项判定，触发时基础损耗少 1，原生特性与耐久附魔仍另算。"
                :"同件配对，穿戴后同种减伤只取最高。可用不同部位防不同伤害。");
        var off=p.getOffhandItem();
        var part=SilentParts.loose(off);
        Layout trial=part!=null && part.slot().accepts(layout.tool())?layout.swap(part):null;
        if(!layout.tool())armor(p,layout,trial);
        if(trial!=null) {
            say(p,"试配 "+part.label()+" → "+outcome(table,trial,job)+"。仅试算专长，装配以原配方为准。");
            if(PartFit.enabled())p.sendSystemMessage(Exchange.action("用副手试装整套","gear fit 37"));
        } else if(!off.isEmpty())say(p,"副手未识别到适配的纯料部件。请放制好的部件，主体需看成品。");
        p.sendSystemMessage(Component.literal("副手可试配").append(Exchange.action("背包搭配","gear parts bag"))
            .append(Exchange.action("专长表","gear parts list")).append(Exchange.action("记录","gear mark")));
        return 1;
    }
}
