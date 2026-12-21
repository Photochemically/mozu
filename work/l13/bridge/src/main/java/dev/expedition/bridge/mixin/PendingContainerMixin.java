package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.WdaBuildQueue;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RandomizableContainerBlockEntity.class)
abstract class PendingContainerMixin {
    // After the pending-table null check, before advancement triggers, clearing or any loot roll.
    @Inject(method={"unpackLootTable","m_59640_"},at=@At(value="JUMP",opcode=Opcodes.IFNULL,
            ordinal=0,shift=At.Shift.AFTER),cancellable=true,require=1,allow=1,remap=false)
    private void expedition$deferOpening(Player player,CallbackInfo ci) {
        var box=(RandomizableContainerBlockEntity)(Object)this;
        if(WdaBuildQueue.INSTANCE.deferOpening(box.getLevel(),box.getBlockPos())
                || dev.expedition.bridge.content.wda.ExteriorIntegrity.replaying(box))ci.cancel();
    }
}
