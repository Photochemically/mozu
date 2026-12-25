package dev.expedition.bridge.mixin;

import dev.expedition.bridge.domain.NaturalGenerationRules;
import dev.expedition.bridge.content.DungeonCatalogLoader;
import dev.expedition.bridge.worldgen.*;
import net.minecraft.core.*;
import net.minecraft.server.level.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value=ChunkGenerator.class,remap=false)
public abstract class NaturalStructureMixin {
    // ChunkEvent.Load.isNewChunk reports promotion to FULL, not when structures were chosen.
    @Inject(method={"createStructures","m_255037_"},at=@At("HEAD"),require=1,allow=1,remap=false)
    private void expedition$structurePass(RegistryAccess registries,ChunkGeneratorStructureState state,
            StructureManager manager,ChunkAccess chunk,StructureTemplateManager templates,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci){
        if(TowerRouting.active()&&chunk.getAllStarts().isEmpty())
            TowerRouting.structurePass(expedition$generationLevel(manager),chunk.getPos());
    }

    // Official development name and exact SRG production name; require one matching target, not two.
    @Inject(method={"tryGenerateStructure","m_223104_"},at=@At("HEAD"),cancellable=true,require=1,allow=1,remap=false)
    private void expedition$replaceNaturalStarts(StructureSet.StructureSelectionEntry entry,StructureManager manager,
            RegistryAccess registries,RandomState random,StructureTemplateManager templates,long seed,ChunkAccess chunk,
            ChunkPos pos,SectionPos section,CallbackInfoReturnable<Boolean> result) {
        if(!NaturalEntryConfig.enabled() && !TowerRouting.active())return;
        var level=expedition$generationLevel(manager);
        var key=entry.structure().unwrapKey();
        if(level!=null && key.isPresent() && TowerRouting.entries(level)) {
            var id=key.get().location();
            var dimension=level.dimension().location().toString();
            // The pair measures valid graves at the write site. Legacy production rules stay unchanged.
            if(!TowerRouting.paired(level.getServer()) && DungeonCatalogLoader.current().fields() && dev.expedition.bridge.domain.FieldTemplates.grave(
                    dimension,id.getNamespace(),id.getPath())) {
                result.setReturnValue(false);
                return;
            }
            if(!NaturalGenerationRules.deferred(dimension,id.getNamespace())
                    && NaturalGenerationRules.suppress(true,dimension,id.getNamespace(),id.getPath()))result.setReturnValue(false);
        }
    }

    // Only the one C1 jigsaw is eligible. Replace its local result before validity, reference
    // installation and before the audit of valid starts. The original weighted draw is never repeated.
    @ModifyVariable(method={"tryGenerateStructure","m_223104_"},at=@At("STORE"),index=15,require=1,allow=1,remap=false)
    private net.minecraft.world.level.levelgen.structure.StructureStart expedition$siteFarm(
            net.minecraft.world.level.levelgen.structure.StructureStart start,StructureSet.StructureSelectionEntry entry,
            StructureManager manager,RegistryAccess registries,RandomState random,StructureTemplateManager templates,
            long seed,ChunkAccess chunk,ChunkPos pos,SectionPos section){
        if(!TowerRouting.active()||!start.isValid()||!FarmSeparation.isFarm(entry))return start;
        var level=expedition$generationLevel(manager);
        if(level==null||!TowerRouting.settlements(level))return start;
        return FarmSeparation.fit(level,(ChunkGenerator)(Object)this,registries,random,templates,seed,chunk,pos,start);
    }

    // Only count valid starts, immediately before vanilla installs one. Neither failed
    // biome/terrain checks nor direct pocket generation ever reach this instruction.
    @Inject(method={"tryGenerateStructure","m_223104_"},at={
            @At(value="INVOKE",target="Lnet/minecraft/world/level/StructureManager;setStartForStructure(Lnet/minecraft/core/SectionPos;Lnet/minecraft/world/level/levelgen/structure/Structure;Lnet/minecraft/world/level/levelgen/structure/StructureStart;Lnet/minecraft/world/level/chunk/StructureAccess;)V"),
            @At(value="INVOKE",target="Lnet/minecraft/world/level/StructureManager;m_220516_(Lnet/minecraft/core/SectionPos;Lnet/minecraft/world/level/levelgen/structure/Structure;Lnet/minecraft/world/level/levelgen/structure/StructureStart;Lnet/minecraft/world/level/chunk/StructureAccess;)V")
    },cancellable=true,require=1,allow=1,remap=false)
    private void expedition$routeTower(StructureSet.StructureSelectionEntry entry,StructureManager manager,
            RegistryAccess registries,RandomState random,StructureTemplateManager templates,long seed,ChunkAccess chunk,
            ChunkPos pos,SectionPos section,CallbackInfoReturnable<Boolean> result) {
        boolean natural=NaturalEntryConfig.enabled();
        if(!natural && !TowerRouting.active())return;
        var level=expedition$generationLevel(manager);
        var key=entry.structure().unwrapKey();
        if(level==null || key.isEmpty())return;
        var id=key.get().location();
        // false would retry another member of the same weighted set and buff functional sites.
        // Only consume a *valid*, catalogued overworld WDA draw, without installing a start.
        var dimension=level.dimension().location().toString();
        if(NaturalGenerationRules.deferred(dimension,id.getNamespace())) {
            natural=TowerRouting.entries(level);
            var catalog=TowerRouting.catalog(level.getServer());
            boolean consumed=NaturalGenerationRules.consumeValidDraw(natural,dimension,id.getNamespace(),id.getPath(),catalog);
            if(consumed)result.setReturnValue(true);
            if(TowerRouting.active())TowerRouting.observeWda(level,id,pos,consumed,natural&&catalog.fields());
        } else if(TowerRouting.active() && TowerRouting.beforeWrite(level,id,pos))result.setReturnValue(false);
    }

    @Unique private static ServerLevel expedition$generationLevel(StructureManager manager) {
        var access=((StructureLevelAccess)manager).expedition$level();
        return access instanceof ServerLevel server?server:access instanceof WorldGenRegion region?region.getLevel():null;
    }
}
