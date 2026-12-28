package dev.expedition.exchange;

import blusunrize.immersiveengineering.api.crafting.ArcFurnaceRecipe;
import blusunrize.immersiveengineering.common.config.IEServerConfig;
import java.util.Arrays;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/** Only reached on /mozu yield with IE loaded. One independent quote per unambiguous route. */
final class ArcLine {
    private ArcLine() {}

    static Component compare(ServerPlayer player, ItemStack primary) {
        if (!WorkshopPrices.plain(primary)) return null;
        List<FeedPlan.Stock> materials = null;
        var result = Component.literal("电弧炉");
        int shown = 0;
        for (var r : ArcFurnaceRecipe.RECIPES.getRecipes(player.level())) {
            if (r == null || r.getClass() != ArcFurnaceRecipe.class || r.input == null ||
                    !r.input.getBaseIngredient().test(primary) || r.additives.length > 4) continue;
            if (materials == null) materials = FeedPlan.stock(player);
            var line = quote(player, primary, materials, r);
            if (line == null) continue;
            if (shown++ == 4) {
                result.append(" · 其余见 JEI");
                break;
            }
            result.append(" ").append(line);
        }
        return shown == 0 ? null : result;
    }

    private static Component quote(ServerPlayer player, ItemStack primary, List<FeedPlan.Stock> bag, ArcFurnaceRecipe r) {
        var feed = FeedPlan.plan(bag, r.additives, 4, ItemStack.EMPTY);
        if (feed == null) return null;
        int unit = r.input.getCount();
        if (unit <= 0 || unit > primary.getMaxStackSize() || r.getMultipleProcessTicks() != 0) return null;
        // Respect native recipe priority for the proposed feed. Validate exact slot consumption
        // independently, using a fresh copy: ambiguous/mutating recipes must not inflate inventory.
        if (ArcFurnaceRecipe.findRecipe(player.level(), primary.copyWithCount(unit), feed.inputs()) != r ||
                !Arrays.equals(feed.required(), r.getConsumedAdditives(feed.inputs(), true))) return null;
        var base = r.getBaseOutputs();
        if (base.isEmpty() || base.size() > 4 || r.secondaryOutputs.size() > 4 ||
                base.stream().anyMatch(s -> !WorkshopPrices.plain(s))) return null;
        var cost = LineCost.arc(primary.getCount(), unit, r.getTotalProcessEnergy(), r.getTotalProcessTime(), feed.capacity());
        int runs = cost.runs();
        var info = Component.literal("按每槽投一批，主手每批 ×" + unit + "，可做 " + runs + " 批，余 " + cost.spare() + " 件");
        if (r.additives.length > 0) info.append("\n辅料按背包同种普通物品合并，不含主副手，逐槽续料。");
        feed.describe(info, runs);
        if (runs == 0) {
            if (primary.getCount() < unit) info.append("\n主料还差 " + (unit - primary.getCount()) + " 件");
            info.append("\n缺料按一种可选材料举例，替代项见 JEI。");
        } else {
            for (var out : base) amount(info, "保底", out, runs);
            var slag = r.slag.get();
            if (!slag.isEmpty()) amount(info, "另留矿渣槽", slag, runs);
            for (var extra : r.secondaryOutputs) {
                var out = extra.stack().get();
                if (out.isEmpty()) continue;
                // The pinned ore entries all use the same exact half threshold. No seed sampling.
                if (extra.chance() == 0.5f) {
                    long max = (long)runs * out.getCount();
                    info.append("\n额外 ").append(out.getItem().getDescription())
                        .append(" 每批 50%，平均 " + YieldPreview.decimal(max * 0.5) + "，最多 " + max);
                } else info.append("\n另有随机副产，未计入保底。");
            }
            info.append("\n" + cost.power() + " FE，每路 " + cost.perTick() + " FE/刻");
            appendWear(info, cost);
            info.append("\n各路线独立，按持续供料、及时排料估算。");
        }
        return Component.literal("[").append(base.get(0).getItem().getDescription()).append(" " + runs + " 批]")
                .withStyle(s -> s.withColor(runs == 0 ? ChatFormatting.GRAY : ChatFormatting.AQUA)
                        .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, info)));
    }

    private static void amount(MutableComponent info, String title, ItemStack out, int runs) {
        info.append("\n" + title + " ").append(out.getItem().getDescription()).append(" ×" + (long)runs * out.getCount());
    }

    static void appendWear(MutableComponent text, LineCost.Arc cost) {
        int life = IEServerConfig.MACHINES.arcfurnace_electrodeDamage.get();
        text.append("\n三根电极各耗 " + cost.serial() + " 耐久（单路）");
        if (cost.parallel() < cost.serial()) {
            text.append("，最多 12 路同步时最低 " + cost.parallel());
            text.append("\n同时供电需 " + (long)cost.perTick() * Math.min(cost.runs(), LineCost.SLOTS) + " FE/刻");
        }
        if (cost.serial() > life)
            text.append("\n单路需 " + cost.sets(cost.serial(), life) + " 组满耐久电极，含首组。");
    }
}
