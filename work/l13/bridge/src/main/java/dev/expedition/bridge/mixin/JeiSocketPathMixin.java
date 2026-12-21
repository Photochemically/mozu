package dev.expedition.bridge.mixin;

import net.minecraft.world.item.crafting.SmithingRecipe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The dynamic recipe has no fixed base or output. JEI's vanilla preview assembles
 * with an empty base. Leave the native gem information page and game recipes alone. */
@Pseudo
@Mixin(targets="mezz.jei.library.plugins.vanilla.anvil.SmithingRecipeCategory",remap=false)
public abstract class JeiSocketPathMixin {
    @Inject(method="isHandled(Lnet/minecraft/world/item/crafting/SmithingRecipe;)Z",
            at=@At("HEAD"),cancellable=true,require=0)
    private void expedition$dynamicSocketPreview(SmithingRecipe recipe,CallbackInfoReturnable<Boolean> cir){
        if(recipe!=null && recipe.getClass().getName().equals("dev.shadowsoffire.apotheosis.adventure.socket.SocketingRecipe")
                && "apotheosis:socketing".equals(recipe.getId().toString()))
            cir.setReturnValue(false);
    }
}
