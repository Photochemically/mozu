package dev.expedition.exchange;

import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.ModList;
import static dev.expedition.exchange.RepairRoster.*;

/** Re-run both whole-set ledgers. Removing one item can change the route of another. */
final class LoadoutCost {
    private LoadoutCost(){}
    record Bill(Plan plan,RepairShelf shelf){
        static Bill read(ServerPlayer player,LoadoutFrame<ItemStack> view,boolean mix){
            var shelf=new RepairShelf(player,mix,view);
            return new Bill(compare(shelf.jobs,shelf.counts).chosen(),shelf);
        }
    }
    static String status(Plan plan){
        return "受损 "+plan.rows().size()+"，可修满 "+plan.ready()+"，缺 "+plan.missing()+" 份"
            +(plan.unresolved()>0?"，未算全 "+plan.unresolved()+" 件":"");
    }
    static String price(Fees fees,boolean points,boolean creative){
        if(fees.visits()==0)return "无需上砧";
        var charge=creative?"创造免经验":!points?fees.levels()+" 级":fees.points()<0?"点数待核":"约 "+fees.points()+" 点";
        return fees.visits()+" 次，最高 "+fees.peak()+" 级，"+charge;
    }
    static String need(Need need){
        return need.units()+"（缺 "+need.missing()+"）";
    }
    private static void routes(ServerPlayer p,String when,Plan plan){
        for(var row:plan.rows()){
            var line=Component.literal(when+" · "+row.job().place()+" "+row.job().left()+" → "+row.advised()+"/"+row.job().max()+row.splitNote());
            if(row.draws().isEmpty())line.append(" · 无可核算的可用方案");
            for(var draw:row.draws()){
                var step=draw.step();
                line.append(" · "+step.method().label+" ").append(RepairDesk.name(step.material()));
                if(!step.material().kit())line.append(" "+draw.allocated()+"/"+step.units());
                if(draw.waitForFullStack())line.append("（建议备齐后上砧）");
            }
            p.sendSystemMessage(line.withStyle(ChatFormatting.GRAY));
        }
    }
    static Set<String> lowFaraday(LoadoutScan scan,LoadoutFrame<ItemStack> frame,LoadoutReview.Effects effects){
        var affected=new HashSet<String>();
        if(effects.suit().mixed() && effects.suit().pair(true)==ArmorSets.Family.FARADAY){
            for(var slot:RepairWatch.SLOTS)if(slot.isArmor()){
                var current=frame.at(slot);
                if(current.isEmpty())continue;
                var piece=SuitEffects.piece(Exchange.loaded.sets(),slot,current.copy());
                if(piece!=null && !piece.ready() && piece.part().family()==ArmorSets.Family.FARADAY)
                    affected.add(RepairWatch.place(slot));
            }
        }
        return affected;
    }
    private static List<String> outcome(LoadoutScan scan,LoadoutFrame<ItemStack> frame,LoadoutReview.Effects effects,Plan plan){
        return LoadoutReview.maintenance(effects,scan.rules,lowFaraday(scan,frame,effects),plan);
    }
    // Store only totals and material requirements for the optional receipt. Never retain the inventory or a live repair shelf.
    record Summary(String stock,String price,boolean partial,Map<Supply,Need> supplies){
        Summary {supplies=Collections.unmodifiableMap(new LinkedHashMap<>(supplies));}
        static Summary of(Plan plan,boolean points,boolean creative,boolean notes){
            var fees=plan.fees(points?ServiceAnvil::points:n->n);
            return new Summary(status(plan),LoadoutCost.price(fees,points,creative),notes || plan.limited() || plan.unresolved()>0,plan.needs());
        }
        String text(){return stock+" · "+price+(partial?"（仅可核算部分）":"");}
    }
    static void actual(LoadoutScan scan,boolean mix,Summary predicted){
        var p=scan.player;
        var bill=Bill.read(p,scan.before,mix);
        var plan=bill.plan();
        var actual=Summary.of(plan,ModList.get().isLoaded("apotheosis"),p.getAbilities().instabuild,!bill.shelf().notes.isEmpty());
        if(predicted!=null && !predicted.equals(actual))p.sendSystemMessage(Component.literal("试装预计 · "+predicted.text()));
        var line=Component.literal((actual.equals(predicted)?"维修合计与试装一致 · ":"现有库存 · ")+actual.text());
        line.append(Exchange.action("整套备料","service set"+(mix?" mix":"")));
        p.sendSystemMessage(line);
        if(predicted!=null)materials(p,LoadoutReview.materials(predicted.supplies(),actual.supplies()));
        for(var note:bill.shelf().notes)p.sendSystemMessage(Component.literal(note).withStyle(ChatFormatting.GOLD));
    }
    static void materials(ServerPlayer p,List<LoadoutReview.StockChange> changes){
        for(var diff:changes){
            var material=Component.empty().append(RepairDesk.name(diff.key()));
            if(diff.key().kit())material.append(diff.before().units()==0?" · 改为使用":" · 不再占用");
            else material.append(" · 需 "+need(diff.before())+" → "+need(diff.after()));
            p.sendSystemMessage(material.withStyle(diff.worse()?ChatFormatting.GOLD:ChatFormatting.GRAY));
        }
    }
    static Summary show(LoadoutScan scan,LoadoutFrame<ItemStack> after,LoadoutReview.Effects now,
                     LoadoutReview.Effects next,boolean mix,boolean details){
        var p=scan.player;
        var before=scan.before;
        var left=Bill.read(p,before,mix);
        var right=Bill.read(p,after,mix);
        var a=left.plan;
        var b=right.plan;
        var prefix=mix?"含替代":"普通料";
        p.sendSystemMessage(Component.literal(prefix+" · 整套 "+status(a)+" → "+status(b)));
        boolean points=ModList.get().isLoaded("apotheosis"),free=p.getAbilities().instabuild;
        var from=a.fees(points?ServiceAnvil::points:n->n);
        var to=b.fees(points?ServiceAnvil::points:n->n);
        if(from.visits()+to.visits()>0)p.sendSystemMessage(Component.literal("备齐后上砧 · "+price(from,points,free)+" → "+price(to,points,free)));
        var current=outcome(scan,before,now,a);
        var planned=outcome(scan,after,next,b);
        for(var info:current)p.sendSystemMessage(Component.literal((planned.contains(info)?"两套":"当前")+"按现有料 · "+info)
            .withStyle(ChatFormatting.GOLD));
        for(var info:planned)if(!current.contains(info))
            p.sendSystemMessage(Component.literal("试换按现有料 · "+info).withStyle(ChatFormatting.GOLD));
        var changes=LoadoutReview.materials(a,b);
        materials(p,changes);
        if(changes.isEmpty() && !a.needs().isEmpty())p.sendSystemMessage(Component.literal("材料总需求与缺口不变。"));
        if(details){routes(p,"当前",a);routes(p,"试换",b);}
        if(left.shelf.silent || right.shelf.silent)p.sendSystemMessage(Component.literal("寂静每件只计一次，包内余料修后再查。"));
        var notes=new LinkedHashSet<>(left.shelf.notes);
        notes.addAll(right.shelf.notes);
        if(a.unresolved()+b.unresolved()>0 || !notes.isEmpty())notes.add("只合计可核验的费用和用料，未算全的部分仍需另查。");
        if(a.limited() || b.limited())notes.add("组合较多，只比较了部分分法。");
        for(String note:notes)p.sendSystemMessage(Component.literal(note).withStyle(ChatFormatting.GOLD));
        return Summary.of(b,points,free,!right.shelf.notes.isEmpty());
    }
}
