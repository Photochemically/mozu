package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.ApoTrace;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootContext;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets="dev.shadowsoffire.apotheosis.adventure.loot.AffixConvertLootModifier",remap=false)
public abstract class AffixConversionMixin {
    @Inject(method="doApply",at=@At("HEAD"),require=1,allow=1,remap=false)
    private void expedition$conversionStart(ObjectArrayList<ItemStack> loot,LootContext ctx,
            CallbackInfoReturnable<ObjectArrayList<ItemStack>> cir) {
        ApoTrace.original(loot,ctx);
    }
    @Inject(method="doApply",at=@At("RETURN"),require=1,remap=false)
    private void expedition$conversionEnd(ObjectArrayList<ItemStack> loot,LootContext ctx,
            CallbackInfoReturnable<ObjectArrayList<ItemStack>> cir) {
        ApoTrace.converted(loot,ctx);
    }
}
