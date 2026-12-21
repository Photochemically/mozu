package dev.expedition.bridge.mixin;

import com.google.common.collect.ImmutableMap;
import dev.expedition.bridge.content.wda.TransportProbe;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.util.Map;

/** Observe only the branch where Create actually hands an item handler back to the world. */
@Pseudo
@Mixin(targets="com.simibubi.create.content.contraptions.MountedStorageManager",remap=false)
public abstract class CreateTransportPathMixin {
    @Shadow private Map<BlockPos,?> itemsBuilder;
    @Shadow private ImmutableMap<BlockPos,?> allItemStorages;
    @Unique private static final String HANDOFF="Lcom/simibubi/create/api/contraption/storage/item/MountedItemStorage;unmount(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/entity/BlockEntity;)V";
    @Inject(method="addBlock",at=@At("RETURN"),require=1,allow=1)
    private void expedition$mounted(Level level,BlockState state,BlockPos pos,BlockPos local,BlockEntity be,CallbackInfo ci){
        TransportProbe.mount(level,this,be,pos,local,itemsBuilder);
    }
    @Inject(method="unmount",at=@At(value="INVOKE",target=HANDOFF),require=1,allow=1)
    private void expedition$beforeLanding(Level level,StructureTemplate.StructureBlockInfo info,BlockPos pos,BlockEntity be,CallbackInfo ci){
        TransportProbe.land(level,this,info.pos(),pos,be,allItemStorages,false);
    }
    @Inject(method="unmount",at=@At(value="INVOKE",target=HANDOFF,shift=At.Shift.AFTER),require=1,allow=1)
    private void expedition$afterLanding(Level level,StructureTemplate.StructureBlockInfo info,BlockPos pos,BlockEntity be,CallbackInfo ci){
        TransportProbe.land(level,this,info.pos(),pos,be,allItemStorages,true);
    }
}
