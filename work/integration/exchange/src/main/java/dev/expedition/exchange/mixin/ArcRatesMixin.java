package dev.expedition.exchange.mixin;

import dev.expedition.exchange.ArcBalance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

@Pseudo
@Mixin(targets="blusunrize.immersiveengineering.common.crafting.ArcRecyclingCalculator",remap=false)
abstract class ArcRatesMixin {
    @ModifyArgs(method="makeRecipe",at=@At(value="INVOKE",
            target="Lblusunrize/immersiveengineering/common/crafting/ArcRecyclingRecipe;<init>("+
                "Lnet/minecraft/resources/ResourceLocation;Ljava/util/function/Supplier;Ljava/util/List;"+
                "Lblusunrize/immersiveengineering/api/crafting/IngredientWithSize;II)V"),
            remap=false,require=1,allow=1)
    private void exchange$rates(Args args) {
        ArcBalance.balance(args);
    }
}
