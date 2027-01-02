package dev.expedition.exchange;

import java.util.*;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import static net.minecraft.commands.Commands.literal;
import static dev.expedition.exchange.Exchange.*;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.TripGear.*;

/** Optional route advice. Never scan workshop goals from inventory events or automatic departure hints. */
final class TripGearDesk {
    private TripGearDesk(){}
    static LiteralArgumentBuilder<CommandSourceStack> route(Mode mode,boolean longer){
        return literal("gear").executes(c->show(c.getSource().getPlayerOrException(),mode,longer));
    }
    static MutableComponent link(Mode m,boolean longer){
        return action("看穿戴",TripCrew.key(m,longer)+" gear");
    }
    static void summary(ServerPlayer p,DepartureBag bag,Mode mode,boolean longer,boolean powder){
        var base=bag.advice(mode,longer).base();
        if(!powder)base=new Departure.Target(base.lights(),base.meals(),0);
        var changes=bag.gear.plan(mode,base).savings(mode);
        if(!changes.isEmpty())p.sendSystemMessage(Component.literal(changes).withStyle(ChatFormatting.GRAY));
    }
    private static int show(ServerPlayer p,Mode mode,boolean longer){
        if(!loaded.departure().enabled() || p instanceof net.minecraftforge.common.util.FakePlayer ||
                p.isRemoved() || !p.isAlive() || p.isSpectator() || !JourneyDesk.clearHands(p))
            return fail(p,"请启用远征清单，收好物品并关窗后再查穿戴。");
        try{
            var bag=DepartureBag.personal(p,mode);
            var outfit=TripWear.armor(p);
            var key=TripCrew.key(mode,longer);
            p.sendSystemMessage(Component.literal(DepartureDesk.title(mode)+(longer?"长途":"短途")+" · 当前穿戴")
                .withStyle(ChatFormatting.GOLD).append(link(mode,longer)).append(action("查补给",key)));
            var tally=bag.target(mode,longer);
            var gap=tally.missing(JourneyLog.stock(bag,mode));
            var stock=Component.literal((mode==Mode.DIVE?"水下照明 ":"照明 ")+tally.lights()+" · "+
                FieldRation.valueOf(mode.name()).label+"备用 "+tally.meals());
            if(tally.powders()>0)stock.append(" · 显迹粉 "+tally.powders());
            if(!gap.empty())stock.append("（还缺 "+ResupplyPlan.list(gap)+"）");
            p.sendSystemMessage(stock);
            summary(p,bag,mode,longer,true);
            if(mode==Mode.DIVE){
                var air=bag.air;
                var line=Component.literal(air.advice()+" · "+air.worn().text());
                if(air.state()==Departure.SupplyState.CONNECTED && !bag.gear.supplied())
                    line.append("。储气不足一半、头盔耐久偏低或数据待核时保留全部备用。");
                else if(air.spare().stored()>0 && air.state()!=Departure.SupplyState.CONNECTED)
                    line.append("。包内气罐不能直接供气。");
                p.sendSystemMessage(line);
            }
            if(!bag.lens && bag.kits.contains(mode))
                p.sendSystemMessage(Component.literal("已穿观测组合，带上望远镜才能单点观测。"));
            if(!bag.kits.contains(mode) && FieldWear.available())
                p.sendSystemMessage(Component.literal("可选 · "+mode.title+"观测组合尚未穿齐。").append(action("看搭配","gear field")));
            String ability=ability(outfit,mode);
            if(!ability.isEmpty())p.sendSystemMessage(Component.literal(ability));
            if(bag.skipped>0 || outfit.uncertain()){
                p.sendSystemMessage(Component.literal("有物品或防具无法核实，暂缓升级建议。"));
                return 1;
            }
            if(outfit.urgent()){
                var places=new StringJoiner("、");
                for(var piece:outfit.pieces())if(piece.fragile())places.add(piece.place());
                var line=Component.literal(places+"耐久不超过两成，先修再考虑强化。");
                if(loaded.roster())line.append(action("整套维修","service set details"));
                p.sendSystemMessage(line);
                return 1;
            }
            if(mode==Mode.DIVE && !outfit.canConsiderDive(bag.air))return 1;
            if(!gap.empty() || outfit.pieces().isEmpty() || !MasterDesk.available(p)
                || loaded.tempering().targets().isEmpty())return 1;
            return upgrade(p,mode,longer,outfit);
        }catch(RuntimeException|LinkageError unavailable){
            return fail(p,"穿戴无法核对，按常规补给准备。");
        }
    }
    static String ability(Outfit outfit,Mode mode){
        var info=new StringJoiner(" · ");
        switch(mode){
            case DIVE -> {
                if(outfit.best(DIG)>0)info.add("水下速掘只改善采掘");
                if(outfit.best(BREATH)>0)info.add("呼吸 "+outfit.best(BREATH)+" 只延缓缺氧");
                if(info.length()>0)info.add("不能代替供气");
            }
            case RUIN -> {
                if(outfit.best(GUARD)>0)info.add("已有保护");
                if(outfit.best(FIRE)>0)info.add("已有火焰保护");
                if(info.length()>0)info.add("仍须另备抗火");
            }
            case PATH -> {
                if(outfit.best(FALL)>0)info.add("摔落保护 "+outfit.best(FALL)+" 减轻落地伤害，不能缓降");
            }
            case MINE -> {
                long n=outfit.pieces().stream().filter(piece->piece.level(LAST)>0).count();
                if(n>0)info.add(n+" 件已有耐久强化，出发前仍要看剩余耐久");
            }
        }
        return info.toString();
    }
    private static int upgrade(ServerPlayer p,Mode m,boolean longer,Outfit outfit){
        try{
            var review=StudyUseProbe.read(p);
            var option=outfit.next(m,longer,review.choices());
            if(option.isEmpty())return 1;
            var c=option.get();
            var q=c.quote();
            var row=Component.literal("可选 · "+c.place()+" ").append(MidDesk.name(c.item()))
                .append(" → ").append(ArmorBench.label(q.mark())).append(" · ")
                .append(MidDesk.name(c.material())).append(" ×"+q.units()+"，可用余量 "+c.split().left())
                .append(" · "+ServiceAnvil.fee(p,q.cost())).append(StudyUseDesk.link());
            if(m==Mode.DIVE && c.item().equals(Tempering.STEEL+"helmet"))
                row.append("（钢盔不能接气，水肺照带）");
            p.sendSystemMessage(MidDesk.hover(row,Component.literal("已扣除急修和已记目标留料。拿回主手后查铁砧报价。")));
        }catch(RuntimeException|LinkageError changed){
            p.sendSystemMessage(Component.literal("强化余料暂时无法核对。").append(StudyUseDesk.link()));
        }
        return 1;
    }
}
