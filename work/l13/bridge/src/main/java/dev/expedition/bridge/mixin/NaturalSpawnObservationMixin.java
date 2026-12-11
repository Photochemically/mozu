package dev.expedition.bridge.mixin;

import dev.expedition.bridge.diagnostics.PocketSpawnWatch;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.chunk.ChunkGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Observe a selected natural candidate before ground checks, and the actual vanilla results after Forge listeners. */
@Mixin(value = NaturalSpawner.class, remap = false)
public abstract class NaturalSpawnObservationMixin {
    @Inject(method = {"isValidSpawnPostitionForType", "m_220421_"}, at = @At("HEAD"), remap = false)
    private static void expedition$candidate(ServerLevel level, MobCategory category, StructureManager structures,
            ChunkGenerator generator, MobSpawnSettings.SpawnerData candidate, BlockPos.MutableBlockPos pos,
            double distance, CallbackInfoReturnable<Boolean> result) {
        PocketSpawnWatch.candidate(level, candidate.type, pos);
    }

    @Inject(method = {"isValidSpawnPostitionForType", "m_220421_"}, at = @At("RETURN"), remap = false)
    private static void expedition$typeResult(ServerLevel level, MobCategory category, StructureManager structures,
            ChunkGenerator generator, MobSpawnSettings.SpawnerData candidate, BlockPos.MutableBlockPos pos,
            double distance, CallbackInfoReturnable<Boolean> result) {
        PocketSpawnWatch.typeResult(level, candidate.type, pos, result.getReturnValueZ());
    }

    @Inject(method = {"isValidPositionForMob", "m_46991_"}, at = @At("HEAD"), remap = false)
    private static void expedition$mob(ServerLevel level, Mob mob, double distance, CallbackInfoReturnable<Boolean> result) {
        PocketSpawnWatch.checkingMob(level, mob);
    }

    @Inject(method = {"isValidPositionForMob", "m_46991_"}, at = @At("RETURN"), remap = false)
    private static void expedition$positionResult(ServerLevel level, Mob mob, double distance, CallbackInfoReturnable<Boolean> result) {
        PocketSpawnWatch.positionResult(level, mob, result.getReturnValueZ());
    }
}
