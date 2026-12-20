package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.GemFill;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootContext;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets="dev.shadowsoffire.apotheosis.adventure.loot.GemLootModifier",remap=false)
public abstract class GemAppendMixin {
    @Inject(method="doApply",at=@At(value="INVOKE",
            target="Lit/unimi/dsi/fastutil/objects/ObjectArrayList;add(Ljava/lang/Object;)Z",shift=At.Shift.AFTER),
            require=1,allow=1,remap=false)
    private void expedition$gemAdded(ObjectArrayList<ItemStack> loot,LootContext ctx,
                                     CallbackInfoReturnable<ObjectArrayList<ItemStack>> cir) {
        GemFill.appended(ctx,loot.get(loot.size()-1));
        dev.expedition.bridge.content.wda.ApoTrace.appended(loot.get(loot.size()-1),ctx,true);
    }
}
