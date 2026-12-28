package dev.expedition.exchange;

import blusunrize.immersiveengineering.api.crafting.FermenterRecipe;
import blusunrize.immersiveengineering.api.crafting.MixerRecipe;
import blusunrize.immersiveengineering.api.crafting.MultiblockRecipe;
import blusunrize.immersiveengineering.api.crafting.SqueezerRecipe;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

/** Quote a stable, fully supplied run. Never infer machine contents from player inventory. */
final class FluidLines {
    private FluidLines() {}

    static Component compare(ServerPlayer player, ItemStack sample) {
        if (!WorkshopPrices.plain(sample)) return null;
        var level = player.level();
        var info = Component.literal("各路线独立，主手为主料，连续供料并及时排出。");
        int start = info.getSiblings().size();
        var ferment = FermenterRecipe.findRecipe(level, sample.copy());
        if (ferment != null && ferment.getClass() == FermenterRecipe.class)
            single(info, "发酵", sample, ferment, ferment.input.getCount(), ferment.fluidOutput, ferment.itemOutput.get());
        var press = SqueezerRecipe.findRecipe(level, sample.copy());
        if (press != null && press.getClass() == SqueezerRecipe.class)
            single(info, "榨取", sample, press, press.input.getCount(), press.fluidOutput, press.itemOutput.get());
        int displayed = 0;
        for (var r : MixerRecipe.RECIPES.getRecipes(level)) {
            if (r == null || r.getClass() != MixerRecipe.class || r.itemInputs.length > 8 ||
                    r.fluidAmount <= 0 || r.fluidAmount > 8000 || r.fluidAmount != r.fluidInput.getAmount()
                    || r.getTotalProcessTime() != r.fluidAmount || r.fluidOutput.isEmpty()) continue;
            boolean matches = false;
            for (var item : r.itemInputs) if (item.getBaseIngredient().test(sample)) matches = true;
            if (!matches) continue;
            var plan = FeedPlan.plan(FeedPlan.stock(player), r.itemInputs, 8, sample);
            if (plan == null) continue;
            for (var fluid : r.fluidInput.getMatchingFluidStacks()) {
                if (fluid.isEmpty() || MixerRecipe.findRecipe(level, fluid.copy(), plan.inputs()) != r ||
                        r.getUsedSlots(fluid.copy(), plan.inputs()).length != r.itemInputs.length) continue;
                var runs = plan.batches();
                info.append("\n搅拌 · 按背包普通辅料、不含副手，固体够 "+runs+" 批");
                plan.describe(info, runs);
                info.append("\n另需 ").append(fluid.getDisplayName()).append(" 每批 "+r.fluidAmount+" mB");
                if (runs > 0) {
                    long volume = (long)r.fluidAmount * runs;
                    info.append("，共 "+volume+" mB，等量产出 ").append(r.fluidOutput.getDisplayName());
                    if (volume > 8000) info.append("，共用 8000 mB 罐需分次进出");
                    power(info, r, runs);
                } else info.append("，缺料项为可选示例");
                displayed++;
                break;
            }
            if (displayed == 2) break;
        }
        if (info.getSiblings().size() == start) return null;
        return Component.literal("生产线 · ").append(Component.literal("[查看固体、流体与耗电]")
                .withStyle(s -> s.withColor(ChatFormatting.AQUA)
                        .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, info))));
    }

    private static void single(MutableComponent info, String title, ItemStack sample, MultiblockRecipe r,
            int unit, FluidStack liquid, ItemStack solid) {
        if (unit <= 0 || liquid.isEmpty() && solid.isEmpty()) return;
        int runs = sample.getCount() / unit;
        if (runs == 0) return;
        info.append("\n"+title+" "+runs+" 批，余 "+sample.getCount()%unit+" 件");
        if (!liquid.isEmpty()) {
            long total = (long)runs * liquid.getAmount();
            info.append("，").append(liquid.getDisplayName()).append(" "+total+" mB");
            if (total > 24000) info.append("，空罐至少排出 "+(total-24000)+" mB");
        }
        if (!solid.isEmpty()) info.append("，").append(solid.getItem().getDescription())
                .append(" ×"+(long)runs*solid.getCount());
        power(info, r, runs);
    }

    private static void power(MutableComponent info, MultiblockRecipe r, int runs) {
        int ticks = r.getTotalProcessTime(), nominal = r.getTotalProcessEnergy();
        long paid = LineCost.draw(runs, nominal, ticks);
        info.append("\n按进度扣电 "+paid+" FE，共 "+(long)ticks*runs+" 进度刻");
        if (paid != (long)runs*nominal) info.append("（标称 "+(long)nominal*runs+" FE）");
    }
}
