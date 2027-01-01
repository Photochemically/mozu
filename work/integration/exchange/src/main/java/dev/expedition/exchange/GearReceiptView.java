package dev.expedition.exchange;

import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import static dev.expedition.exchange.GearOutcome.*;
import static dev.expedition.exchange.GearReceipt.*;
import static dev.expedition.exchange.Exchange.action;

/** Result, destination, net inventory changes and observations are independent evidence. */
final class GearReceiptView {
    private GearReceiptView(){}
    private static void say(ServerPlayer p,String text,boolean caution){
        p.sendSystemMessage(Component.literal(text).withStyle(caution?ChatFormatting.GOLD:ChatFormatting.GRAY));
    }
    static String durability(Goal goal,Piece now){
        if(goal.start().max()==0)return "";
        return " · 记下时 "+goal.start().left()+"，预计 "+goal.expected()+"，当前 "+now.left()+"/"+now.max();
    }
    static String prior(Piece start,Piece now){
        return start.prior()==now.prior()?"":" · 铁砧既有费用 "+start.prior()+" → "+now.prior();
    }
    private static String position(int i){
        return (i==LoadoutFrame.OFFHAND?"副手":new LoadoutFrame.Pick(i,EquipmentSlot.MAINHAND).position())+" #"+(i+1);
    }
    private static void positions(ServerPlayer p,Note note,LoadoutFrame<ItemStack> frame,boolean details){
        for(var entry:note.displaced().entrySet()){
            int i=entry.getKey();
            var want=entry.getValue();
            var found=read(frame.source(i));
            if(want.sameBase(found)){
                String extra=want.left()==found.left()?"":" · 耐久 "+want.left()+" → "+found.left();
                extra+=prior(want,found);
                say(p,position(i)+" · "+(want.vacant()?"已留空":"旧件核对项相符")+extra,!extra.isEmpty());
            }else if(want.vacant())say(p,position(i)+" · 预计留空，当前有物品。",true);
            else{
                int match=locate(want,i,k->{
                    var stack=frame.source(k);
                    try{return !stack.isEmpty() && want.item().equals(SilentParts.key(stack))?read(stack):null;}
                    catch(RuntimeException bad){return null;}
                });
                String clue=match==-2?"发现多个候选，无法区分。":match<0?"请检查穿戴与收纳位置。":
                    position(match)+(want.id()==null?" 有数据相符的候选。":" 发现相同编号和数据。");
                say(p,position(i)+" · 未在原格核到预计旧件。"+clue,true);
            }
            if(details && !want.vacant())p.sendSystemMessage(Component.literal("预计旧件 · ")
                .append(ForgeGuide.sample(want.item()).getItem().getDescription()).append(" → 当前格 ").append(LoadoutDesk.item(frame.source(i))));
        }
    }
    static String experienceLine(Experience start,Experience end,Budget budget){
        if(start.creative()!=end.creative() || start.points()!=end.points())return "经验规则或模式已变，暂不比较。";
        if(start.creative())return "创造模式免经验。";
        if(!start.comparable(end))return "经验读数待核。";
        long expected=start.points()?budget.fees().points():budget.fees().levels();
        String unit=start.points()?" 点":" 级";
        var balance=new Balance(start.value(),0,end.value());
        boolean known=budget.known() && expected>=0;
        return (start.points()?"经验条折算 · ":"经验 · ")+(known?"预计 "+expected+unit:"预计待核")+"，"+balance.change()+unit+
            (known && expected!=balance.spent()?"（与预计不同）":"");
    }
    private static void spending(ServerPlayer p,Note note,RepairShelf shelf,boolean details){
        var budget=note.budget();
        boolean uncertain=!shelf.notes.isEmpty();
        int aligned=0;
        for(var entry:budget.units().entrySet()){
            var key=entry.getKey();
            var line=Component.empty().append(RepairDesk.name(key));
            if(key.kit()){
                var sample=shelf.samples.get(key);
                boolean moved=sample==null || sample.getTag()==null || !sample.getTag().contains("Storage");
                boolean differs=!moved && !note.kits().get(key).equals(sample.getTag().get("Storage"));
                line.append(moved?" · 原格维修包已移走、用空或更换":differs?" · 包内记录有变化":" · 包内记录未变");
                p.sendSystemMessage(line.withStyle(ChatFormatting.GOLD));
                continue;
            }
            var count=new Balance(note.stock().get(key),entry.getValue(),shelf.counts.getOrDefault(key,0));
            if(count.matches() && !uncertain){
                aligned++;
                if(!details)continue;
            }
            line.append(" · 预计用 "+count.expected()+"，"+count.change()+"，余 "+count.now());
            p.sendSystemMessage(line.withStyle(count.matches() && !uncertain?ChatFormatting.GRAY:ChatFormatting.GOLD));
        }
        if(!details && aligned>0)say(p,aligned+" 种计划维修料的净变化与预计相符。",false);
        var takes=note.takes();
        if(budget.fees().visits()!=0 || takes.visits()!=0 || takes.unknown()!=0){
            String cost=note.experience().creative()?"":note.experience().points()?
                (takes.points()<0?"，点数待核":"，折合约 "+takes.points()+" 点"):"，共 "+takes.levels()+" 级";
            say(p,"铁砧 · "+(budget.known()?"预计 "+budget.fees().visits()+" 次":"预计次数待核")+
                "，匹配取件 "+takes.visits()+" 次"+(takes.visits()>0?cost:"")+
                (takes.unknown()>0?"，另有 "+takes.unknown()+" 次未归入本方案":""),
                !budget.known() || takes.visits()!=budget.fees().visits() || takes.unknown()!=0);
        }
        var end=experience(p);
        say(p,experienceLine(note.experience(),end,budget),false);
        say(p,"铁砧只匹配已列用料与耐久连续的取件。背包与经验为两次读数的净变化，含期间其他操作。",false);
    }
    static int show(LoadoutScan scan,Note note,boolean details){
        var p=scan.player;
        var frame=scan.before;
        var bill=LoadoutCost.Bill.read(p,frame,note.mix());
        var live=scan.inspect(frame);
        boolean matched=true,original=true,hasWork=false;
        var lines=new ArrayList<Component>();
        for(var slot:RepairWatch.SLOTS){
            var goal=note.goals().get(slot);
            var start=goal.start();
            var now=equipped(frame.at(slot),slot);
            var state=goal.check(now);
            boolean exact=state==State.EXACT;
            matched&=exact;
            original&=start.sameBase(now) && start.left()==now.left();
            hasWork|=goal.advances();
            String cost=prior(start,now);
            if(exact && !details && !goal.advances() && cost.isEmpty())continue;
            if(exact && start.vacant())continue;
            String text=switch(state){
                case DIFFERENT->"装备或编号不同，请核对穿戴位置";
                case CHANGED->start.changed(now)+"有变化";
                case SHORT->"耐久比预计少 "+(goal.expected()-now.left());
                case ABOVE->"耐久比预计多 "+(now.left()-goal.expected());
                case EXACT->goal.advances()?"达到预计耐久":"核对项相符";
            };
            var line=Component.literal(RepairWatch.place(slot)+" · "+text);
            if(state==State.DIFFERENT){
                line.append(" · 预计 ").append(start.vacant()?Component.literal("空位"):ForgeGuide.sample(start.item()).getItem().getDescription());
                line.append(" → 当前 ").append(LoadoutDesk.item(frame.at(slot)));
            }
            else line.append(durability(goal,now)+cost);
            lines.add(line.withStyle(exact?ChatFormatting.GRAY:ChatFormatting.GOLD));
        }
        boolean pending=hasWork && original && note.swap();
        String status=matched?(hasWork?"装备与预计维修耐久相符":"当前配装核对项相符"):
            pending?"配装核对项相符，尚未达到预计维修耐久":"配装或耐久与预计有差异";
        p.sendSystemMessage(Component.literal((note.swap()?"整件替换":"整套维修")+" · "+status)
            .withStyle(matched?ChatFormatting.AQUA:ChatFormatting.GOLD));
        if(frame.selected()!=note.selected())say(p,"当前快捷栏已变化，记录时选中第 "+(note.selected()+1)+" 格。",true);
        for(var line:lines)p.sendSystemMessage(line);
        positions(p,note,frame,details);
        if(note.partial())say(p,"当时有缺料、未完整估算或只比较了部分分法，达到预计不代表修满。",true);
        var changes=LoadoutReview.diff(pending?note.worn():note.serviced(),live,scan.rules,note.guard(),scan.guard);
        if(changes.isEmpty())say(p,"套装、专长与观测核对项符合"+(pending?"换装后、维修前":"预计")+"状态。",false);
        else{
            say(p,"预计 → 当前效果（含环境和储气变化）",true);
            for(var c:changes)say(p,c.text(),c.lost());
        }
        spending(p,note,bill.shelf(),details);
        for(var info:bill.shelf().notes)say(p,info,true);
        var cost=LoadoutCost.Summary.of(bill.plan(),note.experience().points(),p.getAbilities().instabuild,!bill.shelf().notes.isEmpty());
        p.sendSystemMessage(Component.literal("当前剩余维修 · "+cost.text()).append(action("整套备料","service set"+(note.mix()?" mix":""))));
        p.sendSystemMessage(Component.literal("无编号装备只比数据。同款同数据无法区分。").withStyle(ChatFormatting.GRAY)
            .append(action(details?"简表":"明细",CHECK+(details?"":" details"))).append(action("再查",CHECK))
            .append(action("清除","gear plan clear")).append(SpendFollow.active(p)?SpendView.link(p):Component.empty()));
        return 1;
    }
}
