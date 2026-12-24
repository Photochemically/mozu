package dev.expedition.bridge.mixin;

import com.mojang.datafixers.util.Either;
import dev.expedition.bridge.worldgen.CareerPiece;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.structure.pools.*;
import net.minecraft.world.level.levelgen.structure.templatesystem.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value=SinglePoolElement.class,remap=false)
public abstract class CareerPieceMixin implements CareerPiece {
    @Unique private String expedition$key;
    @Inject(method="<init>",at=@At("RETURN"),require=1,allow=1,remap=false)
    private void expedition$rememberCareer(Either<ResourceLocation,StructureTemplate> template,
            Holder<StructureProcessorList> processors,StructureTemplatePool.Projection projection,CallbackInfo info) {
        ResourceLocation key=template.left().orElse(null);
        expedition$key=key==null?"":key.toString();
    }
    @Override public String expedition$templateKey(){return expedition$key;}
    @Inject(method={"getSettings","m_207169_"},at=@At("RETURN"),require=1,allow=1,remap=false)
    private void expedition$farmSettings(net.minecraft.world.level.block.Rotation rotation,
            net.minecraft.world.level.levelgen.structure.BoundingBox box,boolean keep,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<StructurePlaceSettings> out){
        if("born_in_chaos_v1:mini_ferma".equals(expedition$key)&&dev.expedition.bridge.worldgen.TowerRouting.active())
            out.getReturnValue().addProcessor(dev.expedition.bridge.worldgen.FarmProcessor.INSTANCE);
    }
}
