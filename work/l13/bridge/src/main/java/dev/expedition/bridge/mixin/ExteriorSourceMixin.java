package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.RawLoot;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.function.Consumer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(LootTable.class)
public abstract class ExteriorSourceMixin {
    @Inject(method={"getRandomItems(Lnet/minecraft/world/level/storage/loot/LootContext;)Lit/unimi/dsi/fastutil/objects/ObjectArrayList;","m_230922_(Lnet/minecraft/world/level/storage/loot/LootContext;)Lit/unimi/dsi/fastutil/objects/ObjectArrayList;"},at={
            @At(value="INVOKE",target="Lnet/minecraft/world/level/storage/loot/LootTable;getRandomItemsRaw(Lnet/minecraft/world/level/storage/loot/LootContext;Ljava/util/function/Consumer;)V"),
            @At(value="INVOKE",target="Lnet/minecraft/world/level/storage/loot/LootTable;m_79131_(Lnet/minecraft/world/level/storage/loot/LootContext;Ljava/util/function/Consumer;)V")},
            locals=LocalCapture.CAPTURE_FAILHARD,require=1,allow=1,remap=false)
    private void expedition$rawBegin(LootContext ctx,CallbackInfoReturnable<ObjectArrayList<ItemStack>> ci,
            ObjectArrayList<ItemStack> generated) {
        RawLoot.begin((LootTable)(Object)this,ctx,generated);
    }
    @Inject(method={"getRandomItemsRaw(Lnet/minecraft/world/level/storage/loot/LootContext;Ljava/util/function/Consumer;)V","m_79131_(Lnet/minecraft/world/level/storage/loot/LootContext;Ljava/util/function/Consumer;)V"},at=@At("HEAD"),require=1,allow=1,remap=false)
    private void expedition$childBegin(LootContext ctx,Consumer<ItemStack> output,CallbackInfo ci) {
        RawLoot.child((LootTable)(Object)this,ctx,true);
    }
    @Inject(method={"getRandomItemsRaw(Lnet/minecraft/world/level/storage/loot/LootContext;Ljava/util/function/Consumer;)V","m_79131_(Lnet/minecraft/world/level/storage/loot/LootContext;Ljava/util/function/Consumer;)V"},at=@At("RETURN"),require=1,remap=false)
    private void expedition$childEnd(LootContext ctx,Consumer<ItemStack> output,CallbackInfo ci) {
        RawLoot.child((LootTable)(Object)this,ctx,false);
    }
    @Inject(method={"getRandomItems(Lnet/minecraft/world/level/storage/loot/LootContext;)Lit/unimi/dsi/fastutil/objects/ObjectArrayList;","m_230922_(Lnet/minecraft/world/level/storage/loot/LootContext;)Lit/unimi/dsi/fastutil/objects/ObjectArrayList;"},
            at=@At(value="INVOKE",target="Lnet/minecraftforge/common/ForgeHooks;modifyLoot(Lnet/minecraft/resources/ResourceLocation;Lit/unimi/dsi/fastutil/objects/ObjectArrayList;Lnet/minecraft/world/level/storage/loot/LootContext;)Lit/unimi/dsi/fastutil/objects/ObjectArrayList;"),
            locals=LocalCapture.CAPTURE_FAILHARD,require=1,allow=1,remap=false)
    private void expedition$beforeModifiers(LootContext ctx,CallbackInfoReturnable<ObjectArrayList<ItemStack>> ci,
            ObjectArrayList<ItemStack> generated) {
        RawLoot.modifiers((LootTable)(Object)this,ctx,generated);
    }
    @Inject(method={"getRandomItems(Lnet/minecraft/world/level/storage/loot/LootContext;)Lit/unimi/dsi/fastutil/objects/ObjectArrayList;","m_230922_(Lnet/minecraft/world/level/storage/loot/LootContext;)Lit/unimi/dsi/fastutil/objects/ObjectArrayList;"},at=@At("RETURN"),require=1,allow=1,remap=false)
    private void expedition$sideResult(LootContext ctx,CallbackInfoReturnable<ObjectArrayList<ItemStack>> ci){
        dev.expedition.bridge.content.wda.NativeRewards.generated(ctx.getLevel(),(LootTable)(Object)this,ci.getReturnValue());
    }
}
