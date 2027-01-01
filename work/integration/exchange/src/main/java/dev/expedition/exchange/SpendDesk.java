package dev.expedition.exchange;

import java.util.*;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import static net.minecraft.commands.Commands.*;
import static dev.expedition.exchange.Exchange.*;
import static dev.expedition.exchange.MidGoods.*;
import static dev.expedition.exchange.SpendPlan.*;

/** Short default with optional one-lane and single-material comparisons. */
final class SpendDesk {
    static final String ROOT="start spend";
    private static final int PAGE=3;
    private SpendDesk(){}
    static LiteralArgumentBuilder<CommandSourceStack> commands(){
        var root=literal("spend").executes(c->ReturnDesk.spend(c.getSource().getPlayerOrException(),"",1));
        for(var op:List.of("mark","clear","renew"))
            root.then(literal(op).executes(c->ReturnDesk.spend(c.getSource().getPlayerOrException(),op,1)));
        var keys=new ArrayList<>(List.of("hand","hold","check","balance"));
        for(var lane:Lane.values())keys.add(lane.key());
        for(var key:keys)root.then(literal(key)
            .executes(c->ReturnDesk.spend(c.getSource().getPlayerOrException(),key,1))
            .then(argument("page",IntegerArgumentType.integer(1,100)).executes(c->
                ReturnDesk.spend(c.getSource().getPlayerOrException(),key,IntegerArgumentType.getInteger(c,"page")))));
        return root;
    }
    private static MutableComponent text(String s){return Component.literal(s);}
    static MutableComponent name(String id){
        var stack=ForgeGuide.sample(id);
        return stack.isEmpty()?text(id):Component.empty().append(stack.getItem().getDescription());
    }
    private static MutableComponent title(SpendProbe v,Choice c){
        var out=text(c.title());
        var upgrade=v.upgrades.get(c);
        if(upgrade!=null)out.append(" · ").append(ArmorBench.label(upgrade));
        var offer=v.quotes.get(c);
        if(offer!=null){
            out.append(" 换 ").append(offerLabel(offer.result()));
            if(offer.mark()!=null)out.append(" ").append(ArmorBench.label(offer.mark()));
        }
        return out;
    }
    private static MutableComponent nav(String key,int index,int count){
        var out=text(" "+index+"/"+count);
        String cmd=ROOT+" "+key+" ";
        if(index>1)out.append(action("上页",cmd+(index-1)));
        if(index<count)out.append(action("下页",cmd+(index+1)));
        return out;
    }
    private static void line(ServerPlayer p,String s){p.sendSystemMessage(text(s).withStyle(ChatFormatting.GRAY));}
    private static MutableComponent registration(Ledger b){
        String note=b.hasPair()?(b.split()?"把稳定织物合到同一格，再拿起核对。":"两样都在，重新拿起一叠核对进度。"):
            "先攒暗金属锭 "+Math.min(1,b.stock(DARK))+"/1、同格稳定织物 "+Math.min(4,b.stock(FABRIC_ID))+"/4。";
        return text(note+"登记不扣料。").withStyle(ChatFormatting.YELLOW).append(action("中期备料","path mid base"));
    }
    private static void care(ServerPlayer p,SpendProbe v,boolean full){
        if(v.repairs==null){line(p,"整套维修未启用，另查维修料。");return;}
        var rows=v.repairs.rows();
        long critical=rows.stream().filter(r->r.job().critical()).count();
        if(full||critical>0||v.partial){
            var out=text("受损 "+rows.size()+" 件 · 低耐久 "+critical+" 件");
            out.append(action("维修明细","service set details"));
            if(GearPlanMenu.enabled())out.append(action("比较换装","gear plan"));
            p.sendSystemMessage(out);
        }
        if(v.partial)line(p,"维修有省略项，另核异常数据和备选材料。");
        if(!full&&critical==0)return;
        for(var row:rows){
            var j=row.job();
            if(!j.critical())continue;
            var out=text(j.place()+" "+j.left()+"/"+j.max()+" · 先停用").withStyle(ChatFormatting.GOLD);
            if(row.draws().isEmpty())out.append("，普通维修方案待核");
            for(var draw:row.draws()){
                out.append(" · ").append(name(draw.step().material().id())).append(" 留 "+draw.allocated()+"/"+draw.step().units());
                if(draw.missing()>0)out.append("，还缺 "+draw.missing());
                if(full&&draw.step().bill()!=null)out.append(" · 备齐后").append(ServiceAnvil.visits(p,draw.step().bill()));
            }
            p.sendSystemMessage(out);
            if(!full)break;
        }
        if(full)line(p,"低耐久先留普通料。其他维修与制作互为备选。上砧前另核费用，整套明细按原背包计算。");
    }
    private static void describe(ServerPlayer p,SpendProbe v,Choice c,boolean first){
        var b=v.ledger;
        boolean direct=c.actionable(b);
        var label=first?(direct?"先试 · ":c.lane()==Lane.TRADE?"可问价 · ":"先核对 · "):c.lane().label+" · ";
        var out=text(label).withStyle(direct?ChatFormatting.GREEN:ChatFormatting.GOLD).append(title(v,c));
        if(!c.link().isEmpty())out.append(action("细看",c.link()));
        p.sendSystemMessage(out);
        var money=Component.empty();
        c.cost().forEach((id,n)->{
            int after=c.roomAfter(b,id);
            if(!money.getSiblings().isEmpty())money.append("，");
            money.append(name(id)).append(" ×"+n);
            if(after<0){
                money.append(text(" 缺 "+(-after)).withStyle(ChatFormatting.YELLOW));
                int held=b.stock(id)-b.left(id);
                if(held>0){
                    var reasons=new StringJoiner("、");
                    for(var reason:Hold.values())if(b.held(id,reason)>0)reasons.add(reason.name);
                    money.append("（"+reasons+"留 "+held+"）");
                }
            }else money.append(" 余 "+after);
        });
        p.sendSystemMessage(money);
        var site=c.site();
        String where=site.station()+(site.pos()==null?"":" · "+site.pos().directions());
        line(p,c.note()+" · "+where+(site.reason().isEmpty()?"":"，"+site.reason()));
        var repair=v.repair(c);
        if(repair!=null)for(var draw:repair.draws()){
            var bill=draw.step().bill();
            if(bill!=null)p.sendSystemMessage(text("备齐后").append(ServiceAnvil.visits(p,bill)));
        }
        var rivals=conflicts(b,v.choices,c);
        if(!rivals.isEmpty()){
            var other=rivals.get(0);
            var conflict=text("先用这份，会耽误").append(title(v,other));
            for(var e:other.cost().entrySet()){
                int shortBy=e.getValue()-c.roomAfter(b,e.getKey());
                if(shortBy>0)conflict.append(" · ").append(name(e.getKey())).append(" 差 "+shortBy);
            }
            if(rivals.size()>1)conflict.append(" 等 "+rivals.size()+" 项");
            p.sendSystemMessage(conflict.append(action("对照",ROOT+" "+other.lane().key())));
        }
    }
    private static void lock(ServerPlayer p,Lock h){
        p.sendSystemMessage(name(h.item()).append(" ×"+h.units()+" · "+h.reason().name));
    }
    static int show(ServerPlayer p,SpendProbe v,String key,int index){
        var b=v.ledger;
        if(SpendView.isResult(key))return SpendView.show(p,v,key,index);
        var top=text("归来取舍 · 主背包含旧料").withStyle(ChatFormatting.GOLD)
            .append(action(key.isEmpty()?"重查":"总览",ROOT)).append(action("回整理",ReturnDesk.BAG)).append(SpendView.link(p));
        p.sendSystemMessage(top);
        var tabs=Component.empty();
        for(var lane:Lane.values())tabs.append(action(lane.label,ROOT+" "+lane.key()));
        p.sendSystemMessage(tabs.append(action("留料",ROOT+" hold")).append(action("查主手",ROOT+" hand")));
        if(v.job!=null){
            var pinned=text("已记「"+v.job.title()+"」，共用目录材料先不动。");
            if(JourneyLog.enabled())pinned.append(action("核对","trip source"));
            p.sendSystemMessage(pinned);
        }
        boolean register=b.base()==Base.PENDING&&(b.stock(DARK)+b.stock(THREAD)+b.stock(FABRIC_ID)>0);
        if(key.isEmpty()){
            if(register)p.sendSystemMessage(registration(b));
            care(p,v,false);
            var first=recommend(b,v.shortlist());
            if(!v.spares.isEmpty())line(p,"背包有可穿戴的备用防具。先检查属性，暂缓制作对应铁甲。");
            if(first.isPresent())describe(p,v,first.get(),true);
            else if(b.hasPair())line(p,"进度记下后重查，或点分类比较剩下的材料。");
            else line(p,"先留现货。点「留料」看原因，或回整理查基础加工。");
            return 1;
        }
        if(key.equals("hold")){
            if(register)p.sendSystemMessage(registration(b));
            int pages=Math.max(1,(b.locks().size()+7)/8);
            if(index>pages)return fail(p,"留料有变化，请重查。");
            p.sendSystemMessage(text("建议预留 · 不锁库存").append(nav(key,index,pages)));
            b.locks().stream().skip((index-1)*8L).limit(8).forEach(h->lock(p,h));
            if(b.locks().isEmpty())line(p,"普通材料暂无额外预留。收藏品、品质和特殊数据物品另存。");
            return 1;
        }
        boolean hand=key.equals("hand");
        if(hand&&p.getMainHandItem().isEmpty())return fail(p,"先把要比较的材料拿在主手。");
        String id=hand?SilentParts.key(p.getMainHandItem()):"";
        if(hand){
            if(!HaulPlan.unit(id).equals(HaulBag.key(p.getMainHandItem()))||HaulPlan.treasure(id))
                return fail(p,"只比较普通材料，收藏品、装备或特殊数据请单独核对。");
            p.sendSystemMessage(name(id).append(" · 普通 "+b.stock(id)+" · 可用 "+b.left(id)));
            b.locks().stream().filter(h->h.item().equals(id)).forEach(h->lock(p,h));
        }
        if(key.equals("care"))care(p,v,true);
        if(key.equals("gear")&&!v.spares.isEmpty())
            line(p,"背包已有可试穿的备用防具，暂缓制作对应铁甲。");
        if(register&&(key.equals("study")||hand&&Set.of(DARK,FABRIC_ID,THREAD).contains(id)))p.sendSystemMessage(registration(b));
        var rows=v.choices.stream().filter(c->hand?c.cost().containsKey(id):c.lane().key().equals(key)).toList();
        int pages=Math.max(1,(rows.size()+PAGE-1)/PAGE);
        if(index>pages)return fail(p,"材料或候选已变化，请重查。");
        if(rows.isEmpty()){
            if(!key.equals("care"))line(p,"没有可核实的备选，先留着。");
            return 1;
        }
        p.sendSystemMessage(text("每项单独试算一次，余量不能相加。").append(nav(key,index,pages)));
        rows.stream().skip((index-1L)*PAGE).limit(PAGE).forEach(c->describe(p,v,c,false));
        return 1;
    }
}
