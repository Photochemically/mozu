package dev.expedition.exchange;

import java.util.Objects;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.AnvilUpdateEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

public final class ServiceAnvil {
    private ServiceAnvil() {}

    static boolean onlyDamageChanged(CompoundTag before,CompoundTag after,int expected) {
        if(before==null || after==null || !after.contains("Damage",3) || after.getInt("Damage")!=expected) return false;
        var copy=before.copy();
        copy.putInt("Damage",expected);
        return Objects.equals(copy,after);
    }

    static boolean unchangedName(String requested,String current,boolean named) {
        return requested==null || (requested.isBlank()?!named:requested.equals(current));
    }

    private static String id(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    static long supported(Maintenance service) {
        return service.targets().entrySet().stream().filter(entry->{
            var left=Exchange.stack(new Catalog.Bundle(entry.getKey(),1));
            var part=Exchange.stack(new Catalog.Bundle(entry.getValue().material(),1));
            return !left.isEmpty() && left.isDamageableItem() && !part.isEmpty()
                && !left.getItem().isValidRepairItem(left,part);
        }).count();
    }

    static Maintenance.Rule match(ServerPlayer player,ItemStack stack) {
        if(stack.getCount()!=1 || !stack.isDamageableItem()) return null;
        String target=id(stack);
        return LimboTide.mend(LimboWeather.marks(player),target,Exchange.loaded.service().targets().get(target));
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void update(AnvilUpdateEvent event) {
        if(!(event.getPlayer() instanceof ServerPlayer player) || player.isSpectator()
                || player instanceof net.minecraftforge.common.util.FakePlayer || !event.getOutput().isEmpty())return;
        if(event.getRight().isEmpty() || !Exchange.loaded.service().targets().containsKey(id(event.getLeft()))) return;
        var left=event.getLeft().copy();
        var right=event.getRight().copy();
        var base=match(player,left);
        var rule=GradedCare.match(Exchange.catalog(),base,id(left),id(right),GradedMarket.quality(right.getTag()));
        if(rule==null && base!=null)rule=ForgeGuide.repair(player,left,right,base);
        if(rule==null || !left.isDamaged() || right.isEmpty() || right.getCount()>right.getMaxStackSize()
            || left.getItem().isValidRepairItem(left,right)
            || !unchangedName(event.getName(),left.getHoverName().getString(),left.hasCustomHoverName())) return;
        var fee=care(left,event.getCost());
        if(fee==null)return;
        var price=rule.quote(left.getMaxDamage(),left.getDamageValue(),right.getCount(),fee.prior());
        if(price==null) return;
        var output=left.copy();
        int remaining=left.getDamageValue()-price.restored();
        output.setDamageValue(remaining);
        if(output.getDamageValue()!=remaining || !onlyDamageChanged(left.getTag(),output.getTag(),remaining)) return;
        // Forge populates the result slot and charges the material/level cost only on take.
        event.setCost(price.cost());
        event.setMaterialCost(price.units());
        event.setOutput(output);
    }

    static WorkshopCare.Fee care(ItemStack item,int initial) {
        return WorkshopCare.assess(item.getTag(),item.getBaseRepairCost(),initial,Exchange.loaded.service().preservation());
    }

    static Component fullCharge(ServerPlayer player,ItemStack left) {
        var rule=match(player,left);
        if(rule==null)return null;
        var part=Exchange.stack(new Catalog.Bundle(rule.material(),1));
        if(part.isEmpty() || left.getItem().isValidRepairItem(left,part))return null;
        var paid=care(left,0);
        if(paid==null)return null;
        var bill=WorkshopCare.restore(rule,left.getMaxDamage(),left.getDamageValue(),paid.prior());
        if(bill==null)return null;
        return Component.literal("修满共需 ").append(part.getHoverName()).append(" ×"+bill.units()+" · ").append(visits(player,bill));
    }

    static Component visits(ServerPlayer player,WorkshopCare.Total bill) {
        var result=Component.literal("上砧 "+bill.visits()+" 次 · ");
        if(bill.visits()==1)return result.append(fee(player,bill.lastCost()));
        if(bill.firstCost()==bill.lastCost())return result.append("每次"+fee(player,bill.firstCost()));
        return result.append("前 "+(bill.visits()-1)+" 次每次"+fee(player,bill.firstCost())
            +"，最后一次"+fee(player,bill.lastCost()));
    }

    static int preview(ServerPlayer player) {
        if(MachineDesk.held(player.getMainHandItem()))return MachineDesk.service(player,null);
        var left=player.getMainHandItem().copy();
        if(SilentParts.accepts(SilentParts.key(left)) && SilentParts.active())return GearRepair.preview(player,left);
        var rule=match(player,left);
        if(rule==null) {
            player.sendSystemMessage(Component.literal("主手物品没有工业维护方案。可用 /mozu check 核对载入状态。"));
            return 0;
        }
        var part=Exchange.stack(new Catalog.Bundle(rule.material(),1));
        if(part.isEmpty() || left.getItem().isValidRepairItem(left,part)) {
            player.sendSystemMessage(Component.literal("材料缺失或该组合已有原生修理方式。"));
            return 0;
        }
        int level=player.experienceLevel;
        boolean creative=player.getAbilities().instabuild;
        int available=TradeDesk.count(player,part);
        var paid=care(left,0);
        if(paid==null)return Exchange.fail(player,"装备强化数据异常，暂不提供工业维护。");
        var plan=Maintenance.plan(rule,left.getMaxDamage(),left.getDamageValue(),paid.prior(),
                available,level,creative);
        var message=Component.literal("铁砧维护 · ").append(part.getHoverName());
        if(plan==null) {
            player.sendSystemMessage(message.append(left.isDamaged()?" · 已超出费用范围":" · 耐久已满"));
            return 0;
        }
        if(rule!=Exchange.loaded.service().targets().get(id(left)))
            player.sendSystemMessage(Component.literal(LimboTide.affinity(id(left)).relic+" · 已计入维护加成，每份 "+rule.percent()+"%，最多 "+rule.cap()+" 点。"));
        if(paid.floor()>0)player.sendSystemMessage(Component.literal(paid.summary()));
        var q=plan.full();
        message.append(" ×"+q.units()+" 可恢复 "+q.restored()+" 点耐久 · ")
               .append(fee(player,q.cost()));
        if(plan.missing()>0)message.append(" · 背包还缺 "+plan.missing()+" 份普通材料");
        player.sendSystemMessage(message.append("。实际费用以铁砧为准。"));
        if(q.restored()<left.getDamageValue()) {
            var total=fullCharge(player,left);
            if(total!=null)player.sendSystemMessage(total);
        }
        var smaller=plan.affordable();
        if(smaller!=null && smaller.units()<q.units())
            player.sendSystemMessage(Component.literal("现在可先放 "+smaller.units()+" 份，恢复 "+smaller.restored()
                    +" 点耐久 · "+fee(player,smaller.cost())));
        GradedCare.preview(player,left,rule,paid.prior());
        ForgeGuide.compare(player,left,rule,paid.prior());
        if((ForgePlan.MECHANISM.equals(rule.material()) || ForgePlan.TYRIAN.equals(rule.material())) && ForgeGuide.available(player))
            player.sendSystemMessage(Component.literal("与穿戴装备合计修满用料").append(Exchange.action("维修预留","forge care")));
        return 1;
    }

    static String fee(ServerPlayer player,int cost) {
        return Maintenance.fee(cost,player.experienceLevel,player.getAbilities().instabuild,
            net.minecraftforge.fml.ModList.get().isLoaded("apotheosis"),ServiceAnvil::points);
    }

    static int points(int levels) { return Apoth.points(levels); }

    private static final class Apoth {
        static int points(int levels) {
            return dev.shadowsoffire.placebo.util.EnchantmentUtils.getTotalExperienceForLevel(levels);
        }
    }
}
