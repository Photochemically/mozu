package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.Catalog.require;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.JourneyBook.*;

/** Actual receipts, consumption and capability changes are independent of the next shopping list. */
final class JourneyBalance {
    private JourneyBalance(){}
    record Ability(boolean single,boolean breathing){
        int bits(){return (single?1:0)|(breathing?2:0);}
        static Ability read(int bits){
            require((bits & ~3)==0,"Invalid journey abilities");
            return new Ability((bits&1)!=0,(bits&2)!=0);
        }
        static Ability of(Mode mode,DepartureBag bag){
            return bag.skipped>0?null:new Ability(bag.gear.single(mode),mode==Mode.DIVE && bag.gear.supplied());
        }
        String change(Ability now,boolean powder){
            if(now==null)return "";
            var diff=new StringJoiner(" · ");
            if(breathing!=now.breathing)diff.add(now.breathing?"水肺备用量可减一":"水肺备用量恢复原数");
            if(powder && single!=now.single)diff.add(now.single?"可单点观测":"单点观测条件已变");
            return diff.toString();
        }
    }

    // These are signed residuals, never an estimate of loot or consumption. Lamps have only a use statistic.
    record Flows(int foodIn,int powderIn,int otherFood,int otherPowder,int otherIn,boolean reliable){
        String report(){
            var text=new StringJoiner(" · ");
            if(foodIn+powderIn+otherIn>0){
                var moved=new StringJoiner("、");
                if(foodIn>0)moved.add("行粮 "+foodIn);
                if(powderIn>0)moved.add("粉 "+powderIn);
                if(otherIn>0)moved.add("其他 "+otherIn);
                text.add("自动补入 "+moved+"（净变化已扣）");
            }
            if(reliable && (otherFood!=0 || otherPowder!=0)){
                var rest=new StringJoiner("、");
                if(otherFood!=0)rest.add("行粮或药水 "+signed(otherFood));
                if(otherPowder!=0)rest.add("粉 "+signed(otherPowder));
                text.add("扣除已记消耗与自动补入后另有 "+rest+"，可能含取放或交换");
            }
            return text.toString();
        }
        private static String signed(int n){return (n>0?"+":"")+n;}
    }
    static Flows flows(JourneyBook trip){
        var before=trip.start();
        var after=Objects.requireNonNull(trip.end());
        var from=before.carried();
        var to=after.carried();
        int food=trip.refilled().getOrDefault(FieldRation.valueOf(trip.mode().name()).item,0);
        int powder=trip.refilled().getOrDefault(FieldFind.valueOf(trip.mode().name()).item,0);
        int other=trip.refilled().values().stream().mapToInt(Integer::intValue).sum()-food-powder;
        boolean ok=before.skipped()+after.skipped()==0 && before.deaths()==after.deaths()
            && Math.max(food,powder)<MAX_USE && trip.mealsUsed()<MAX_USE && trip.potionsUsed()<MAX_USE && trip.powdersUsed()<MAX_USE;
        return new Flows(food,powder,to.meals()-from.meals()+trip.spent(Use.MEAL)-food,
            to.powders()-from.powders()+trip.spent(Use.POWDER)-powder,other,ok);
    }
    static boolean depleted(UUID key,Use use,int count,JourneyBook live,Stock stock,boolean verified){
        if(!verified || live==null || live.end()!=null || !live.key().equals(key) || live.notified(use)
            || count<=0 || live.spent(use)!=count)return false;
        return use==Use.POWDER?stock.powders()==0:stock.meals()==0;
    }

    // Suggest checking spares before buying an extra unit. They never count as equipped or as finished stock.
    record Spares(boolean survey,boolean air){
        static boolean reconnect(Departure.Breathing air,boolean reliableHead,boolean spareHelmet){
            if(air==null || !air.supported() || air.worn().uncertain()!=0)return false;
            // Only a single verified portable tank can be evaluated as a replacement. Never add its air to worn air.
            boolean spareTank=air.spare().tanks()==1 && TripGear.half(air.spare());
            if(!air.helmet() || !reliableHead)return spareHelmet && (TripGear.half(air.worn()) || spareTank);
            return spareTank;
        }
        static Spares inspect(DepartureBag bag,Mode mode){
            return new Spares(bag.surveyInBag(mode),mode==Mode.DIVE &&
                reconnect(bag.air,bag.gear.reliableHead(),bag.reliableSpare));
        }
    }
    record Bill(Stock missing,Stock gap,Stock quick){
        boolean prepare(){return !missing.equals(gap);}
        String pause(){
            var held=gap.missing(quick);
            var message=new StringJoiner("、");
            if(held.meals()>0)message.add("水肺一份");
            if(held.powders()>0)message.add("粉一份");
            return message.length()==0?"":"快补暂缓"+message+"，先核对包内装备";
        }
    }
    static Bill plan(JourneyBook trip,DepartureBag bag,ResupplyPlan supply){
        require(trip.mode()==supply.mode(),"Mismatched route");
        return bill(trip.start().ability(),Ability.of(trip.mode(),bag),Spares.inspect(bag,trip.mode()),
            supply.target(),supply.ready(),supply.make());
    }
    static Bill bill(Ability start,Ability now,Spares spares,Stock target,Stock carried,Stock make){
        var missing=target.missing(carried);
        var gap=missing.missing(make);
        boolean known=start!=null && now!=null;
        boolean air=known && start.breathing && !now.breathing && spares.air && target.meals()>1;
        boolean lens=known && start.single && !now.single && spares.survey && target.powders()>1;
        // Never postpone the final safety unit or subtract an equipment saving twice.
        var base=new Stock(target.lights(),target.meals()-(air?1:0),target.powders()-(lens?1:0));
        return new Bill(missing,gap,base.missing(carried).missing(make));
    }
}