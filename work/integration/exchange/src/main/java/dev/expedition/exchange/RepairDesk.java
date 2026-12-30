package dev.expedition.exchange;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.fml.ModList;
import static dev.expedition.exchange.Exchange.action;
import static dev.expedition.exchange.RepairRoster.*;
import static net.minecraft.commands.Commands.literal;

/** One summary, optional details. All branches are advisory and recalculate on every request. */
final class RepairDesk {
    private RepairDesk(){}
    static LiteralArgumentBuilder<CommandSourceStack> commands(){
        var root=literal("service").executes(c->{
            var player=c.getSource().getPlayerOrException();
            if(Exchange.loaded.roster())player.sendSystemMessage(action("查整套备料","service set"));
            return ServiceAnvil.preview(player);
        });
        var set=literal("set").executes(c->show(c.getSource().getPlayerOrException(),false,false))
            .then(literal("mark").executes(c->GearReceipt.fromService(c.getSource().getPlayerOrException(),false)))
            .then(literal("details").executes(c->show(c.getSource().getPlayerOrException(),false,true)))
            .then(literal("mix").executes(c->show(c.getSource().getPlayerOrException(),true,false))
                .then(literal("mark").executes(c->GearReceipt.fromService(c.getSource().getPlayerOrException(),true)))
                .then(literal("details").executes(c->show(c.getSource().getPlayerOrException(),true,true))));
        return root.then(set).then(literal("watch")
            .then(literal("on").executes(c->RepairWatch.set(c.getSource().getPlayerOrException(),true)))
            .then(literal("off").executes(c->RepairWatch.set(c.getSource().getPlayerOrException(),false))));
    }

