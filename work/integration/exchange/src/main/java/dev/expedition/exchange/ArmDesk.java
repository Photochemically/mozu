package dev.expedition.exchange;

import java.util.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import static dev.expedition.exchange.PrecisionPlan.*;
import static dev.expedition.exchange.PrecisionRecipes.*;
import static dev.expedition.exchange.Exchange.action;

/** One arm in addition to the requested project. Price the arm and wheels against the same inputs. */
final class ArmDesk {
    private ArmDesk(){}
    private static final Catalog.Order MASTER=new Catalog.Order("machinist",5,5,
        new Catalog.Bundle(ForgePlan.MECHANISM,1),new Catalog.Bundle(ARM,1),2,15);
    static int show(ServerPlayer p,int need,List<ItemStack> bag){
        boolean master=Exchange.catalog().orders().contains(MASTER);
        var plate=PrecisionRecipes.arm(p.level());
        if(!master && plate==null)return Exchange.fail(p,"当前没有可核对的动力臂配方或委托。");
        int brass=0,casing=0,alloy=0,emerald=0;
        for(var s:bag){
            if(!WorkshopPrices.plain(s) || s.getCount()>s.getMaxStackSize())continue;
            if(plate!=null && plate.test(s))brass+=s.getCount();
            else switch(CareerOrders.id(s)){
                case CASING->casing+=s.getCount();
                case WheelOrder.ALLOY->alloy+=s.getCount();
                case Catalog.CURRENCY->emerald+=s.getCount();
            }
        }
        p.sendSystemMessage(Component.literal("加做一台动力臂 · 需 1 个精密构件，计入本组后还缺 "+need+" 个。"));
        if(plate!=null)p.sendSystemMessage(Component.literal("自产另备黄铜板 "+brass+"/3，黄铜机壳 "+casing+
            "/1，安山合金 "+alloy+"/1（有/需）。"));
        int plateFee=0;
        if(plate!=null && (brass<3 || casing<1))
            plateFee=FactoryDesk.metal(p,bag,"自产板材与机壳",Map.of(FactoryPlan.plate("brass"),3,CASING,1));
        if(master)p.sendSystemMessage(Component.literal("大师代工另备绿宝石 "+emerald+"/"+MASTER.emeralds()+
            "（原价），省去板、机壳与一份合金。").append(action("看委托","orders machinist")));
        if(need==0)return 1;
        if(need>MAX_TARGET)return Exchange.fail(p,"装配缺口过大，请分批查看。");
        var line=PrecisionRecipes.read(p.level());
        if(line==null || line.boards()==null)return Exchange.fail(p,"当前无法核对缺件的装配路线。");
        var stock=PrecisionRecipes.count(line,bag);
        if(stock==null)return Exchange.fail(p,"材料标签重叠，无法合算。");
        var run=estimate(need,line.odds().success());
        if(run==null)return Exchange.fail(p,"当前产率过低，请分批查看。");
        int supply=Exchange.catalog().orders().contains(WheelOrder.LOT)?WheelOrder.LOT.uses():0;
        var batch=budget(stock,run,line.odds().success(),supply,WheelOrder.LOT.emeralds());
        p.sendSystemMessage(Component.literal("含装配 · 按九成把握备 "+run.blanks()+" 块金板、"+run.wheels()+
            " 粒铁。另缺金板 "+batch.platesMissing()+"、铁粒 "+batch.nuggetsMissing()+"。"));
        if(batch.platesMissing()>0)FactoryDesk.metal(p,bag,"装配补金板",Map.of(FactoryPlan.plate("gold"),run.blanks()));
        for(var path:batch.routes()){
            var b=path.bill();
            var text=Component.literal((b.lots()==0?"自制齿轮":"买 "+b.lots()+" 单齿轮")+" · 木板 "+b.wood()+
                (b.missWood()>0?"（缺 "+b.missWood()+"）":""));
            if(plate!=null)text.append("\n  自制动力臂 · "+pay(stock,b,false));
            if(plateFee>0){
                int total=FactorySupply.combinedFee(b.emeralds(),plateFee);
                text.append("（若另委托压板，共 "+total+" 绿宝石"+(total>emerald?"，缺 "+(total-emerald):"")+"）");
            }
            if(master)text.append("\n  委托动力臂 · "+pay(stock,b,true));
            p.sendSystemMessage(text);
        }
        return 1;
    }
    private static String pay(Stock s,Bill b,boolean master){
        var due=finish(s,b,master,MASTER.emeralds());
        return "合金 "+due.alloy()+"，绿宝石 "+due.emeralds()+
            (due.missAlloy()>0?" · 缺合金 "+due.missAlloy():"")+
            (due.missEmeralds()>0?" · 缺绿宝石 "+due.missEmeralds():"");
    }
}
