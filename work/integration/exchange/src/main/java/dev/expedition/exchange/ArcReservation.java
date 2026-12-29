package dev.expedition.exchange;

import blusunrize.immersiveengineering.api.crafting.ArcFurnaceRecipe;
import blusunrize.immersiveengineering.api.multiblocks.blocks.env.IMultiblockLevel;
import blusunrize.immersiveengineering.common.blocks.multiblocks.logic.arcfurnace.ArcFurnaceProcess;
import blusunrize.immersiveengineering.common.blocks.multiblocks.process.ProcessContext;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;

/** Check exactly what IE would shrink, before it outputs items or calls the slag handler. */
public final class ArcReservation {
    private ArcReservation() {}

    public static boolean payable(ArcFurnaceProcess job,
            ProcessContext.ProcessContextInMachine<ArcFurnaceRecipe> context, IMultiblockLevel level) {
        var recipe = job.getRecipe(level.getRawLevel());
        if (recipe == null) return false;
        if(recipe.getClass()==blusunrize.immersiveengineering.common.crafting.ArcRecyclingRecipe.class &&
                context instanceof blusunrize.immersiveengineering.common.blocks.multiblocks.logic.arcfurnace.ArcFurnaceLogic.State state)
            return ArcReceipt.payable(job,state,(blusunrize.immersiveengineering.common.crafting.ArcRecyclingRecipe)recipe);
        // Preserve custom recipes and ordinary recipes without additives.
        if (recipe.getClass() != ArcFurnaceRecipe.class || recipe.additives.length == 0) return true;
        int[] slots = job.getInputSlots(), reserved = job.getInputAmounts();
        if (!ArcDebit.layout(slots, reserved, recipe.input.getCount())) return false;
        var inventory = context.getInventory();
        if (inventory == null || inventory.getSlots() < 16) return false;
        var primary = inventory.getStackInSlot(slots[0]);
        if (primary.getCount() < reserved[0] || !recipe.input.test(primary.copyWithCount(reserved[0]))) return false;
        var exact = NonNullList.withSize(4, ItemStack.EMPTY);
        for (int i = 1; i < slots.length; i++) {
            if (reserved[i] == 0) continue;
            var actual = inventory.getStackInSlot(slots[i]);
            if (actual.getCount() < reserved[i]) return false;
            exact.set(i - 1, actual.copyWithCount(reserved[i]));
        }
        return ArcDebit.matches(reserved, recipe.getConsumedAdditives(exact, true));
    }
}
