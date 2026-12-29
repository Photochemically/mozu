package dev.expedition.exchange;

import blusunrize.immersiveengineering.api.multiblocks.blocks.env.IMultiblockContext;
import blusunrize.immersiveengineering.api.multiblocks.blocks.env.IMultiblockLevel;
import blusunrize.immersiveengineering.api.multiblocks.blocks.logic.IMultiblockBE;
import blusunrize.immersiveengineering.api.multiblocks.blocks.util.CapabilityPosition;
import blusunrize.immersiveengineering.api.multiblocks.blocks.util.MultiblockFace;
import blusunrize.immersiveengineering.common.blocks.multiblocks.logic.arcfurnace.ArcFurnaceLogic;
import blusunrize.immersiveengineering.common.blocks.multiblocks.logic.mixer.MixerLogic;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.Fluids;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.items.ItemHandlerHelper;

/** Use IE's oriented, non-loading lookup at the actual delivery point. */
public final class LineTransfer {
    private LineTransfer() {}

    private static <T> T destination(IMultiblockLevel level, Object owner, MultiblockFace face, Capability<T> cap) {
        // At chunk corners the master and the receiver can both survive without the outlet.
        var part = level.getBlockEntity(CapabilityPosition.opposing(face).posInMultiblock());
        if (!(part instanceof IMultiblockBE<?> member) || part.isRemoved() || part.getLevel() != level.getRawLevel()
                || member.getHelper().getState() != owner) return null;
        var target = level.getBlockEntity(face.posInMultiblock());
        if (target == null || target.isRemoved() || target.getLevel() != level.getRawLevel()) return null;
        return target.getCapability(cap, level.toAbsolute(face.face())).resolve().orElse(null);
    }

    public static void pushArc(IMultiblockContext<ArcFurnaceLogic.State> context, ArcFurnaceLogic.State state,
                               MultiblockFace main, MultiblockFace slag) {
        for (int slot : state.getOutputSlots()) sendItem(context, state, main, slot, 1);
        sendItem(context, state, slag, 22, 16);
    }

    private static void sendItem(IMultiblockContext<ArcFurnaceLogic.State> context, ArcFurnaceLogic.State state,
                                 MultiblockFace face, int slot, int limit) {
        var stack = state.inventory.getStackInSlot(slot);
        if (stack.isEmpty()) return;
        int moved=LineFlow.deliver(state, stack.getCount(), limit, offer -> {
            var output = destination(context.getLevel(), state, face, ForgeCapabilities.ITEM_HANDLER);
            if (output == null) return 0;
            var left = ItemHandlerHelper.insertItem(output, stack.copyWithCount(offer), false);
            return offer - left.getCount();
        }, count -> {
            stack.shrink(count);
            context.markMasterDirty();
        });
        for(var meter:PlantMeter.observers(state))meter.flow.dispatch(slot==22,moved);
    }

    // A mixing job converts the tank incrementally. Zero FE and redstone pauses do not
    // release its input. An unresolved recipe after reload must not empty the tank.
    static boolean eligible(Level level, MixerLogic.State state, FluidStack layer) {
        if (layer == null || layer.isEmpty()) return false;
        boolean reserved = false;
        for (var job : state.processor.getQueue()) {
            var recipe = job.getRecipe(level);
            if (recipe == null || recipe.fluidInput.testIgnoringAmount(layer)) {
                reserved = true;
                break;
            }
        }
        return LineFlow.exportable(state.outputAll, layer.getFluid() == Fluids.WATER && !layer.hasTag(), reserved);
    }

    static FluidStack select(Level level, MixerLogic.State state, FluidStack requested) {
        var layers = state.tank.fluids;
        for (int i = 0; i < layers.size(); i++) {
            var layer = layers.get(state.outputAll ? i : layers.size() - 1 - i);
            if (!eligible(level, state, layer)) continue;
            if (requested == null || layer.isFluidEqual(requested)) return layer;
            if (!state.outputAll) break;
        }
        return FluidStack.EMPTY;
    }

    public static boolean pushMixer(IMultiblockContext<MixerLogic.State> context, MixerLogic.State state,
                                    boolean foundRecipe, MultiblockFace output) {
        var layers = state.tank.fluids;
        if (layers.isEmpty() || (!state.outputAll && foundRecipe && layers.size() == 1)) return false;
        var level = context.getLevel();
        if (!state.outputAll) {
            var product = select(level.getRawLevel(), state, null);
            return !product.isEmpty() && sendFluid(level, state, output, product, 1000) > 0;
        }
        int sent = 0;
        // A successful drain may remove the current layer. Keep the original forward order.
        for (int i = 0; i < layers.size() && sent < 1000;) {
            var layer = layers.get(i);
            if (eligible(level.getRawLevel(), state, layer))
                sent += sendFluid(level, state, output, layer, 1000 - sent);
            if (i < layers.size() && layers.get(i) == layer) i++;
        }
        return sent > 0; // tickServer marks dirty and syncs only on an actual export.
    }

    private static int sendFluid(IMultiblockLevel level, MixerLogic.State state, MultiblockFace face,
                                 FluidStack layer, int limit) {
        return LineFlow.deliver(state, layer.getAmount(), limit, offer -> {
            var output = destination(level, state, face, ForgeCapabilities.FLUID_HANDLER);
            return output == null ? 0 : output.fill(new FluidStack(layer, offer), IFluidHandler.FluidAction.EXECUTE);
        }, n -> state.tank.drain(new FluidStack(layer, n), IFluidHandler.FluidAction.EXECUTE));
    }
}
