package dev.expedition.exchange.mixin;

import blusunrize.immersiveengineering.api.multiblocks.blocks.env.IMultiblockContext;
import blusunrize.immersiveengineering.common.blocks.multiblocks.logic.arcfurnace.ArcFurnaceLogic;
import blusunrize.immersiveengineering.api.multiblocks.blocks.util.MultiblockFace;
import blusunrize.immersiveengineering.api.crafting.ArcFurnaceRecipe;
import dev.expedition.exchange.ArcWear;
import dev.expedition.exchange.FlowHooks;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import dev.expedition.exchange.LineTransfer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets="blusunrize.immersiveengineering.common.blocks.multiblocks.logic.arcfurnace.ArcFurnaceLogic", remap=false)
abstract class ArcWearMixin {
    @Shadow(remap=false) @Final private static MultiblockFace MAIN_OUT_POS;
    @Shadow(remap=false) @Final private static MultiblockFace SLAG_OUT_POS;

    @Redirect(method="enqueueProcesses",at=@At(value="INVOKE",
            target="Lblusunrize/immersiveengineering/api/crafting/ArcFurnaceRecipe;findRecipe("+
                "Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/core/NonNullList;)"+
                "Lblusunrize/immersiveengineering/api/crafting/ArcFurnaceRecipe;"),
            remap=false,require=1,allow=1)
    private ArcFurnaceRecipe exchange$arcQueue(Level world,ItemStack input,NonNullList<ItemStack> additives,
                                                ArcFurnaceLogic.State state,Level level){
        return FlowHooks.queued(world,input,additives,state);
    }

    @Redirect(method="tickServer", at=@At(value="INVOKE",
            target="Lblusunrize/immersiveengineering/common/blocks/multiblocks/logic/arcfurnace/ArcFurnaceLogic;"+
                   "outputItems(Lblusunrize/immersiveengineering/common/blocks/multiblocks/logic/arcfurnace/ArcFurnaceLogic$State;)V"),
            remap=false, require=1, allow=1)
    private void exchange$dispatchArc(ArcFurnaceLogic logic, ArcFurnaceLogic.State state,
                                      IMultiblockContext<ArcFurnaceLogic.State> context) {
        LineTransfer.pushArc(context, state, MAIN_OUT_POS, SLAG_OUT_POS);
    }

    @Inject(method="tickServer", at=@At(value="RETURN", ordinal=0), remap=false, require=1, allow=1)
    private void exchange$emptyBuffer(IMultiblockContext<ArcFurnaceLogic.State> context, CallbackInfo ci) {
        ArcWear.onEarlyReturn(context.getState());
    }
}
