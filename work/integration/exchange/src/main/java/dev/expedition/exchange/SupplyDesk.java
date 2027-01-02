package dev.expedition.exchange;

import java.util.*;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import static net.minecraft.commands.Commands.literal;
import static dev.expedition.exchange.FieldMachines.*;
import static dev.expedition.exchange.ProvisionOrder.*;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.FieldRation.Route;
import static dev.expedition.exchange.Exchange.*;

/** On-demand production order for one trip. Equipment, air and observation bonuses remain personal. */
final class SupplyDesk {
    private SupplyDesk(){}
    static LiteralArgumentBuilder<CommandSourceStack> route(Mode mode,boolean extended){
        var line=literal("line").executes(c->{
            var p=c.getSource().getPlayerOrException();
            return report(p,mode,extended,List.of(p),false);
        });
        for(var f:TravelRecord.Focus.values())if(f.available(mode,true,true,true))
            line.then(literal(f.key()).executes(c->PackingDesk.production(c.getSource().getPlayerOrException(),mode,extended,f)));
        return line;
    }
    static Routes routes(ServerPlayer p,Mode mode){
        var r=FieldRation.valueOf(mode.name());
        boolean food=loaded.rations() && RationRecipes.food(p,r);
        var f=FieldFind.valueOf(mode.name());
        var mills=loaded.finds()?f.sources.stream().map(s->FindShelf.supply(p,f,s,0)).toList():List.<FieldFind.Supply>of();
        Set<String> deploy=new HashSet<>();
        for(var id:List.of(COAL,CHARCOAL))if(deploy(p,id))deploy.add(id);
        return new Routes(DepartureLights.routes(p),deploy,
            food && RationRecipes.valid(p,r,Route.HAND),food && RationRecipes.valid(p,r,Route.MIX),
            food?RationRecipes.amount(p,r):0,food && bottle(p,r),mills,
            mode==Mode.DIVE && food && loaded.coast()?CoastRoutes.live(p):null);
    }

