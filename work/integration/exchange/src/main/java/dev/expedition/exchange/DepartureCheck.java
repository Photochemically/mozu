package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.JourneyBook.Stock;
import static dev.expedition.exchange.Departure.SupplyState;

/** A last look at what is actually carried. No recipe projections or unfulfilled promises. */
record DepartureCheck(Stock missing,List<String> tools,String air,boolean uncertain) {
    DepartureCheck {tools=List.copyOf(tools);}
    boolean ready(){return missing.empty() && tools.isEmpty() && air.isEmpty() && !uncertain;}

    static DepartureCheck inspect(PackingPlan plan,DepartureBag bag){
        var mode=plan.mode();
        var standard=bag.gear.adjust(mode,JourneyLog.target(mode,plan.extended()));
        return assess(plan,standard,JourneyLog.stock(bag,mode),CrewPersonal.Kit.read(bag),
            PackingPlan.HAND_LIGHTS.stream().anyMatch(id->bag.ready(id)>0),FieldWear.available(),
            !bag.kits.isEmpty(),bag.air,bag.skipped>0);
    }

    static DepartureCheck assess(PackingPlan plan,Stock standard,Stock carried,CrewPersonal.Kit kit,
                                 boolean handLight,boolean survey,boolean worn,
                                 Departure.Breathing breathing,boolean skipped){
        var target=plan.target(standard);
        var missing=target.missing(carried);
        boolean mark=plan.mode()==Mode.PATH && survey;
        var tools=new ArrayList<String>();
        if(plan.brush() && !kit.brush())tools.add("刷子");
        if((plan.observe() || target.powders()>0 || mark) && !kit.glass())tools.add("望远镜");
        if(plan.observe() && !kit.book())tools.add("普通书或书与笔");
        if(plan.handLight() && !handLight)tools.add("手灯（火把或灯笼）");
        if(mark && !kit.compass())tools.add("普通指南针");
        if(mark && !worn)tools.add("记回程需穿戴任一观测组合");
        String air="";
        if(plan.mode()==Mode.DIVE){
            if(breathing==null)air="供气待核";
            else if(breathing.state()!=SupplyState.CONNECTED)air=breathing.advice();
            else if(breathing.worn().uncertain()>0)air="部分穿戴气源待核";
        }
        return new DepartureCheck(missing,tools,air,skipped || plan.uncertain());
    }

    String summary(Mode mode){
        var parts=new StringJoiner(" · ");
        if(!air.isEmpty())parts.add(air);
        if(!tools.isEmpty())parts.add(String.join("、",tools));
        if(missing.lights()>0)parts.add((mode==Mode.DIVE?"水下照明 ":"照明 ")+missing.lights());
        if(missing.meals()>0)parts.add(FieldRation.valueOf(mode.name()).label+"行粮或药水 "+missing.meals());
        if(missing.powders()>0)parts.add("显迹粉 "+missing.powders());
        if(uncertain)parts.add("部分记录或物品待核");
        return parts.toString();
    }
}
