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
    @Unique private boolean expedition$career;
    @Inject(method="<init>",at=@At("RETURN"),require=1,allow=1,remap=false)
    private void expedition$rememberCareer(Either<ResourceLocation,StructureTemplate> template,
            Holder<StructureProcessorList> processors,StructureTemplatePool.Projection projection,CallbackInfo info) {
        ResourceLocation key=template.left().orElse(null);
        expedition$career=key!=null && CareerPiece.matches(key.getNamespace(),key.getPath());
    }
    @Override public boolean expedition$isCareer(){return expedition$career;}
}
