package dev.expedition.exchange;

import dev.shadowsoffire.apotheosis.adventure.affix.salvaging.SalvagingMenu;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import static dev.expedition.exchange.WorkshopCare.Range;

/** Lazy optional integration. Only deterministic queries on detached stacks, never salvageItem. */
final class SalvageEstimate {
    private SalvageEstimate() {}

    static Component show(ServerPlayer player,ItemStack sample) {
        if(sample.getCount()!=1 || !sample.isDamageableItem() || EnhancementSafety.protectedInput(sample))return null;
        var level=player.level();
        var recipe=SalvagingMenu.findMatch(level,sample);
        if(recipe==null)return sample.isEnchanted() || sample.hasTag() && sample.getTag().contains("affix_data")
            ?Component.literal("神化拆解 · 当前没有匹配配方。"):null;
        var outputs=recipe.getOutputs();
        if(outputs.size()!=1)return Component.literal("神化拆解 · 多种产物请查看拆解台。");
        var data=outputs.get(0);
        var product=data.getStack();
        var now=Range.from(SalvagingMenu.getSalvageCounts(data,sample));
        if(now==null || product.isEmpty() || product.getCount()!=1 || product.hasTag())return null;
        var result=Component.literal("神化拆解 · 消耗整件，得到 ").append(product.getItem().getDescription())
                .append(" ×"+now.display()+"。");
        if(CareerOrders.id(product).matches("apotheosis:(common|uncommon|rare|epic|mythic)_material"))
            result.append("附魔与改造材料不返还。");
        if(!sample.isDamaged())return result;
        var full=sample.copy();
        full.setDamageValue(0);
        if(full.getDamageValue()!=0 || !ServiceAnvil.onlyDamageChanged(sample.getTag(),full.getTag(),0)
                || SalvagingMenu.findMatch(level,full)!=recipe)return result;
        var restored=Range.from(SalvagingMenu.getSalvageCounts(data,full));
        if(restored==null)return result;
        result.append("\n"+now.comparedTo(restored)+"。");
        var cost=ServiceAnvil.fullCharge(player,sample);
        if(cost!=null)result.append("\n").append(cost);
        return result;
    }
}
