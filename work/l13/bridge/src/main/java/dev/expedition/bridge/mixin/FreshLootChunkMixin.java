package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.NaturalBuildings;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The proto promotion constructor is disjoint from loading an existing full chunk. */
@Mixin(value=LevelChunk.class,remap=false)
abstract class FreshLootChunkMixin {
    @Inject(method="<init>(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/chunk/ProtoChunk;Lnet/minecraft/world/level/chunk/LevelChunk$PostLoadProcessor;)V",
            at=@At("RETURN"),require=1,allow=1,remap=false)
    private void expedition$freshLoot(ServerLevel level,ProtoChunk proto,LevelChunk.PostLoadProcessor post,CallbackInfo ci){
        NaturalBuildings.promoted(level,proto);
    }
}
