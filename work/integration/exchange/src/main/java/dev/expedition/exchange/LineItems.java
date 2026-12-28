package dev.expedition.exchange;

import blusunrize.immersiveengineering.api.crafting.ArcFurnaceRecipe;
import blusunrize.immersiveengineering.common.blocks.multiblocks.logic.arcfurnace.ArcFurnaceInputHandler;
import blusunrize.immersiveengineering.common.blocks.multiblocks.logic.arcfurnace.ArcFurnaceLogic;
import blusunrize.immersiveengineering.common.util.inventory.WrappingItemHandler;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;

final class LineItems implements IItemHandler {
    private final LinePorts.Lease lease;
    private final IItemHandler raw;

    LineItems(LinePorts.Lease lease, IItemHandler raw) {
        this.lease = lease;
        this.raw = raw;
    }

    public int getSlots() { return raw.getSlots(); }

    // Retain IE slot indices. Do not expose electrodes or unrelated inventories to a sorter.
    private boolean visible(int slot) {
        if (slot < 0 || slot >= raw.getSlots()) return false;
        if (!(raw instanceof WrappingItemHandler range)) return true;
        for (var window : range.allowedRanges())
            if (slot >= window.first() && slot < window.firstAfter()) return true;
        return false;
    }

    public int getSlotLimit(int slot) { return visible(slot) ? raw.getSlotLimit(slot) : 0; }

    public boolean isItemValid(int slot, ItemStack stack) {
        return visible(slot) && (!(raw instanceof WrappingItemHandler range) || range.allowInsert())
                && lease.live() && raw.isItemValid(slot, stack);
    }

    public ItemStack getStackInSlot(int slot) {
        return visible(slot) && lease.live() ? raw.getStackInSlot(slot).copy() : ItemStack.EMPTY;
    }

    public ItemStack extractItem(int slot, int amount, boolean simulate) {
        if (amount <= 0 || !visible(slot) || !lease.live()) return ItemStack.EMPTY;
        var result = raw.extractItem(slot, amount, simulate);
        lease.changed(result.getCount(), simulate);
        return result;
    }

    public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
        if (stack.isEmpty() || !isItemValid(slot, stack)) return stack;
        int offered = Math.min(stack.getCount(), Math.min(stack.getMaxStackSize(), raw.getSlotLimit(slot)));
        if (offered <= 0) return stack;
        int accepted = raw instanceof ArcFurnaceInputHandler && lease.machine instanceof ArcFurnaceLogic.State arc
                ? finishBatch(arc, stack, offered, simulate) : 0;
        if (accepted == 0) {
            var left = raw.insertItem(slot, stack.copyWithCount(offered), simulate);
            accepted = offered - left.getCount();
        }
        int remaining = LineFlow.remainder(stack.getCount(), offered, offered - accepted);
        lease.changed(accepted, simulate);
        return remaining == 0 ? ItemStack.EMPTY : stack.copyWithCount(remaining);
    }

    // Native primary insertion spreads singles over twelve empty slots. Finish one
    // incomplete, currently craftable batch first. Leave single-cost jobs parallel.
    private int finishBatch(ArcFurnaceLogic.State arc, ItemStack input, int offered, boolean simulate) {
        int batch = 0;
        for (int slot = 0; slot < 12; slot++) {
            var existing = arc.inventory.getStackInSlot(slot);
            if (existing.isEmpty() || !ItemHandlerHelper.canItemStacksStack(existing, input)) continue;
            int limit = Math.min(existing.getMaxStackSize(), arc.inventory.getSlotLimit(slot));
            if (existing.getCount() >= limit) continue;
            if (batch == 0) {
                var additives = NonNullList.withSize(4, ItemStack.EMPTY);
                for (int i = 0; i < 4; i++) additives.set(i, arc.inventory.getStackInSlot(12 + i).copy());
                var recipe = ArcFurnaceRecipe.findRecipe(lease.level, input.copyWithCount(limit), additives);
                if (recipe == null || recipe.getClass() != ArcFurnaceRecipe.class || recipe.input.getCount() < 2)
                    return 0;
                batch = recipe.input.getCount();
            }
            int n = LineFlow.topUp(existing.getCount(), batch, limit, offered);
            if (n > 0) return n - arc.inventory.insertItem(slot, input.copyWithCount(n), simulate).getCount();
        }
        return 0;
    }
}
