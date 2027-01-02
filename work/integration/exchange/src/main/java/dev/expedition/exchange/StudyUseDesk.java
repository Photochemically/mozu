package dev.expedition.exchange;

import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import static dev.expedition.exchange.Exchange.action;
import static dev.expedition.exchange.MasterGoods.*;
import static dev.expedition.exchange.MidDesk.*;
import static dev.expedition.exchange.StudyUse.*;

/** A single private view, with explicit detail expansion. No free rewards or automatic choices. */
final class StudyUseDesk {
    private StudyUseDesk(){}
    static MutableComponent link(){return action("成品用途","path master use");}
    static String hint(String item){
        return switch(item){
            case WAND -> "建造用，按设定的对称方式放置方块。已有一把时可先比较材料。";
            case WOVEN -> "可给钢甲、潜水头盔或潜水靴强化耐久。每次只升一级，已附魔的装备要按现级算用料。";
            default -> "";
        };
    }
    static int show(ServerPlayer p,boolean all){
        if(p instanceof net.minecraftforge.common.util.FakePlayer||p.isRemoved()||!p.isAlive()
                ||p.isSpectator()||!JourneyDesk.clearHands(p))
            return Exchange.fail(p,"先收好物品并关掉菜单，再核对研习成品。");
        try{
            if(!MasterDesk.available(p))return Exchange.fail(p,"请先查看当前高阶补给条件。");
            var data=StudyUseProbe.read(p);
            var state=Exchange.rewardState(p,"master");
            var stock=data.stock();
            var head=Component.literal("研习成品").withStyle(ChatFormatting.GOLD)
                    .append(Exchange.rewardLink(p,"master")).append(action("研习路线","path master"));
            if(data.bookmark()!=null)head.append(action("材料目标","trip source"));
            p.sendSystemMessage(head);
            var register=Component.empty();
            for(String id:stock.carried().keySet())if(stock.register(id))register.append(" ").append(name(id));
            if(!register.getSiblings().isEmpty())
                p.sendSystemMessage(Component.literal("先登记，再使用 · 重新拿入主背包").append(register)
                        .append(action("重查","path master use")));
            if(stock.register(MidGoods.DARK))
                p.sendSystemMessage(Component.literal("先把 4 个稳定织物放在一格，再将暗金属锭拿进主背包。"));
            if(stock.uncertain())p.sendSystemMessage(Component.literal("维修或目标有待核项，暂不判断能否花料。").withStyle(ChatFormatting.YELLOW));
            if(data.worn()>0){
                var warning=Component.literal(data.worn()+" 件防具耐久不足或等于两成，建议先修。");
                if(Exchange.loaded.roster())warning.append(action("整套维修","service set details"));
                p.sendSystemMessage(warning);
            }
            if(standard(Exchange.reward("master"))&&state==Claims.Status.READY)reward(p,data);
            if(data.choices().isEmpty()){
                if(!Exchange.loaded.tempering().targets().isEmpty())
                    p.sendSystemMessage(Component.literal("暂无可核价的强化。穿上或主手拿钢甲、潜水头盔或潜水靴后重查。")
                            .append(action("铁砧明细","gear enhance")));
            }else{
                for(var c:data.choices()){
                    p.sendSystemMessage(option(p,c,all));
                    if(!all)break;
                }
                var footer=Component.literal("每项单独试算。主手拿防具复核，再去铁砧。");
                if(data.choices().stream().anyMatch(Choice::held))footer.append(action("查费用","gear enhance"));
                if(!all&&data.choices().size()>1)footer.append(action("全部 "+data.choices().size()+" 项","path master use all"));
                else if(all)footer.append(link());
                if(Exchange.loaded.departure().enabled())footer.append(DepartureDesk.link(null));
                p.sendSystemMessage(footer);
            }
            if(all&&data.unsupported()>0)p.sendSystemMessage(Component.literal(data.unsupported()+" 件未列出可行强化，主手查看冲突或上限。"));
            uses(p,data,all);
            return 1;
        }catch(RuntimeException|LinkageError unavailable){
            return Exchange.fail(p,"配方、研习条件或装备无法核对，请先查看 /mozu rewards master。");
        }
    }
    private static void reward(ServerPlayer p,StudyUseProbe.Review data){
        var line=Component.literal(data.wand()?"主背包已有对称之杖。":"常做对称建筑可选对称之杖。");
        var bridge=bridge(data.choices(),Claims.Status.READY,true);
        if(bridge.isPresent()){
            var c=bridge.get();
            line.append("选两份钢织星线可补齐"+c.place()+"的 ").append(ArmorBench.label(c.quote().mark()))
                    .append("，可用余量 "+(2-c.split().shortage())+"。");
            if(c.levelsShort()>0)line.append("还差 "+c.levelsShort()+" 级。");
        }else if(!data.stages().isEmpty()){
            var slot=data.choices().stream().filter(c->c.material().equals(WOVEN)&&data.stages().containsKey(c.place()))
                    .findFirst().orElseThrow().place();
            line.append("两份钢织星线可让"+slot+"多备 "+data.stages().get(slot)+" 次耐久强化用料，经验另计。");
        }else line.append("钢织星线可留作后续防具强化。");
        p.sendSystemMessage(hover(line,Component.literal("二选一。未领材料未计入现货，领后请重查。")));
    }
    private static MutableComponent option(ServerPlayer p,Choice c,boolean all){
        var a=c.split();
        String label=c.wornOut()?"先维修":a.uncertain()?"待复核":a.register()?"先登记":
                a.shortage()>0?"差 "+a.shortage()+" 份":c.levelsShort()>0?"差 "+c.levelsShort()+" 级":"可试";
        var row=Component.literal(label+" · "+c.place()+" ").append(name(c.item())).append(" → ")
            .append(ArmorBench.label(c.quote().mark())).append(" · ").append(name(c.material()))
            .append(" "+a.free()+"/"+a.units());
        if(a.shortage()==0&&!a.uncertain())row.append("，用后余 "+a.left());
        if(a.repair()>0||a.work()>0)row.append("（已留 "+(a.repair()+a.work())+"）");
        var fee=ServiceAnvil.fee(p,c.quote().cost());
        if(!all)row.append(" · "+fee);
        var detail=Component.literal("主背包 "+a.held()+" · 急修 "+a.repair()+" · 目标 "+a.work()
                +" · 余量 "+a.free()+"\n"+fee+" · 下次基础费 "+c.quote().newPrior()+"\n铁砧左放防具、右放普通材料，不改名。最终以实际出料为准。");
        return hover(row.withStyle(c.ready()?ChatFormatting.GREEN:ChatFormatting.YELLOW),detail);
    }
    private static void uses(ServerPlayer p,StudyUseProbe.Review data,boolean all){
        var s=data.stock();
        var forge=new TreeMap<String,Integer>();
        for(String id:List.of(SHEET,ForgePlan.CRIMSON,ForgeSupply.AZURE))
            if(s.count(id)>0)forge.put(id,s.count(id));
        if(!forge.isEmpty()&&ForgeGuide.available(p))p.sendSystemMessage(Component.literal("以太工坊可核对 ")
                .append(bill(forge)).append(action("按缺装算","forge fill routes")));
        if(s.count(FIBER)>0){
            var split=s.split(FIBER,1);
            var line=Component.literal("星纤维 "+s.count(FIBER)+" · 工坊与急修留 "+(split.work()+split.repair()));
            if(MasterProbe.verified(p,MasterCraft.WIRE_LOOM)||MasterProbe.verified(p,MasterCraft.WIRE_MIX))
                line.append(" · 配钢线可制钢织星线");
            if(Exchange.loaded.tempering().targets().getOrDefault(Tempering.STEEL+"helmet",List.of()).stream()
                    .anyMatch(r->r.material().equals(FIBER)))line.append(" · 也可留给钢盔水下速掘");
            p.sendSystemMessage(line);
        }
        if(s.count(SOCKET)+s.count(REFINE)+s.count(TABLE)>0){
            var row=Component.literal("神化 · ");
            if(s.count(SOCKET)>0)row.append("镶孔符石先查装备孔位。");
            if(s.count(REFINE)>0)row.append("强化符石先查已有词缀。");
            if(s.count(TABLE)>0)row.append("重铸台使用前先记下装备。");
            p.sendSystemMessage(row.append(action("主手检查","gear")));
        }
        if(data.wand()&&all)p.sendSystemMessage(Component.literal(hint(WAND)));
        if(all&&s.count(WOVEN)>0&&SilentParts.active()&&Exchange.loaded.weaves().rules().stream()
                .flatMap(r->r.parts().stream()).anyMatch(part->part.mat()==Weaves.Material.steelwoven_fiber))
            p.sendSystemMessage(Component.literal("钢织星线也可留给寂静装备的绑定部件。").append(action("查部件","gear parts")));
    }
}
