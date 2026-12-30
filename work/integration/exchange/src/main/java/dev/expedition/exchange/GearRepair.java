package dev.expedition.exchange;

import java.util.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.silentchaos512.gear.api.part.PartType;
import net.silentchaos512.gear.api.stats.ItemStats;
import net.silentchaos512.gear.config.Config;
import net.silentchaos512.gear.gear.material.MaterialInstance;
import net.silentchaos512.gear.gear.part.RepairContext;
import net.silentchaos512.gear.item.RepairKitItem;
import net.silentchaos512.gear.util.GearData;
import net.silentchaos512.gear.util.GearHelper;

/** Command only. Do not assemble recipes, mutate the player's inventory or draw random numbers here. */
final class GearRepair {
    private GearRepair() {}
    private record Offer(RepairPlan.Rank rank,Component message) {}

    static int preview(ServerPlayer player,ItemStack copy) {
        if(copy.getCount()!=1 || SilentParts.size(copy.getTag())==0)
            return Exchange.fail(player,"无法读取这件装备的部件。");
        try {return Native.show(player,copy);}
        catch(RuntimeException invalid){return Exchange.fail(player,"无法安全估算这件装备的原生维修量。");}
    }
    private static String line(RepairPlan.Quote q) {
        return " ×"+q.units()+" 恢复 "+q.restored()+(q.excess()>0?"（溢出 "+q.excess()+"）":"");
    }
    private static void say(ServerPlayer p,String s){p.sendSystemMessage(Component.literal(s));}

    static void looseRoutes(List<RepairRoster.Route> routes,RepairRoster.Supply key,int damage,int stock,int limit,
                            int base,int loose,float efficiency,float smith,float grid){
        // Whole stacks are never treated as one unit. Keep smaller splits for another slot too.
        int lastAnvil=0,lastGrid=0;
        for(int n=1;n<=Math.min(39,stock);n++){
            var plan=RepairPlan.estimate(damage,n,base,loose,efficiency,smith,grid);
            var a=plan.anvil();
            if(a!=null && a.units()==n && n<=limit && a.restored()>lastAnvil){
                lastAnvil=a.restored();
                routes.add(new RepairRoster.Route(new RepairRoster.Step(RepairRoster.Method.SMITH,key,n,lastAnvil,0,
                        new WorkshopCare.Total(1,n,n,n))));
            }
            var q=plan.quick();
            if(q!=null && q.units()==n && q.restored()>lastGrid){
                lastGrid=q.restored();
                routes.add(new RepairRoster.Route(new RepairRoster.Step(RepairRoster.Method.GRID,key,n,lastGrid,0,null)));
            }
            if((lastAnvil==damage || n>=limit || base<=0) && (lastGrid==damage || n>=8 || loose<=0))break;
        }
    }

