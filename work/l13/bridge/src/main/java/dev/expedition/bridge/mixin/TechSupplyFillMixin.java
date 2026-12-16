package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.TechSupplyPilot;
import net.minecraft.world.Container;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LootTable.class)
public abstract class TechSupplyFillMixin {
    @Inject(method={"fill","m_287188_"},at=@At("RETURN"),require=1,remap=false)
    private void expedition$techSupply(Container container,LootParams params,long seed,CallbackInfo ci) {
        TechSupplyPilot.afterFill(container,(LootTable)(Object)this);
    }
}