    static MutableComponent name(Supply key){
        var text=Component.empty();
        if(key.kit()){
            int i=key.kitSlot();
            text.append(i<9?"快捷栏"+(i+1):"背包"+(i/9)+"行"+(i%9+1)+"列");
        }
        var stack=ForgeGuide.sample(key.id());
        if(stack.isEmpty())text.append(key.id());else text.append(stack.getItem().getDescription());
        return text.append(key.grade().suffix());
    }
    private static void row(ServerPlayer p,RepairShelf shelf,Row row,boolean detail){
        var job=row.job();
        String extra=shelf.details.getOrDefault(job.place(),"");
        var line=Component.literal(job.place()+" · "+job.left()+"/"+job.max())
            .withStyle(job.critical()?ChatFormatting.GOLD:ChatFormatting.GRAY);
        if(!extra.isEmpty())line.append(" · "+extra);
        if(row.route().steps().isEmpty()){
            p.sendSystemMessage(line.append(job.choices().isEmpty()?" · 无可核算方案":" · 本轮可用余料不足"));
            return;
        }
        line.append(" → "+row.advised()+row.splitNote()+(row.ready()?" 满":row.route().restored()<job.damage()?" · 单次，余下待核":" · 备料不足"));
        for(var step:row.route().steps())line.append(" · "+step.method().label+" ").append(name(step.material()))
            .append(step.material().kit()?"":" ×"+step.units());
        p.sendSystemMessage(line);
        if(detail)for(var draw:row.draws()){
            var step=draw.step();
            var part=Component.literal("  "+step.method().label+" · ").append(name(step.material()));
            if(!step.material().kit())part.append(" 分到 "+draw.allocated()+"/"+step.units());
            if(draw.missing()>0)part.append(Component.literal("，缺 "+draw.missing()).withStyle(ChatFormatting.GOLD));
            part.append(" · 备齐修复 "+step.restored()+" 点 · ");
            if(step.bill()!=null)part.append(ServiceAnvil.visits(p,step.bill()));
            else part.append(step.material().kit()?"取用包内库存，本轮不再分配此包":"每格放一份，不用经验");
            p.sendSystemMessage(part.withStyle(ChatFormatting.GRAY));
            if(draw.waitForFullStack())p.sendSystemMessage(Component.literal("  建议备齐再上砧。分开修理可能提高下次费用。").withStyle(ChatFormatting.GOLD));
        }
    }
    private static void cost(ServerPlayer p,Plan plan){
        boolean points=ModList.get().isLoaded("apotheosis");
        var fees=plan.fees(points?ServiceAnvil::points:n->n);
        if(fees.visits()==0)return;
        String charge=p.getAbilities().instabuild?"创造免经验":!points?"共 "+fees.levels()+" 级":
            fees.points()<0?"经验点数待核":"共约 "+fees.points()+" 点经验";
        p.sendSystemMessage(Component.literal("备齐后预计上砧 "+fees.visits()+" 次 · 单次最高 "+fees.peak()+" 级 · "+charge
            +(!p.getAbilities().instabuild && p.experienceLevel<fees.peak()?" · 当前未达最高门槛":"")));
    }
    static int show(ServerPlayer p,boolean mix,boolean detail){
        if(!Exchange.loaded.roster())return Exchange.fail(p,"整套维修未启用");
        var shelf=new RepairShelf(p,mix);
        var comparison=compare(shelf.jobs,shelf.counts);
        var plan=comparison.chosen();
        String command=mix?"service set mix":"service set";
        if(GearPlanMenu.enabled())p.sendSystemMessage(action("维修、换件与整件替换",GearPlanMenu.ROOT));
        GearReceipt.link(p);
        p.sendSystemMessage(Component.literal((mix?"比较替代":"普通备料")+" · 受损 "+plan.rows().size()
                +" 件，材料可修满 "+plan.ready()+" 件")
            .append(action(mix?"只用普通料":"比较替代",mix?"service set":"service set mix"))
            .append(action(detail?"简表":"明细",detail?command:command+" details")));
        if(mix){
            var base=comparison.plain();
            var line=Component.literal("现有材料可修满 "+base.ready()+" → "+plan.ready()+" 件 · 其中低耐久 "+base.safeCount()+" → "+plan.safeCount()+" 件");
            if(plan.rare()==0)line.append(" · 未动用分级料、法石或维修包");
            p.sendSystemMessage(line.withStyle(ChatFormatting.AQUA));
        }
        if(!shelf.intact.isEmpty())p.sendSystemMessage(Component.literal("完好 · "+String.join("、",shelf.intact)).withStyle(ChatFormatting.GREEN));
        for(var note:shelf.notes)p.sendSystemMessage(Component.literal(note).withStyle(ChatFormatting.GOLD));
        for(var row:plan.rows())row(p,shelf,row,detail);
        var totals=Component.literal("合计");
        for(var e:plan.needs().entrySet()){
            var need=e.getValue();
            totals.append(" · ").append(name(e.getKey())).append(" ×"+need.units());
            int reserve=shelf.counts.getOrDefault(e.getKey(),0)-need.allocated();
            if(detail && reserve>0)totals.append("（余 "+reserve+"）");
            if(need.missing()>0)totals.append(Component.literal("（已分 "+need.allocated()+"，缺 "+need.missing()+"）").withStyle(ChatFormatting.GOLD));
        }
        if(!plan.needs().isEmpty())p.sendSystemMessage(totals);
        if(plan.unresolved()>0)p.sendSystemMessage(Component.literal("有 "+plan.unresolved()+" 件缺少完整估算，请核对对应槽位。"));
        if(shelf.silent)p.sendSystemMessage(Component.literal("寂静装备只计一次操作，请按所列数量分料，修后重查。"));
        cost(p,plan);
        if(GearReceipt.enabled() && !plan.rows().isEmpty())p.sendSystemMessage(action("记下整套维修",command+" mark"));
        if(mix)p.sendSystemMessage(Component.literal("额外考虑现有原生材料、分级料、备用法石与维修包。保留最后一枚适配法石。修理不转移品质。"));
        if(plan.limited())p.sendSystemMessage(Component.literal("组合较多，已限制比较范围，可能还有更省的搭配。"));
        if(Exchange.loaded.loadout())p.sendSystemMessage(action("换装后还缺什么","gear swap"));
        boolean active=RepairWatch.active(p);
        p.sendSystemMessage(Component.literal("箭头按 36 格现有材料分配，不扣物品。总费用按备齐估算，以实际界面为准。")
            .withStyle(ChatFormatting.GRAY).append(action(active?"关耐久提醒":"开耐久提醒","service watch "+(active?"off":"on"))));
        return 1;
    }
}
