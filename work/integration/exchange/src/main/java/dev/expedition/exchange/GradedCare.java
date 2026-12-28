package dev.expedition.exchange;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import static dev.expedition.exchange.Weaves.Quality;

/** The original anvil remains the only debit point. One repair never transfers grade to the equipment. */
final class GradedCare {
    private GradedCare() {}

    static String finish(String target) {
        return switch(target) {
            case "immersiveengineering:armor_steel_helmet","immersiveengineering:armor_steel_chestplate",
                 "immersiveengineering:armor_steel_leggings","immersiveengineering:armor_steel_boots" ->
                    "silentgear:crimson_steel_dust";
            case "immersiveengineering:armor_faraday_helmet","immersiveengineering:armor_faraday_chestplate",
                 "immersiveengineering:armor_faraday_leggings","immersiveengineering:armor_faraday_boots" ->
                    "silentgear:azure_electrum_dust";
            case "create:copper_diving_helmet","create:copper_diving_boots" -> "create:sturdy_sheet";
            case "create:netherite_diving_helmet","create:netherite_diving_boots" -> "silentgear:tyrian_steel_dust";
            default -> "";
        };
    }

    static Maintenance.Rule match(Catalog catalog,Maintenance.Rule base,String target,String item,Quality grade) {
        if(base==null || grade==null)return null;
        if(grade==Quality.NONE)return base.material().equals(item)?base:null;
        if(item.isEmpty() || !item.equals(finish(target)) || GradedMarket.buyer(catalog,item,Quality.C).isEmpty())return null;
        int factor=100+15*grade.points;
        return new Maintenance.Rule(item,Math.min(60,base.percent()*factor/100),
            base.cap()*factor/100,base.levels(),base.limit());
    }

    record Coverage(int valid,int expected) {}
    static Coverage coverage(Catalog catalog,Maintenance service) {
        int expected=0,valid=0;
        for(var target:service.targets().keySet()){
            var name=finish(target);
            if(name.isEmpty() || GradedMarket.buyer(catalog,name,Quality.C).isEmpty())continue;
            expected++;
            var gear=Exchange.stack(new Catalog.Bundle(target,1));
            var part=Exchange.stack(new Catalog.Bundle(name,1,Quality.C));
            if(!gear.isEmpty() && gear.isDamageableItem() && !part.isEmpty()
                    && !gear.getItem().isValidRepairItem(gear,part))valid++;
        }
        return new Coverage(valid,expected);
    }

    // Before adding a recommendation, compare whole visits, not just an unclipped per-unit rate.
    static String difference(WorkshopCare.Total normal,WorkshopCare.Total improved) {
        if(normal==null || improved==null)return "";
        int units=normal.units()-improved.units(),visits=normal.visits()-improved.visits();
        if(units==0 && visits==0)return "这次修满不省份数，建议保留分级品。";
        return "同一缺口修满可少用 "+units+" 份、少上砧 "+visits+" 次。";
    }
    // Apotheosis charges points per visit. Converting the sum of level gates overstates a long repair.
    static long points(WorkshopCare.Total bill,java.util.function.IntUnaryOperator convert) {
        if(bill==null || bill.visits()<1)return -1;
        try {
            int last=convert.applyAsInt(bill.lastCost());
            if(last<=0)return -1;
            if(bill.visits()==1)return last;
            int first=convert.applyAsInt(bill.firstCost());
            return first<=0?-1:(long)(bill.visits()-1)*first+last;
        } catch(RuntimeException | LinkageError unavailable) { return -1; }
    }
    static String fees(WorkshopCare.Total normal,WorkshopCare.Total improved,boolean creative,boolean apoth,
                       java.util.function.IntUnaryOperator convert) {
        if(creative || normal==null || improved==null)return "";
        long before=apoth?points(normal,convert):normal.levels();
        long after=apoth?points(improved,convert):improved.levels();
        if(before<0 || after<0)return "修满总经验暂不可估算。";
        return "按每次放满所需份数估算，普通 "+before+" → 分级 "+after+(apoth?" 点经验。":" 级。");
    }

    static void preview(ServerPlayer p,ItemStack gear,Maintenance.Rule base,int prior) {
        String target=CareerOrders.id(gear),id=finish(target);
        var catalog=Exchange.catalog();
        if(id.isEmpty() || GradedMarket.buyer(catalog,id,Quality.C).isEmpty())return;
        var hand=p.getOffhandItem();
        if(!id.equals(CareerOrders.id(hand))) {
            var sample=Exchange.stack(new Catalog.Bundle(id,1));
            if(!sample.isEmpty())p.sendSystemMessage(Component.literal("副手放分级").append(sample.getItem().getDescription())
                .append(" 可比较工业维护成本。"));
            return;
        }
        var material=hand.copy();
        var grade=GradedMarket.quality(material.getTag());
        var rule=match(catalog,base,target,id,grade);
        if(grade==null || grade==Quality.NONE || rule==null || material.getCount()>material.getMaxStackSize()
                || gear.getItem().isValidRepairItem(gear,material)) {
            p.sendSystemMessage(Component.literal("副手需仅含原生品质标记的适配分级品。"));
            return;
        }
        int max=gear.getMaxDamage(),damage=gear.getDamageValue();
        var quote=rule.quote(max,damage,material.getCount(),prior);
        var all=WorkshopCare.restore(rule,max,damage,prior);
        if(quote==null || all==null)return;
        p.sendSystemMessage(Component.literal("副手 · ").append(material.getItem().getDescription())
                .append(grade.suffix()+" ×"+quote.units()+" 可恢复 "+quote.restored()+" 点 · "+ServiceAnvil.fee(p,quote.cost())));
        var normal=WorkshopCare.restore(base,max,damage,prior);
        p.sendSystemMessage(Component.literal("全用该档修满需 "+all.units()+" 份、上砧 "+all.visits()+" 次。"
            +difference(normal,all)));
        if(normal!=null && normal.units()!=all.units()) {
            var total=fees(normal,all,p.getAbilities().instabuild,net.minecraftforge.fml.ModList.get().isLoaded("apotheosis"),
                ServiceAnvil::points);
            if(!total.isEmpty())p.sendSystemMessage(Component.literal(total));
        }
        var buyer=GradedMarket.buyer(catalog,id,grade);
        buyer.ifPresent(d->p.sendSystemMessage(Component.literal("另可留给五级").append(Exchange.profession(d.job()))
            .append("，每 "+d.goods().count()+" 份另加纸张可换 "+d.emeralds()+" 颗绿宝石。")));
    }
}
