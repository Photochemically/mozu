package dev.expedition.bridge.mixin;

import dev.expedition.bridge.worldgen.*;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.pools.*;
import net.minecraftforge.server.ServerLifecycleHooks;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import java.util.List;

/** Filter the per-placement copy only. Never remove registered professions or mutate a shared pool. */
@Mixin(targets="net.minecraft.world.level.levelgen.structure.pools.JigsawPlacement$Placer",remap=false)
public abstract class CareerVillageMixin {
    @Shadow(aliases={"f_210317_"},remap=false) @Final private ChunkGenerator chunkGenerator;
    @Group(name="expeditionCareers",min=2,max=2)
    @Redirect(method={"tryPlacingChildren","m_227264_"},at=@At(value="INVOKE",
            target="Lnet/minecraft/world/level/levelgen/structure/pools/StructureTemplatePool;getShuffledTemplates(Lnet/minecraft/util/RandomSource;)Ljava/util/List;"),
            require=0,allow=2,remap=false)
    private List<StructurePoolElement> expedition$shuffleNamed(StructureTemplatePool pool,RandomSource random) {
        return expedition$careers(pool.getShuffledTemplates(random));
    }
    @Group(name="expeditionCareers",min=2,max=2)
    @Redirect(method={"tryPlacingChildren","m_227264_"},at=@At(value="INVOKE",
            target="Lnet/minecraft/world/level/levelgen/structure/pools/StructureTemplatePool;m_227362_(Lnet/minecraft/util/RandomSource;)Ljava/util/List;"),
            require=0,allow=2,remap=false)
    private List<StructurePoolElement> expedition$shuffleSrg(StructureTemplatePool pool,RandomSource random) {
        return expedition$careers(pool.getShuffledTemplates(random));
    }
    @Unique private List<StructurePoolElement> expedition$careers(List<StructurePoolElement> shuffled) {
        if(!NaturalEntryConfig.enabled() && !TowerRouting.active())return shuffled;
        var server=ServerLifecycleHooks.getCurrentServer();
        if(server==null||server.overworld()==null||server.overworld().getChunkSource().getGenerator()!=chunkGenerator)return shuffled;
        boolean compare=TowerRouting.paired(server);
        boolean filter=TowerRouting.placing(server)&&TowerRouting.catalog(server).fields();
        if(!compare&&!filter)return shuffled;
        int offered=0;
        for(var piece:shuffled)if(piece instanceof CareerPiece c && c.expedition$isCareer())offered++;
        if(offered==0)return shuffled;
        if(compare)TowerRouting.careers(server,offered,filter?offered:0);
        if(!filter)return shuffled;
        var copy=new java.util.ArrayList<>(shuffled);
        copy.removeIf(e->e instanceof CareerPiece c && c.expedition$isCareer());
        return copy;
    }
}
