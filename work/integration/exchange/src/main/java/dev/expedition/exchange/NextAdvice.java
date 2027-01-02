package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.JourneyBook.Stock;

/** Pure display priorities. A projection, an open request and a parcel are never carried goods. */
record NextAdvice(Step step,String text) {
    enum Step { VERIFY, OPEN, AIR, REVIEW, READY, TOOL, MAKE, GEAR, SUPPLY, WAIT, PACK }

    record Delivery(JourneyBalance.Bill bill,ReturnOrder order) {
        Stock due(){return order==null?ReturnOrder.NONE:order.claim(bill.quick());}
        Stock extra(){return order==null?bill.quick():order.extra(bill.quick());}
        Stock deferred(){return order==null?ReturnOrder.NONE:order.left().missing(due());}
        boolean linked(){return order!=null || !bill.pause().isEmpty();}
        String summary(){
            var rows=new StringJoiner(" · ");
            if(order!=null && !order.received().empty())rows.add("本单已领 "+ResupplyPlan.list(order.received()));
            if(!due().empty())rows.add("待收 "+ResupplyPlan.list(due()));
            if(!deferred().empty())rows.add("暂不用领 "+ResupplyPlan.list(deferred()));
            if(!extra().empty())rows.add("另缺 "+ResupplyPlan.list(extra()));
            if(!bill.pause().isEmpty())rows.add(bill.pause());
            return rows.toString();
        }
    }

    static NextAdvice pack(DepartureCheck check,boolean unverified,boolean pending,
                           List<PackingTool.Bill> tools,Stock output,Delivery incoming){
        if(unverified || check.uncertain())return new NextAdvice(Step.VERIFY,"先核对未识别的随身物品或记录");
        if(pending)return new NextAdvice(Step.OPEN,"已有开箱申请，按原提示开箱或先取消");
        if(!check.air().isEmpty())return new NextAdvice(Step.AIR,check.air());
        if(check.ready()){
            if(incoming.order()!=null)return new NextAdvice(Step.REVIEW,"行装已齐，余单仍在跟踪，可核对撤单");
            return new NextAdvice(Step.READY,"建议用品已带齐");
        }
        for(var bill:tools)if(bill.state()==PackingTool.State.READY)
            return new NextAdvice(Step.TOOL,"随身材料可制作"+bill.tool().title);
        var make=ResupplyIntent.min(check.missing(),output);
        if(!make.empty())return new NextAdvice(Step.MAKE,"先加工 · "+(make.lights()==0 && make.meals()>0?"行粮 "+make.meals():first(make)));
        if(!check.tools().isEmpty())return new NextAdvice(Step.PACK,"先备 · "+check.tools().get(0));
        if(!incoming.bill().pause().isEmpty())return new NextAdvice(Step.GEAR,incoming.bill().pause());
        if(!incoming.extra().empty())return new NextAdvice(Step.SUPPLY,"先补 "+first(incoming.extra()));
        if(!incoming.due().empty())return new NextAdvice(Step.WAIT,"先查到货 · "+first(incoming.due()));
        return new NextAdvice(Step.VERIFY,"核对随身物品与目标");
    }

    enum StationStep { SPACE, UNPACK, TAKE, PACK, PROCESS, TOP_UP, COLLECT, WAIT, REVIEW }
    record Station(StationStep step,StationPlan.Row row,int amount){}
    // Keep allocation and processing in task order. Never traverse a forecast for usable stock.
    static Station station(List<StationPlan.Row> rows,boolean parcels,int slots,int hand){
        if(parcels)return slots>0?new Station(StationStep.SPACE,null,slots):new Station(StationStep.UNPACK,null,0);
        for(var row:rows){
            if(row.firstPiece!=null && row.held.containsKey(row.firstPiece))
                return new Station(StationStep.TAKE,row,1);
            if(!row.packing.make().empty())return new Station(StationStep.PACK,row,0);
            if(!row.work.isEmpty())return new Station(StationStep.PROCESS,row,0);
        }
        if(hand>0)return new Station(StationStep.TOP_UP,null,hand);
        for(var row:rows)if(!row.missing.isEmpty())return new Station(StationStep.COLLECT,row,0);
        for(var row:rows)if(!row.waiting.empty())return new Station(StationStep.WAIT,row,0);
        return new Station(StationStep.REVIEW,null,0);
    }

    enum Workshop { LOCAL, SMELT, BARREL, SEARCH, DETAIL }
    static Workshop workshop(WorkOrder.Action step,SourceBill bill,boolean barrel){
        if(step!=null && (step.held() || step.gap().isEmpty()))return Workshop.LOCAL;
        if(!bill.smelt().isEmpty())return Workshop.SMELT;
        if(barrel && !bill.eligible().isEmpty())return Workshop.BARREL;
        return bill.missing().isEmpty()?Workshop.DETAIL:Workshop.SEARCH;
    }

    static String first(Stock s){
        if(s.lights()>0)return "照明 "+s.lights();
        if(s.meals()>0)return "行粮或药水 "+s.meals();
        return "显迹粉 "+s.powders();
    }

    static String check(DepartureCheck check){
        if(!check.air().isEmpty())return check.air();
        if(check.uncertain())return "部分物品或记录待核";
        if(!check.tools().isEmpty())return "先备 · "+check.tools().get(0);
        return check.missing().empty()?"已带齐建议用品":"先补 "+first(check.missing());
    }
}
