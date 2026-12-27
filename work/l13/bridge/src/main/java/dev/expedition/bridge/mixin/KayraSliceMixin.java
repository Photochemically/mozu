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
public abstract class KayraSliceMixin implements KayraSlices.Source {
    // Other mods can widen the field before Mixin runs. A @Shadow alias then
    // aborts startup. Read it once per keep from inside the transformed owner,
    // where both private and widened fields are accessible without setAccessible.
    @Override public List<StructureBlockInfo> expedition$keepPalette(){
        try {
            java.lang.reflect.Field field;
            try { field=StructureTemplate.class.getDeclaredField("f_74482_"); }
            catch(NoSuchFieldException named){ field=StructureTemplate.class.getDeclaredField("palettes"); }
            if(field.get(this) instanceof List<?> values && values.size()==1
                    && values.get(0) instanceof StructureTemplate.Palette palette)return palette.blocks();
            throw new IllegalStateException("Expected a single keep palette");
        } catch(ReflectiveOperationException ex){
            throw new IllegalStateException("Cannot read keep palette",ex);
        }
    }

    @Inject(method={"createEntityIgnoreException","m_74543_"},at=@At("HEAD"),require=1,allow=1,remap=false)
    private static void expedition$painting(ServerLevelAccessor region,CompoundTag copy,CallbackInfoReturnable<?> ci){
        TemplateDecor.beforeEntity(region,copy);
    }
    // Keep the original empty-template test (a clipped chunk can contain only entities).
    // Narrow the local BEFORE vanilla sizes its three scratch arrays, not just at processBlockInfos.
    @ModifyVariable(method={"placeInWorld","m_230328_"},ordinal=0,require=1,allow=1,remap=false,
            at=@At(value="INVOKE",target="Ljava/util/List;isEmpty()Z",ordinal=1,shift=At.Shift.AFTER))
    private List<StructureBlockInfo> expedition$kayraSlice(List<StructureBlockInfo> blocks,
            ServerLevelAccessor region,BlockPos origin,BlockPos pivot,StructurePlaceSettings settings,
            net.minecraft.util.RandomSource random,int flags){
        return KayraSlices.pick(region,origin,settings,blocks);
    }
}
