package dev.expedition.bridge.diagnostics;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import java.util.List;
import java.util.Objects;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins the Forge and vanilla surfaces the dimension spawn observation relies on, without
 * bootstrapping a world: the PotentialSpawns and SpawnPlacementCheck event shapes, the
 * NaturalSpawner methods the mixin targets, the light readers used for evidence, and the
 * observation listener's read-only behavior.
 */
class DimensionSpawnHookContractTest {
    private ClassNode read(String owner) throws Exception {
        var node = new ClassNode();
        try (var in = Objects.requireNonNull(getClass().getClassLoader().getResourceAsStream(owner + ".class"), owner)) {
            new ClassReader(in).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        return node;
    }

    private static boolean hasMethod(ClassNode node, String name, String desc) {
        return node.methods.stream().anyMatch(m -> m.name.equals(name) && m.desc.equals(desc));
    }

    @Test void pinnedPotentialSpawnsSurface() throws Exception {
        var potential = read("net/minecraftforge/event/level/LevelEvent$PotentialSpawns");
        assertTrue(hasMethod(potential, "getMobCategory", "()Lnet/minecraft/world/entity/MobCategory;"),
                "PotentialSpawns.getMobCategory() must exist");
        assertTrue(hasMethod(potential, "getPos", "()Lnet/minecraft/core/BlockPos;"),
                "PotentialSpawns.getPos() must exist");
        assertTrue(hasMethod(potential, "getSpawnerDataList",
                        "()Ljava/util/List;"),
                "PotentialSpawns.getSpawnerDataList() must exist");
        var levelEvent = read("net/minecraftforge/event/level/LevelEvent");
        assertTrue(hasMethod(levelEvent, "getLevel", "()Lnet/minecraft/world/level/LevelAccessor;"),
                "LevelEvent.getLevel() must exist");
    }

    @Test void pinnedSpawnPlacementCheckSurface() throws Exception {
        var check = read("net/minecraftforge/event/entity/living/MobSpawnEvent$SpawnPlacementCheck");
        assertTrue(check.visibleAnnotations != null && check.visibleAnnotations.stream()
                        .anyMatch(a -> a.desc.equals("Lnet/minecraftforge/eventbus/api/Event$HasResult;")),
                "SpawnPlacementCheck must stay a HasResult event");
        assertTrue(hasMethod(check, "getDefaultResult", "()Z"),
                "SpawnPlacementCheck.getDefaultResult() must return the predicate result as boolean");
        assertTrue(hasMethod(check, "getSpawnType", "()Lnet/minecraft/world/entity/MobSpawnType;"),
                "SpawnPlacementCheck.getSpawnType() must exist");
        assertTrue(hasMethod(check, "getEntityType", "()Lnet/minecraft/world/entity/EntityType;"),
                "SpawnPlacementCheck.getEntityType() must exist");
        assertTrue(hasMethod(check, "getPos", "()Lnet/minecraft/core/BlockPos;"),
                "SpawnPlacementCheck.getPos() must exist");
    }

    @Test void pinnedNaturalSpawnerTargetsForTheMixin() throws Exception {
        var spawner = read("net/minecraft/world/level/NaturalSpawner");
        var chunk = spawner.methods.stream().filter(m -> m.name.equals("spawnCategoryForChunk")).findFirst().orElseThrow();
        var calls = java.util.stream.StreamSupport.stream(chunk.instructions.spliterator(), false)
                .filter(MethodInsnNode.class::isInstance).map(MethodInsnNode.class::cast)
                .filter(c -> c.name.equals("spawnCategoryForPosition")).toList();
        assertEquals(1, calls.size());
        var descriptor = calls.get(0).desc;
        assertEquals(6, org.objectweb.asm.Type.getArgumentTypes(descriptor).length);
        var mixin = read("dev/expedition/bridge/mixin/NaturalSpawnObservationMixin");
        for (String name : List.of("expedition$categoryAttempt", "expedition$categoryEnd")) {
            var hook = mixin.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow();
            var annotation = hook.visibleAnnotations.stream().filter(a -> a.desc.endsWith("/Inject;")).findFirst().orElseThrow();
            assertTrue(annotation.values.toString().contains("spawnCategoryForPosition" + descriptor));
        }
        assertTrue(hasMethod(spawner, "getRandomSpawnMobAt",
                        "(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/StructureManager;"
                                + "Lnet/minecraft/world/level/chunk/ChunkGenerator;Lnet/minecraft/world/entity/MobCategory;"
                                + "Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;)Ljava/util/Optional;"),
                "getRandomSpawnMobAt must exist (selection hook)");
        assertTrue(hasMethod(spawner, "isValidSpawnPostitionForType",
                        "(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/MobCategory;"
                                + "Lnet/minecraft/world/level/StructureManager;Lnet/minecraft/world/level/chunk/ChunkGenerator;"
                                + "Lnet/minecraft/world/level/biome/MobSpawnSettings$SpawnerData;"
                                + "Lnet/minecraft/core/BlockPos$MutableBlockPos;D)Z"),
                "isValidSpawnPostitionForType must keep the candidate-stage signature");
        assertTrue(hasMethod(spawner, "isValidPositionForMob",
                        "(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/Mob;D)Z"),
                "isValidPositionForMob must keep the mob-stage signature");
    }

    @Test void pinnedLightReadersForEvidence() throws Exception {
        var access = read("net/minecraft/world/level/LevelReader");
        assertTrue(hasMethod(access, "getMaxLocalRawBrightness", "(Lnet/minecraft/core/BlockPos;)I"),
                "LevelReader.getMaxLocalRawBrightness must exist");
        assertTrue(hasMethod(access, "canSeeSkyFromBelowWater", "(Lnet/minecraft/core/BlockPos;)Z"),
                "LevelReader.canSeeSkyFromBelowWater must exist");
        assertTrue(hasMethod(access, "getBiome",
                "(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/core/Holder;"),
                "LevelReader.getBiome must exist");
    }

    @Test void finalTableIsQueriedForBothDrawingAndValidation() throws Exception {
        var spawner = read("net/minecraft/world/level/NaturalSpawner");
        for (String name : List.of("getRandomSpawnMobAt", "canSpawnMobAt", "mobsAt")) {
            var method = spawner.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow();
            var calls = new java.util.ArrayList<String>();
            for (var insn : method.instructions) if (insn instanceof MethodInsnNode call) calls.add(call.name);
            if (name.equals("mobsAt")) assertTrue(calls.contains("getPotentialSpawns"));
            else {
                assertTrue(calls.contains("mobsAt"));
                assertTrue(calls.indexOf("mobsAt") < calls.indexOf(name.equals("canSpawnMobAt") ? "contains" : "getRandom"));
            }
        }
    }

    @Test void observationDoesNotModifyListsVotesOrDrawAgain() throws Exception {
        for (var type : List.of("DimensionSpawnWatch", "DimensionSpawnWatch$DimensionSpawnEvents")) {
            var node = read("dev/expedition/bridge/diagnostics/" + type);
            for (var method : node.methods) for (var insn : method.instructions) {
                if (insn instanceof MethodInsnNode call)
                    assertFalse(List.of("addSpawnerData", "removeSpawnerData", "setResult", "setCanceled",
                            "setSpawnCancelled", "getRandom", "getPotentialSpawns").contains(call.name), call.name);
            }
        }
    }

    @Test void mixinInjectsPinTheObservationPoints() throws Exception {
        var mixin = read("dev/expedition/bridge/mixin/NaturalSpawnObservationMixin");
        var injected = mixin.methods.stream().filter(m -> m.name.startsWith("expedition$")).toList();
        assertEquals(9, injected.size());
        for (var method : injected) {
            var inject = method.visibleAnnotations.stream()
                    .filter(a -> a.desc.equals("Lorg/spongepowered/asm/mixin/injection/Inject;")).findFirst();
            assertTrue(inject.isPresent(), method.name + " must carry @Inject");
        }
        var names = injected.stream().map(m -> m.name).toList();
        assertTrue(names.containsAll(List.of("expedition$categoryAttempt", "expedition$categoryEnd", "expedition$beforeSelection", "expedition$drawTable", "expedition$selected")),
                "new category-attempt and selection injects must exist");
    }
}