    // A roster uses one anvil offering or one grid per Silent Gear item. Never project a
    // second craft from a guessed post-repair material tier, trait state or kit remainder.
    static String roster(ItemStack gear,RepairShelf shelf,boolean mix,List<RepairRoster.Route> routes){
        int n=SilentParts.size(gear.getTag());
        if(n==0)return "部件数据异常";
        return Native.roster(gear,shelf,mix,routes,n);
    }
    static String quality(ItemStack gear){return Native.quality(gear.copy());}
    private static final class Native {
        static String quality(ItemStack gear){
            var grades=new TreeSet<Weaves.Quality>();
            for(var part:GearData.getConstructionParts(gear))if(part.getType()==PartType.MAIN)
                for(var mat:part.getMaterials())grades.add(Weaves.Quality.valueOf(mat.getGrade().name()));
            String info="主体 "+GearData.getTier(gear)+" 阶";
            if(!grades.isEmpty())info+=" · "+(grades.first()==Weaves.Quality.NONE?"普通":grades.first().name())
                +(grades.first()==grades.last()?"":"～"+grades.last().name());
            return info;
        }
        static String roster(ItemStack gear,RepairShelf shelf,boolean mix,List<RepairRoster.Route> routes,int n){
            if(GearData.isExampleGear(gear) || GearData.hasLockedStats(gear) || GearHelper.isUnbreakable(gear)
                    || !GearHelper.isValidGear(gear) || GearData.getConstructionParts(gear).size()!=n)return "部件不可估价";
            float efficiency=GearData.getStat(gear,ItemStats.REPAIR_EFFICIENCY);
            if(!(efficiency>0) || !Float.isFinite(efficiency))return "维修效率异常";
            float smith=Config.Common.repairFactorAnvil.get().floatValue();
            float grid=Config.Common.missingRepairKitEfficiency.get().floatValue();
            String info=quality(gear);
            for(var entry:shelf.samples.entrySet()){
                var key=entry.getKey();
                if(!mix && (key.kit() || key.grade()!=Weaves.Quality.NONE))continue;
                try {
                    var supply=entry.getValue().copy();
                    if(key.kit()){
                        if(!(supply.getItem() instanceof RepairKitItem repairKit))continue;
                        var offer=kit(gear.copy(),supply,repairKit);
                        if(offer!=null)routes.add(new RepairRoster.Route(new RepairRoster.Step(RepairRoster.Method.KIT,
                                key,1,offer.rank.ready().restored(),0,null)));
                        continue;
                    }
                    supply.setCount(1);
                    var mat=MaterialInstance.from(supply);
                    if(mat==null || !key.grade().name().equals(mat.getGrade().name()) || !mat.canRepair(gear))continue;
                    int anvil=mat.getRepairValue(gear,RepairContext.Type.ANVIL);
                    int quick=mat.getRepairValue(gear);
                    looseRoutes(routes,key,gear.getDamageValue(),shelf.counts.get(key),supply.getMaxStackSize(),
                        anvil,quick,efficiency,smith,grid);
                }catch(RuntimeException bad){/* Ignore an unreadable candidate, keep other known options. */}
            }
            return info;
        }
        private static Offer kit(ItemStack gear,ItemStack stack,RepairKitItem kit) {
            var mode=RepairContext.Type.QUICK;
            float factor=kit.getRepairEfficiency(mode);
            if(stack.getCount()!=1 || !Float.isFinite(factor) || factor<1e-10)return null;
            int restored=kit.getDamageToRepair(gear,stack,mode);
            if(restored<=0 || restored>gear.getDamageValue())return null;
            var materials=kit.getRepairMaterials(gear,stack,mode);
            double total=0;
            for(float value:materials.values()) {
                if(!Float.isFinite(value) || value<0)return null;
                total+=value;
            }
            if(total<=0 || total>Integer.MAX_VALUE)return null;
            var label=Component.literal("").append(stack.getHoverName()).append(" · 单用包内存料恢复 "+restored+
                String.format(Locale.ROOT,"，预计消耗约 %.3f 份",total));
            return new Offer(new RepairPlan.Rank(new RepairPlan.Quote(1,restored,0),0,Weaves.Quality.NONE),label);
        }

        // Compare at the same offered quantity, never a hypothetical full stack.
        private static String comparison(MaterialInstance plain,ItemStack gear,RepairPlan.Quote offer,
                                         boolean anvil,float efficiency,float smith,float grid) {
            if(plain==null)return "";
            var bill=RepairPlan.estimate(gear.getDamageValue(),offer.units(),
                plain.getRepairValue(gear,RepairContext.Type.ANVIL),plain.getRepairValue(gear),efficiency,smith,grid);
            return RepairPlan.compare(offer,anvil?bill.anvil():bill.quick());
        }

