package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.TechSupplyPilot;
import dev.expedition.bridge.content.wda.GemFill;
import dev.expedition.bridge.content.wda.ExteriorFill;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootContext;
import org.spongepowered.asm.mixin.injection.callback.LocalCapture;
import net.minecraft.world.Container;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LootTable.class)
public abstract class TechSupplyFillMixin {
    @Inject(method={"fill","m_287188_"},at={
            @At(value="INVOKE",target="Lnet/minecraft/world/level/storage/loot/LootTable;getRandomItems(Lnet/minecraft/world/level/storage/loot/LootContext;)Lit/unimi/dsi/fastutil/objects/ObjectArrayList;"),
            @At(value="INVOKE",target="Lnet/minecraft/world/level/storage/loot/LootTable;m_230922_(Lnet/minecraft/world/level/storage/loot/LootContext;)Lit/unimi/dsi/fastutil/objects/ObjectArrayList;")},
            locals=LocalCapture.CAPTURE_FAILHARD,require=1,allow=1,remap=false)
    private void expedition$beginRoll(Container box,LootParams params,long seed,CallbackInfo ci,LootContext context) {
        dev.expedition.bridge.content.wda.ApoTrace.begin(box,(LootTable)(Object)this,seed,context);
    }

    @Inject(method={"fill","m_287188_"},at=@At(value="INVOKE",target="Ljava/util/List;size()I",ordinal=0),
            locals=LocalCapture.CAPTURE_FAILHARD,require=1,allow=1,remap=false)
    private void expedition$gemBefore(Container container,LootParams params,long seed,CallbackInfo ci,
                                     LootContext context,ObjectArrayList<ItemStack> generated) {
        GemFill.before(container,(LootTable)(Object)this,seed,context,generated);
        ExteriorFill.before(container,(LootTable)(Object)this,seed,context,generated);
    }

    @Inject(method={"fill","m_287188_"},at=@At(value="INVOKE",
            target="Lit/unimi/dsi/fastutil/objects/ObjectArrayList;iterator()Lit/unimi/dsi/fastutil/objects/ObjectListIterator;"),
            locals=LocalCapture.CAPTURE_FAILHARD,require=1,allow=1,remap=false)
    private void expedition$prioritize(Container container,LootParams params,long seed,CallbackInfo ci,
                                     LootContext context,ObjectArrayList<ItemStack> generated,
                                     net.minecraft.util.RandomSource random,java.util.List<Integer> slots) {
        ExteriorFill.prioritize(container,context,generated,slots.size());
    }

    @Inject(method={"fill","m_287188_"},at=@At(value="INVOKE",target="Lorg/slf4j/Logger;warn(Ljava/lang/String;)V"),
            locals=LocalCapture.CAPTURE_FAILHARD,require=1,allow=1,remap=false)
    private void expedition$overflow(Container container,LootParams params,long seed,CallbackInfo ci,LootContext context) {
        ExteriorFill.overflow(container,context);
    }

    @Inject(method={"fill","m_287188_"},at=@At("RETURN"),locals=LocalCapture.CAPTURE_FAILHARD,require=2,remap=false)
    private void expedition$techSupply(Container container,LootParams params,long seed,CallbackInfo ci,LootContext context) {
        ExteriorFill.after(container,context);
        GemFill.after(container,context);
        TechSupplyPilot.afterFill(container,(LootTable)(Object)this);
    }
}
