package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.KayraSlices;
import dev.expedition.bridge.content.wda.TemplateDecor;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.*;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(value=StructureTemplate.class,remap=false)
public abstract class KayraSliceMixin {
    @Inject(method={"createEntityIgnoreException","m_74543_"},at=@At("HEAD"),require=1,allow=1,remap=false)
    private static void expedition$painting(ServerLevelAccessor region,CompoundTag copy,CallbackInfoReturnable<?> ci){
        TemplateDecor.beforeEntity(region,copy);
    }
    // Forge passes the template to the six-argument overload in both namespaces.
    @ModifyArg(method={"placeInWorld","m_230328_"}, index=4,require=1,allow=1,remap=false,
            at=@At(value="INVOKE",target="Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplate;processBlockInfos("
                    +"Lnet/minecraft/world/level/ServerLevelAccessor;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;"
                    +"Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructurePlaceSettings;Ljava/util/List;"
                    +"Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplate;)Ljava/util/List;"))
    private List<StructureBlockInfo> expedition$kayraSlice(ServerLevelAccessor region,BlockPos origin,BlockPos pivot,
            StructurePlaceSettings settings,List<StructureBlockInfo> blocks,StructureTemplate source){
        return KayraSlices.pick(region,origin,settings,blocks);
    }
}