    static int report(ServerPlayer p,Mode mode,boolean extended,List<ServerPlayer> members,boolean shared){
        if(!TripCrew.enabled())return fail(p,"未启用远征补给生产清单");
        var goal=loaded.departure().target(mode,extended);
        if(!loaded.finds())goal=new Departure.Target(goal.lights(),goal.meals(),0);
        boolean dive=mode==Mode.DIVE;
        var bags=members.stream().map(member->new DepartureBag(member,dive)).toList();
        if(!shared){
            if(members.size()!=1 || members.get(0)!=p)return fail(p,"请按个人或小队分别查询。");
            goal=bags.get(0).goal(mode,extended);
        }
        var routes=routes(p,mode);
        var order=new ProvisionOrder(mode,goal,bags.stream().map(b->b.pack(mode)).toList(),routes);
        int self=members.indexOf(p);
        var own=bags.get(self);
        var r=FieldRation.valueOf(mode.name());
        var title=Component.literal(DepartureDesk.title(mode)+(extended?"长途":"短途")+(shared?" · 通用 "+members.size()+" 人用量":" · 个人用量"))
            .withStyle(ChatFormatting.GOLD).append(action("个人清单",TripCrew.key(mode,extended)));
        if(!shared)title.append(action("组队",TripCrew.key(mode,extended)+" crew"));
        p.sendSystemMessage(title);
        if(shared)send(p,"小队按通用量备份，不折算个人装备。");
        else TripGearDesk.summary(p,own,mode,extended,true);
        if(dive){
            long warnings=bags.stream().filter(b->b.air.state()!=Departure.SupplyState.CONNECTED
                || b.air.worn().uncertain()>0).count();
            send(p,"供气待查 "+warnings+" 人 · 你"+(own.air.worn().uncertain()>0?"的气源有未核实项":own.air.advice()));
        }
        var issue=Component.literal("成品 ");
        split(issue,dive?"水下灯":"照明",order.lights,self);
        split(issue," "+r.label,order.meals,self);
        if(loaded.finds())split(issue," 显迹粉",order.powders,self);
        p.sendSystemMessage(issue);
        process(p,mode,order,routes,self,members.size());
        if(own.skipped>0)send(p,"你有 "+own.skipped+" 堆异常物品未统计");
        p.sendSystemMessage(Component.literal("按当前随身物品估算，设备、热源与罐中液体另备。不会自动取放，交接后重新核对。")
            .withStyle(ChatFormatting.GRAY));
        return 1;
    }
    static void personal(ServerPlayer p,ResupplyPlan plan){
        var order=plan.order();
        var line=Component.literal("现货 ");
        split(line,plan.mode()==Mode.DIVE?"水下灯":"照明",order.lights,0);
        split(line," 行粮或药水",order.meals,0);
        if(order.powders.target()>0)split(line," 显迹粉",order.powders,0);
        p.sendSystemMessage(line);
        process(p,plan.mode(),order,plan.routes(),0,1);
        send(p,"留样不投料。设备、热源和供液另备。开箱只补普通成品，工具与供气自备。");
    }
    private static void process(ServerPlayer p,Mode mode,ProvisionOrder order,Routes routes,int self,int count){
        var r=FieldRation.valueOf(mode.name());
        boolean dive=mode==Mode.DIVE;
        lighting(p,order,routes,dive);
        kitchen(p,order,r,routes);
        if(order.powders.target()>0)powder(p,order,FieldFind.valueOf(mode.name()),routes);

        var mine=order.assigned.get(self);
        if(!mine.isEmpty()){
            var line=Component.literal((count==1?"备料合计":"你负责备料")+(order.shore.seed>0?"（全队共留一株海带）":"")).withStyle(ChatFormatting.AQUA);
            mine.forEach((id,n)->add(line,id,n));
            p.sendSystemMessage(line);
        }else if(count>1 && order.afterFluid.get(self).isEmpty())send(p,"你无需提供加工原料。请按上方提示调剂成品。");
        if(!order.afterFluid.get(self).isEmpty()){
            var reserve=Component.literal("若能供液，你另备").withStyle(ChatFormatting.YELLOW);
            order.afterFluid.get(self).forEach((id,n)->add(reserve,id,n));
            p.sendSystemMessage(reserve);
        }
    }
    private static void split(MutableComponent text,String title,Split s,int self){
        text.append(title+" "+s.packed()+"/"+s.target());
        if(s.move()>0)text.append("（队内调剂 "+s.move()+"）");
        int move=s.transfer().get(self);
        if(move!=0)text.append(Component.literal((move<0?" 你可分出 ":" 你可接收 ")+Math.abs(move)).withStyle(ChatFormatting.YELLOW));
    }
    private static void send(ServerPlayer p,String text){p.sendSystemMessage(Component.literal(text));}
    private static void add(MutableComponent text,String id,int count){
        if(count==0)return;
        var item=ForgeGuide.sample(id);
        text.append(" ").append(item.isEmpty()?Component.literal(id):item.getHoverName()).append(" ×"+count);
    }

    private static void lighting(ServerPlayer p,ProvisionOrder order,Routes routes,boolean dive){
        var lamps=order.lamps;
        if(lamps.added(dive)>0)send(p,DepartureDesk.lightingBill(lamps));
        if(lamps.batches()>0){
            int auto=routes.deploy().stream().mapToInt(order::used).sum();
            int bench=lamps.batches()-auto;
            if(auto>0)send(p,"机械手持燃料，带上放木棍 ×"+auto+"，出火把 "+4*auto
                +(bench>0?"。另用工作台做 "+4*bench+" 支":""));
            else send(p,"机械手路线未核实，按工作台制作。");
        }
        if(lamps.shortfall()>0)send(p,(dive?"水下照明":"照明")+"还缺 "+lamps.shortfall()
            +(dive?"，火把不能直接下水":"，可另备现成光源"));
    }

