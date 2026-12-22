package dev.expedition.bridge.mixin;

import dev.expedition.bridge.city.CitySpawnGuard;
import dev.expedition.bridge.city.CityNight.Step;
import dev.expedition.bridge.diagnostics.DimensionSpawnWatch;
import dev.expedition.bridge.diagnostics.PocketSpawnWatch;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.util.random.WeightedRandomList;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.chunk.ChunkGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Optional;

/**
 * Observes the natural spawner without changing any decision: a category attempt entering
 * the position search, the candidate-list roll (selected entity or empty roll), a selected
 * natural candidate before ground checks, and the actual vanilla results after Forge
 * listeners. Inactive watches short-circuit without sampling.
 */
@Mixin(value = NaturalSpawner.class, remap = false)
public abstract class NaturalSpawnObservationMixin {
    @Inject(method = {
            "spawnCategoryForPosition(Lnet/minecraft/world/entity/MobCategory;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/chunk/ChunkAccess;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/NaturalSpawner$SpawnPredicate;Lnet/minecraft/world/level/NaturalSpawner$AfterSpawnCallback;)V",
            "m_47038_(Lnet/minecraft/world/entity/MobCategory;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/chunk/ChunkAccess;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/NaturalSpawner$SpawnPredicate;Lnet/minecraft/world/level/NaturalSpawner$AfterSpawnCallback;)V"},
            at = @At("HEAD"), remap = false)
    private static void expedition$categoryAttempt(MobCategory category, ServerLevel level, ChunkAccess chunk,
            BlockPos pos, NaturalSpawner.SpawnPredicate predicate, NaturalSpawner.AfterSpawnCallback callback, CallbackInfo ci) {
        DimensionSpawnWatch.categoryAttempt(level, category, pos);
        CitySpawnGuard.observe(level,category,pos,Step.SEARCH);
    }

    @Inject(method = {
            "spawnCategoryForPosition(Lnet/minecraft/world/entity/MobCategory;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/chunk/ChunkAccess;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/NaturalSpawner$SpawnPredicate;Lnet/minecraft/world/level/NaturalSpawner$AfterSpawnCallback;)V",
            "m_47038_(Lnet/minecraft/world/entity/MobCategory;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/chunk/ChunkAccess;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/NaturalSpawner$SpawnPredicate;Lnet/minecraft/world/level/NaturalSpawner$AfterSpawnCallback;)V"},
            at = @At("RETURN"), remap = false)
    private static void expedition$categoryEnd(MobCategory category, ServerLevel level, ChunkAccess chunk,
            BlockPos pos, NaturalSpawner.SpawnPredicate predicate, NaturalSpawner.AfterSpawnCallback callback, CallbackInfo ci) {
        DimensionSpawnWatch.categoryEnd(level);
    }

    @Inject(method = {"getRandomSpawnMobAt", "m_220429_"}, at = @At("HEAD"), remap = false)
    private static void expedition$beforeSelection(ServerLevel level, StructureManager structures, ChunkGenerator generator,
            MobCategory category, RandomSource random, BlockPos pos,
            CallbackInfoReturnable<Optional<MobSpawnSettings.SpawnerData>> result) {
        DimensionSpawnWatch.beforeSelection(level, category, pos);
    }

    // Only the call nested inside getRandomSpawnMobAt supplies the draw. canSpawnMobAt
    // queries the list again to validate a group member, potentially at another position.
    @Inject(method = {"mobsAt", "m_220443_"}, at = @At("RETURN"), remap = false)
    private static void expedition$drawTable(ServerLevel level, StructureManager structures, ChunkGenerator generator,
            MobCategory category, BlockPos pos, Holder<Biome> biome,
            CallbackInfoReturnable<WeightedRandomList<MobSpawnSettings.SpawnerData>> result) {
        DimensionSpawnWatch.drawTable(level, category, pos, result.getReturnValue());
    }

    @Inject(method = {"getRandomSpawnMobAt", "m_220429_"}, at = @At("RETURN"), remap = false)
    private static void expedition$selected(ServerLevel level, StructureManager structures, ChunkGenerator generator,
            MobCategory category, RandomSource random, BlockPos pos,
            CallbackInfoReturnable<Optional<MobSpawnSettings.SpawnerData>> result) {
        DimensionSpawnWatch.selection(level, category, pos, result.getReturnValue());
        CitySpawnGuard.observe(level,category,pos,result.getReturnValue().isPresent()?Step.DRAW:Step.EMPTY_DRAW);
    }

    @Inject(method = {"isValidSpawnPostitionForType", "m_220421_"}, at = @At("HEAD"), remap = false)
    private static void expedition$candidate(ServerLevel level, MobCategory category, StructureManager structures,
            ChunkGenerator generator, MobSpawnSettings.SpawnerData candidate, BlockPos.MutableBlockPos pos,
            double distance, CallbackInfoReturnable<Boolean> result) {
        PocketSpawnWatch.candidate(level, candidate.type, pos);
        DimensionSpawnWatch.candidate(level, category, candidate.type, pos, distance);
    }

    @Inject(method = {"isValidSpawnPostitionForType", "m_220421_"}, at = @At("RETURN"), remap = false)
    private static void expedition$typeResult(ServerLevel level, MobCategory category, StructureManager structures,
            ChunkGenerator generator, MobSpawnSettings.SpawnerData candidate, BlockPos.MutableBlockPos pos,
            double distance, CallbackInfoReturnable<Boolean> result) {
        PocketSpawnWatch.typeResult(level, candidate.type, pos, result.getReturnValueZ());
        DimensionSpawnWatch.typeResult(level, candidate.type, pos, result.getReturnValueZ());
        CitySpawnGuard.observe(level,category,pos,result.getReturnValueZ()?Step.TYPE_PASS:Step.TYPE_FAIL);
    }

    @Inject(method = {"isValidPositionForMob", "m_46991_"}, at = @At("HEAD"), remap = false)
    private static void expedition$mob(ServerLevel level, Mob mob, double distance, CallbackInfoReturnable<Boolean> result) {
        PocketSpawnWatch.checkingMob(level, mob);
        DimensionSpawnWatch.checkingMob(level, mob, distance);
    }

    @Inject(method = {"isValidPositionForMob", "m_46991_"}, at = @At("RETURN"), remap = false)
    private static void expedition$positionResult(ServerLevel level, Mob mob, double distance, CallbackInfoReturnable<Boolean> result) {
        PocketSpawnWatch.positionResult(level, mob, result.getReturnValueZ());
        DimensionSpawnWatch.positionResult(level, mob, result.getReturnValueZ());
        CitySpawnGuard.observe(level,mob.getType().getCategory(),mob.blockPosition(),result.getReturnValueZ()?Step.MOB_PASS:Step.MOB_FAIL);
    }
}
