package dev.expedition.exchange;

import blusunrize.immersiveengineering.api.ApiUtils;
import blusunrize.immersiveengineering.common.blocks.multiblocks.logic.arcfurnace.ArcFurnaceLogic;
import net.minecraft.world.item.ItemStack;

/** IE 10.2 invokes its process queue before testing the residual energy. Mirror only the skipped wear. */
public final class ArcWear {
    private ArcWear() {}

    public static void onEarlyReturn(ArcFurnaceLogic.State state) {
        // The synced field is overwritten from this tick's processor result *before* the early return.
        if (!LineCost.missedWear(state.isClientActive(), state.getEnergy().getEnergyStored())) return;
        var inventory = state.getInventory();
        for (int slot = 23; slot < 23 + LineCost.ELECTRODES; slot++) {
            if (inventory.getStackInSlot(slot).hurt(1, ApiUtils.RANDOM_SOURCE, null))
                inventory.setStackInSlot(slot, ItemStack.EMPTY);
        }
    }
}
