package dev.expedition.exchange.mixin;

import dev.expedition.exchange.PartContinuity;
import java.util.Map;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.LocalCapture;

@Pseudo
@Mixin(targets="net.silentchaos512.gear.gear.trait.EnchantmentTrait",remap=false)
abstract class TraitRebuildMixin {
    // The native list is complete here and the stack still contains the old entries.
    // No shared state between calls, players, logical sides or nested calculations.
    @Inject(method="setEnchantmentsOnGear(Lnet/minecraft/world/item/ItemStack;Ljava/util/Map;)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/nbt/ListTag;isEmpty()Z",remap=false),
            locals=LocalCapture.CAPTURE_FAILHARD,require=1,allow=1,remap=false)
    private static void exchange$rebuild(ItemStack gear, Map<?,?> enchantments, CallbackInfo ci, ListTag next) {
        PartContinuity.rebuild(gear.getTag(),next);
    }
}