        private static Offer inspect(ServerPlayer p,ItemStack gear,ItemStack input,float efficiency,boolean off) {
            if(input.isEmpty())return null;
            try {
                if(input.getTag()!=null && input.getTag().sizeInBytes()>GearCheck.MAX_BYTES)return null;
                var stack=input.copy();
                if(stack.getItem() instanceof RepairKitItem kit)return kit(gear,stack,kit);
                if(stack.getCount()>stack.getMaxStackSize() || stack.isDamageableItem() || stack.hasCraftingRemainingItem())return null;
                var tag=stack.getTag();
                if(tag!=null && (!tag.getAllKeys().equals(Set.of("SGear_Grade")) || !tag.contains("SGear_Grade",8)))return null;
                var mat=MaterialInstance.from(stack);
                if(mat==null)return null;
                var grade=Weaves.Quality.valueOf(mat.getGrade().name());
                if(tag!=null && !grade.name().equals(tag.getString("SGear_Grade")))return null;
                int tier=mat.getTier(PartType.MAIN);
                if(!mat.canRepair(gear)) {
                    if(off)say(p,tier<GearData.getTier(gear)?"副手材料阶位不足（"+tier+"）。品质不能替代阶位。":"副手材料不能用于主体维修。");
                    return null;
                }
                int damage=gear.getDamageValue();
                int base=mat.getRepairValue(gear,RepairContext.Type.ANVIL);
                int loose=mat.getRepairValue(gear);
                float smith=Config.Common.repairFactorAnvil.get().floatValue();
                float grid=Config.Common.missingRepairKitEfficiency.get().floatValue();
                var plan=RepairPlan.estimate(damage,stack.getCount(),base,loose,efficiency,smith,grid);
                if(plan.anvil()==null && plan.quick()==null)return null;
                var label=Component.literal("").append(stack.getHoverName()).append(grade.suffix()+" · "+tier+" 阶");
                var plain=grade==Weaves.Quality.NONE?null:MaterialInstance.from(new ItemStack(stack.getItem()));
                if(plain!=null && (plain.getGrade()!=net.silentchaos512.gear.api.part.MaterialGrade.NONE
                        || !plain.getMaterialId().equals(mat.getMaterialId()) || !plain.canRepair(gear)))plain=null;
                var anvil=plan.anvil();
                int levels=p.getAbilities().instabuild?39:p.experienceLevel;
                if(anvil!=null) {
                    label.append(" · 铁砧"+line(anvil)+comparison(plain,gear,anvil,true,efficiency,smith,grid)+"，"+ServiceAnvil.fee(p,anvil.units()));
                    if(levels>0 && levels<anvil.units()) {
                        var split=RepairPlan.estimate(damage,levels,base,0,efficiency,smith,0).anvil();
                        if(split!=null) {
                            label.append("，现可拆出"+line(split)+comparison(plain,gear,split,true,efficiency,smith,grid)+"，"+ServiceAnvil.fee(p,split.units()));
                            plan=new RepairPlan(split,plan.quick());
                        }
                    }
                }
                if(plan.quick()!=null)label.append(" · 工作台"+line(plan.quick())+comparison(plain,gear,plan.quick(),false,efficiency,smith,grid));
                return new Offer(new RepairPlan.Rank(plan.best(levels),tier,grade),label);
            } catch(RuntimeException invalid) {return null;}
        }

        static int show(ServerPlayer p,ItemStack gear) {
            if(GearData.isExampleGear(gear) || GearData.hasLockedStats(gear) || GearHelper.isUnbreakable(gear)
                    || !GearHelper.isValidGear(gear) || !gear.isDamageableItem())
                return Exchange.fail(p,"示例、锁定或无法维修的装备不估价。");
            int damage=gear.getDamageValue();
            if(damage<=0){say(p,"耐久完好，无需维修。");return 1;}
            float efficiency=GearData.getStat(gear,ItemStats.REPAIR_EFFICIENCY);
            if(!(efficiency>0) || !Float.isFinite(efficiency))return Exchange.fail(p,"该装备没有有效的维修效率。");
            say(p,"寂静维修 · 缺 "+damage+" 耐久，主体 "+GearData.getTier(gear)+" 阶。铁砧请按数量拆堆，工作台每格放一份。");
            var off=p.getOffhandItem();
            if(!off.isEmpty()) {
                var selected=inspect(p,gear,off,efficiency,true);
                if(selected!=null)p.sendSystemMessage(Component.literal("副手 · ").append(selected.message));
                else say(p,"副手没有可估算的方案。请使用普通或原生分级散料、已装料维修包。");
            }
            var choices=new LinkedHashMap<String,Offer>();
            Offer bestKit=null;
            for(var raw:p.getInventory().items) {
                if(raw.isEmpty() || raw==p.getMainHandItem())continue;
                var offer=inspect(p,gear,raw,efficiency,false);
                if(offer==null)continue;
                if(raw.getItem() instanceof RepairKitItem) {
                    if(bestKit==null || RepairPlan.PREFERENCE.compare(offer.rank,bestKit.rank)<0)bestKit=offer;
                } else {
                    var id=SilentParts.key(raw)+"/"+offer.rank.quality();
                    choices.merge(id,offer,(a,b)->RepairPlan.PREFERENCE.compare(a.rank,b.rank)<=0?a:b);
                }
            }
            if(bestKit!=null)p.sendSystemMessage(Component.literal("背包 · ").append(bestKit.message));
            var top=choices.values().stream().filter(o->o.rank.ready()!=null)
                .sorted(Comparator.comparing(Offer::rank,RepairPlan.PREFERENCE)).limit(3).toList();
            if(!top.isEmpty()) {
                say(p,"背包单堆估算 · 优先恢复更多，同量先留好料。修理不会把材料品质转给部件。");
                for(var offer:top)p.sendSystemMessage(offer.message);
            } else if(bestKit==null && off.isEmpty())say(p,"背包无现成方案，可把材料或维修包放副手单独查看。");
            return 1;
        }
    }
}