    private static void kitchen(ServerPlayer p,ProvisionOrder order,FieldRation r,Routes routes){
        if(order.meals.produce()==0)return;
        if(order.shore.local()>0){
            var shore=order.shore;
            send(p,"沿海备餐 · "+shore.instructions()+"。生鱼和鲜海带先烟熏，干海带块拆开。留种量不下锅。");
        }
        if(!routes.hand() && !routes.hot()){
            if(order.missingMeals==0)return;
            send(p,"其余行粮缺料或配方未核实。另备 "+r.label+"饮用药水 ×"+order.missingMeals);
            return;
        }
        var batch=order.food;
        if(batch.total()>0){
            int surplus=batch.total()-order.meals.produce();
            var note=Component.literal("行粮 · "+(batch.mix()>0?"加热搅拌 "+batch.mix()+" 批 ":"")
                +(batch.hand()>0?"手作 "+batch.hand()+" 次 ":"")+"→ "+batch.total()+" 包"
                +(surplus>0?"，余 "+surplus+" 包":""));
            p.sendSystemMessage(note.append(action("配方","food "+r.mode.key())));
        }
        if(order.missingMeals==0)return;
        int left=order.missingMeals;
        if(order.basesToProcess>0){
            var pending=order.conditional;
            var line=Component.literal("待供液 · 先加工 "+order.basesToProcess+" 件基础食材");
            upstream(line,r,routes,order.basesToProcess);
            line.append(" → "+(pending.mix()>0?"热搅拌 "+pending.mix()+" 批 ":"")
                +(pending.hand()>0?"手作 "+pending.hand()+" 次 ":"")+"可再做 "+pending.total()+" 包");
            if(pending.total()>left)line.append("，余 "+(pending.total()-left)+" 包");
            p.sendSystemMessage(line.withStyle(ChatFormatting.YELLOW));
            left-=pending.total();
        }
        if(left<=0)return;
        var rest=Component.literal((order.basesToProcess>0?"供液后仍缺 ":"还缺 ")+left+" 包");
        boolean mixed=routes.hot() && (!routes.hand() || left>=2);
        int runs=mixed?(left+1)/2:left;
        int base=order.shortage(r.food,mixed?2*runs:runs);
        rest.append(mixed?"，若走热搅拌另备":"，若用手作另备");
        add(rest,r.food,base);
        add(rest,mixed?r.basin:r.hand,order.shortage(mixed?r.basin:r.hand,runs));
        add(rest,FieldRation.WRAP,order.shortage(FieldRation.WRAP,runs));
        p.sendSystemMessage(rest);
        if(base>0 && (routes.spout()>0 || routes.bottle())){
            var line=Component.literal("另制基础食材 ×"+base);
            upstream(line,r,routes,base);
            p.sendSystemMessage(line);
        }
    }
    private static void upstream(MutableComponent line,FieldRation r,Routes routes,int base){
        if(r.base().input()!=null)add(line,r.base().input(),base);
        String fluid=r.base().label();
        if(routes.spout()>0)line.append((r.base().input()==null?" · 动力冲压 ":" · 注液器 ")+fluid+" "+routes.spout()*base+" mB");
        if(routes.bottle())line.append((routes.spout()>0?" 或":" ·")+" 灌装机 "+fluid+" "+250*base+" mB");
    }
    private static void powder(ServerPlayer p,ProvisionOrder order,FieldFind f,Routes routes){
        if(order.powders.produce()==0)return;
        for(var row:order.grind){
            var line=Component.literal("制粉");
            add(line,row.input().id(),row.units());
            String method=row.mill()?"石磨":"";
            if(row.energy()>0)method+=(row.mill()?"或":"")+"粉碎机 "+row.cost()+" FE";
            line.append(" → "+row.output()+" 份 · "+method);
            p.sendSystemMessage(line);
        }
        int missing=order.powders.produce()-order.powderOutput();
        if(missing>0){
            var text=Component.literal("粉还缺 "+missing+" 份");
            routes.mills().stream().filter(s->s.mill() || s.energy()>0).findFirst().ifPresent(s->{
                int yield=s.source().count();
                add(text.append("，可另备"),s.source().id(),(missing+yield-1)/yield);
            });
            p.sendSystemMessage(text.append(action("可替代原料","finds "+f.mode.key())));
        }else if(missing<0)send(p,"按整批加工，多出 "+(-missing)+" 份粉。");
    }
}
