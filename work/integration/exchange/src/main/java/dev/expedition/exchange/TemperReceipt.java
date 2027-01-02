package dev.expedition.exchange;

import java.util.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import static dev.expedition.exchange.GearOutcome.Experience;

/** A voluntary one-step comparison inside gear mark. Never infer a transaction from an item type. */
final class TemperReceipt {
    private TemperReceipt(){}
    record Expected(String material,Tempering.Quote quote,int initial,CompoundTag output,int fee){
        Expected{
            if(output==null||output.sizeInBytes()>GearCheck.MAX_BYTES||initial<0)throw new IllegalArgumentException();
            output=output.copy();
        }
        boolean matches(CompoundTag after){
            return after!=null&&after.sizeInBytes()<=GearCheck.MAX_BYTES&&output.equals(after);
        }
    }
    record Note(long since,String item,Experience before,List<Expected> choices){
        Note{choices=List.copyOf(choices);}
        Expected match(long time,String key,CompoundTag after){
            if(!key.equals(item)||time<since||time-since>=GearOutcome.WINDOW)return null;
            Expected found=null;
            for(var c:choices)if(c.matches(after)){
                if(found!=null)return null;
                found=c;
            }
            return found;
        }
    }
    record Check(int used,int left,Integer charged,boolean consistent){}
    static Check compare(Expected plan,Experience before,Experience after,int remaining){
        int used=plan.initial-remaining;
        Integer spent=before.comparable(after)?before.value()-after.value():null;
        return new Check(used,remaining,spent,used==plan.quote.units()&&spent!=null&&spent>0&&spent==plan.fee);
    }
    static Note capture(ServerPlayer p,ItemStack hand){
        if(!JourneyDesk.clearHands(p)||p.isSpectator()||hand.getCount()!=1||!RepairWatch.safe(hand))return null;
        try{
            var key=CareerOrders.id(hand);
            var rules=Exchange.loaded.tempering().targets().get(key);
            if(rules==null)return null;
            var xp=GearReceipt.experience(p);
            var list=new ArrayList<Expected>();
            for(var rule:rules){
                var result=ArmorBench.plan(hand.copy(),rule,0);
                var quote=result.quote();
                if(quote==null)continue;
                int fee=xp.points()?ServiceAnvil.points(quote.cost()):quote.cost();
                list.add(new Expected(rule.material(),quote,StudyUseProbe.count(p,rule.material(),true),
                        result.output().getTag(),fee));
            }
            return list.isEmpty()?null:new Note(p.server.overworld().getGameTime(),key,xp,list);
        }catch(RuntimeException|LinkageError uncertain){return null;}
    }
    static void report(ServerPlayer p,Note note,ItemStack hand){
        if(note==null||!JourneyDesk.clearHands(p)||hand.getCount()!=1||p.isSpectator())return;
        try{
            var plan=note.match(p.server.overworld().getGameTime(),CareerOrders.id(hand),hand.getTag());
            if(plan==null)return;
            var check=compare(plan,note.before,GearReceipt.experience(p),StudyUseProbe.count(p,plan.material,true));
            var row=Component.literal("强化预览与当前数据相符 · ").append(ArmorBench.label(plan.quote.mark()))
                    .append(" · ").append(MidDesk.name(plan.material))
                    .append(" "+plan.initial+" → "+check.left+"（预计用 "+plan.quote.units()+"）");
            if(check.charged!=null)row.append(" · 经验净减 "+check.charged+"/"+plan.fee+(note.before.points()?" 点":" 级"));
            else row.append(" · 经验未核验");
            row.append(check.consistent?" · 净变化与报价相符":" · 费用待核");
            if(MasterDesk.available(p))row.append(StudyUseDesk.link());
            if(Exchange.loaded.departure().enabled()){
                var mode=TripGear.route(plan.quote.mark().enchantment());
                if(TripGear.LAST.equals(plan.quote.mark().enchantment()))row.append(DepartureDesk.link(null));
                else row.append(Exchange.action("穿上再查"+mode.title,TripCrew.key(mode,false)+" gear"));
            }
            p.sendSystemMessage(MidDesk.hover(row,Component.literal("仅比较十分钟内同种防具与普通材料、经验的净变化。换件、转存和途中获得经验都会影响对照，无法确认物品身份或单次扣费。")));
        }catch(RuntimeException|LinkageError ignored){
            p.sendSystemMessage(Component.literal("强化费用无法核对，保留原有装备对照。"));
        }
    }
}
