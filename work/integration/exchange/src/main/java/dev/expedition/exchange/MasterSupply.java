package dev.expedition.exchange;

import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import static dev.expedition.exchange.Exchange.action;

/** The forge quote already excludes the materials assigned to the eye and shelf. */
final class MasterSupply {
    private MasterSupply(){}
    static void destinations(ServerPlayer p,Set<String> missing){
        var lines=SupplyChoice.destinations(missing);
        if(lines.isEmpty())return;
        for(int i=0;i<Math.min(3,lines.size());i++)p.sendSystemMessage(Component.literal(lines.get(i)).withStyle(ChatFormatting.AQUA));
        var hint=Component.literal("探索收获按实际带回计，未折抵库存。").withStyle(ChatFormatting.GRAY);
        if(Exchange.loaded.departure().enabled())hint.append(action("出发清单","trip"));
        p.sendSystemMessage(hint);
    }
    static void compare(ServerPlayer p,SupplyJob base,ForgePlan.Plan plan,ForgeSupply.Allocation allocation,
                        List<ItemStack> other,WorkshopQuote.Offer live){
        String path=base.path();
        var prep=allocation.estimate();
        var missing=new LinkedHashMap<>(SupplyChoice.shortages(prep));
        if(live==null)MasterReturn.show(p,allocation.used(),Map.of());
        missing.remove(ForgePlan.MECHANISM);
        var row=Component.literal("加工 "+prep.batches().size()+" 道 · 余缺（构件另计）");
        if(missing.isEmpty())row.append("无");
        else row.append(MidDesk.bill(missing));
        p.sendSystemMessage(row.append(action("工序",path+" supply")));
        if(plan.mechanisms()>0)assembly(p,path,plan.mechanisms(),prep,other,live);
        else p.sendSystemMessage(Component.literal("已留足本组合所需精密构件，无需再购齿轮。"));
        destinations(p,missing.keySet());
        if(MasterDesk.available(p)){
            MasterDesk.overlap(p,SupplyChoice.planned(prep));
            p.sendSystemMessage(Component.literal("先留本套用料，再选研习").append(StudyView.branches(p,base)));
        }
    }
    private static MutableComponent describe(String label,PrecisionPlan.Route route){
        var b=route.bill();
        var line=Component.literal(label+" · 合金 "+b.alloy()+" · 木板 "+b.wood()+" · 绿宝石 "+b.emeralds()
                +" · 可开 "+route.canStart()+" 次，达标约 "+PrecisionDesk.percent(route.chance()));
        if(!b.funded())line.append(Component.literal(" · 缺合金 "+b.missAlloy()+"、木板 "+b.missWood()
                +"、绿宝石 "+b.missEmeralds()).withStyle(ChatFormatting.YELLOW));
        return line;
    }
    private static void assembly(ServerPlayer p,String path,int amount,ForgeSupply.Estimate prep,List<ItemStack> other,WorkshopQuote.Offer live){
        var line=PrecisionRecipes.read(p.level());
        if(line==null || line.boards()==null){
            p.sendSystemMessage(Component.literal("装配或齿轮配方有变动，另备 "+amount+" 个精密构件。"));
            return;
        }
        // Do not let a changed input tag reuse even one item from an earlier process.
        var reserved=new HashMap<String,Integer>();
        prep.raw().forEach((key,r)->reserved.put(key,r.required()));
        var free=new ArrayList<ItemStack>();
        for(var s:other){
            if(!WorkshopPrices.plain(s) || s.getCount()>s.getMaxStackSize())continue;
            String id=CareerOrders.id(s);
            int n=Math.min(s.getCount(),reserved.getOrDefault(id,0));
            if(n>0)reserved.put(id,reserved.get(id)-n);
            if(n<s.getCount())free.add(s.copyWithCount(s.getCount()-n));
        }
        var stock=PrecisionRecipes.count(line,free);
        boolean listed=Exchange.catalog().orders().contains(WheelOrder.LOT);
        var terms=live!=null?live:listed?new WorkshopQuote.Offer(WheelOrder.LOT.emeralds(),WheelOrder.LOT.uses()):null;
        var result=stock==null?null:SupplyChoice.choose(amount,line.odds().success(),stock,terms);
        if(result==null){
            p.sendSystemMessage(Component.literal("材料重叠或超过可算范围，另备精密构件 "+amount+" 件。"));
            return;
        }
        var b=result.budget();
        p.sendSystemMessage(Component.literal("补 "+amount+" 件 · 按 "+result.run().blanks()+" 次完整装配备料，达标约 "
                +PrecisionDesk.percent(result.run().probability())+"，另缺金板 "+b.platesMissing()+"、铁粒 "+b.nuggetsMissing())
                .append(action("加工细目",path+" assembly")));
        for(var option:b.routes()){
            int orders=option.bill().lots();
            String label=orders==0?"自产":(live==null?"目录估算":"本店实价")+" · 买 "+orders+" 单小齿轮";
            p.sendSystemMessage(describe(label,option));
        }
        var advice=Component.literal(result.improves()?"建议买 "+result.best().bill().lots()+" 单小齿轮，余量自制。":"先按自产准备，暂不必下单。");
        if(result.improves() && result.best().bill().emeralds()==stock.emeralds() && MasterDesk.pearlPending(p))
            advice.append(" 这会花光绿宝石，若做").append(MidDesk.name(MasterGoods.PEARL)).append("需另留 1 颗。");
        if(terms!=null && b.routes().size()>1 && live==null){
            advice.append(" 目录按原价满库存估算。");
            if(WorkshopQuote.enabled())advice.append(action("带单问价",path+" ask"));
            advice.append(action("查机械师","orders machinist"));
        }
        p.sendSystemMessage(advice);
    }
}
