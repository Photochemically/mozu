package dev.expedition.exchange.mixin;

import blusunrize.immersiveengineering.api.multiblocks.blocks.env.IMultiblockContext;
import blusunrize.immersiveengineering.api.multiblocks.blocks.util.MultiblockFace;
import blusunrize.immersiveengineering.common.blocks.multiblocks.logic.mixer.MixerLogic;
import dev.expedition.exchange.LineTransfer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets="blusunrize.immersiveengineering.common.blocks.multiblocks.logic.mixer.MixerLogic", remap=false)
abstract class MixerOutletMixin {
    @Shadow(remap=false) @Final private static MultiblockFace OUTPUT_POS;

    @Redirect(method="tickServer", at=@At(value="INVOKE",
            target="Lblusunrize/immersiveengineering/common/blocks/multiblocks/logic/mixer/MixerLogic;"+
                   "outputFluids(Lblusunrize/immersiveengineering/common/blocks/multiblocks/logic/mixer/MixerLogic$State;Z)Z"),
            remap=false, require=1, allow=1)
    private boolean exchange$dispatchFluid(MixerLogic logic, MixerLogic.State state, boolean found,
                                            IMultiblockContext<MixerLogic.State> context) {
        return LineTransfer.pushMixer(context, state, found, OUTPUT_POS);
    }
}
