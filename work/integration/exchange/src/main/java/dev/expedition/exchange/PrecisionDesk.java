package dev.expedition.exchange;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import static dev.expedition.exchange.PrecisionPlan.*;
import static dev.expedition.exchange.Exchange.action;
import static dev.expedition.exchange.YieldPreview.decimal;
import static net.minecraft.commands.Commands.*;

final class PrecisionDesk {
    private PrecisionDesk(){}
    static LiteralArgumentBuilder<CommandSourceStack> commands(){
        return literal("precision")
            .executes(c->standalone(c.getSource().getPlayerOrException(),1))
            .then(argument("count",IntegerArgumentType.integer(1,MAX_TARGET))
                .executes(c->standalone(c.getSource().getPlayerOrException(),IntegerArgumentType.getInteger(c,"count"))))
            .then(FactoryDesk.commands())
            .then(literal("arm").executes(c->ForgeDesk.arm(c.getSource().getPlayerOrException())));
    }
    private static int standalone(ServerPlayer player,int count){
        return display(player,count,player.getInventory().items,false);
    }
    private static String percent(double p){
        return p<1 && p>=.999995?">99.999%":decimal(p*100)+"%";
    }
    private static MutableComponent hint(String label,Component lines){
        return Component.literal(" ["+label+"]").withStyle(s->s.withColor(ChatFormatting.AQUA)
            .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,lines)));
    }
    private static Component outcomes(Odds odds,Run run){
        var text=Component.literal("每块金板最终只得一种结果。按全部 "+run.blanks()+" 次计算平均产量，不提前抵料。");
        for(var row:odds.pool()){
            double share=odds.share(row);
            text.append("\n").append(ForgeGuide.sample(row.item()).getHoverName())
                .append(" ×"+row.count()+" · "+percent(share)+" · 平均 "+decimal(share*row.count()*run.blanks()));
        }
        return hint("所有结果",text);
    }
    private static Component continuous(PrecisionRecipes.Line line){
        var f=flow(line.odds(),id->line.plate().test(ForgeGuide.sample(id)));
        var other=decimal(f.attempts()*LOOPS);
        return hint("连续供料",Component.literal("长期平均每产 1 件，装配 "+decimal(f.attempts())+" 次。")
            .append("\n不回流时金板 "+decimal(f.attempts())+"，小齿轮、大齿轮、铁粒各 "+other+"。")
            .append("\n若返出的金板和小齿轮全部送回产线，外供金板约 "+decimal(f.plates())+
                "，小齿轮约 "+decimal(f.small())+"，其余照旧。")
            .append("\n只计直接回流，不折算其他副产物，也不从本次备料中扣减。"));
    }
    private static Component path(Route route){
        var b=route.bill();
        String label=b.lots()==0?"自产":"委托 "+b.lots()+" 单"+(b.shaftsMade()>0?"＋自产":"");
        var text=Component.literal(label+" · 合金 "+b.alloy()+"，木板 "+b.wood()+
            (b.emeralds()>0?"，绿宝石 "+b.emeralds():""));
        var more=Component.literal("传动杆新制 "+b.shaftsMade()+"，余 "+b.spareShafts()+" 根")
            .append("\n用传动杆做小齿轮 "+b.smallCraft()+"、大齿轮 "+b.largeCraft())
            .append("\n小齿轮升级 "+b.upgrades()+" 个，余 "+b.spareSmall()+" 个小齿轮");
        if(b.lots()>0)more.append("\n已含代工用合金 "+b.lots()*WheelOrder.LOT.input().count()+
            " 份，拿到小齿轮 "+b.lots()*WheelOrder.LOT.result().count()+" 个");
        if(!b.funded()){
            StringBuilder missing=new StringBuilder(" · 缺");
            if(b.missAlloy()>0)missing.append(" 合金 ").append(b.missAlloy());
            if(b.missWood()>0)missing.append(" 木板 ").append(b.missWood());
            if(b.missEmeralds()>0)missing.append(" 绿宝石 ").append(b.missEmeralds());
            text.append(Component.literal(missing.toString()).withStyle(ChatFormatting.YELLOW));
        }
        return text.append(hint("用料",more)).append("\n  现料能开工 "+route.canStart()+" 次，达标约 "+percent(route.chance()));
    }
    static int display(ServerPlayer player,int goal,List<ItemStack> bag,boolean fromForge){
        if(goal==0){
            player.sendSystemMessage(Component.literal("精密构件已够，不需要额外装配。"));
            return 1;
        }
        if(goal<0 || goal>MAX_TARGET)return Exchange.fail(player,"单次装配估算上限为 "+MAX_TARGET+" 件，请分批查看。");
        var line=PrecisionRecipes.read(player.level());
        if(line==null)return Exchange.fail(player,"当前精密构件装配配方无法核对，请查看 JEI。");
        var stock=PrecisionRecipes.count(line,bag);
        if(stock==null)return Exchange.fail(player,"装配材料标签重叠，无法可靠分配库存。");
        double p=line.odds().success();
        var run=estimate(goal,p);
        if(run==null)return Exchange.fail(player,"当前产率过低，请减少目标数量再估算。");
        player.sendSystemMessage(Component.literal("精密构件 · "+(fromForge?"补缺 ":"另做 ")+goal+" 件 · 单次 "+percent(p)+
            " · 平均投入 "+decimal(run.expected())+" 块金板").withStyle(ChatFormatting.GOLD).append(outcomes(line.odds(),run)).append(continuous(line)));
        player.sendSystemMessage(Component.literal("按九成把握备 "+run.blanks()+" 次，达标约 "+percent(run.probability())+
            "。每次五轮，共 "+run.deployments()+" 次部署。"));
        player.sendSystemMessage(Component.literal("金板 "+stock.plates()+"/"+run.blanks()+"，铁粒 "+stock.nuggets()+"/"+run.wheels()+
            "，小齿轮 "+stock.small()+"/"+run.wheels()+"，大齿轮 "+stock.large()+"/"+run.wheels()+"（有/需）"));
        if(stock.plates()<run.blanks())FactoryDesk.metal(player,bag,"补金板",Map.of(FactoryPlan.plate("gold"),run.blanks()));
        if(line.boards()==null){
            player.sendSystemMessage(Component.literal("传动杆或齿轮配方已变动，仅列装配需求。"));
            return 1;
        }
        boolean enabled=Exchange.catalog().orders().contains(WheelOrder.LOT);
        var result=budget(stock,run,p,enabled?WheelOrder.LOT.uses():0,WheelOrder.LOT.emeralds());
        if(result.platesMissing()>0 || result.nuggetsMissing()>0)
            player.sendSystemMessage(Component.literal("各路线另缺金板 "+result.platesMissing()+"、铁粒 "+result.nuggetsMissing()+"。")
                .withStyle(ChatFormatting.YELLOW));
        for(var route:result.routes())player.sendSystemMessage(path(route));
        if(result.routes().size()>1)
            player.sendSystemMessage(Component.literal("职业房机械师三级起 · 按原价及满库存分别试算，实际看窗口。")
                .append(action("机械师","orders machinist")));
        var note=Component.literal("按普通主背包余料估计，最多算到本次目标批数。未计在制品及失败返料。");
        if(!fromForge)note.append(action("另做 2 件","precision 2")).append(action("另做 5 件","precision 5"));
        player.sendSystemMessage(note.append(action("零件备料","precision parts")));
        return 1;
    }
}
