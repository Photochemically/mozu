package dev.expedition.bridge.mixin;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import java.nio.file.Path;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins the Mutant Monsters 8.0.8 signatures the P1 terrain guard relies on
 * (SPECIAL_MOB_COMPAT.md): SeismicWave.affectBlocks must take (Level, Entity) and return
 * void, and the wave must extend BlockPos so the mixin can read its own position. The same
 * jar is fingerprint-locked in scripts/bridge-dependencies.json.
 */
class SeismicWaveContractTest {

    private static ClassNode read(String jarPath, String owner) throws Exception {
        try (var jar = new ZipFile(jarPath)) {
            var entry = jar.getEntry(owner + ".class");
            assertNotNull(entry, owner);
            var node = new ClassNode();
            try (var in = jar.getInputStream(entry)) {
                new ClassReader(in).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            }
            return node;
        }
    }

    @Test void pinnedSeismicWaveShapeForTheTerrainGuard() throws Exception {
        var jar = Path.of("libs/mutantmonsters-8.0.8.jar").toString();
        var wave = read(jar, "fuzs/mutantmonsters/core/SeismicWave");
        assertTrue(wave.methods.stream().anyMatch(m -> m.name.equals("affectBlocks")
                        && m.desc.equals("(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;)V")),
                "affectBlocks(Level, Entity) is the guarded terrain entry point");
        assertEquals("net/minecraft/core/BlockPos", wave.superName, "the wave is its own position");
    }

    @Test void pinnedResurrectionAndMutantShapesForTheFamilyHandlers() throws Exception {
        var jar = Path.of("libs/mutantmonsters-8.0.8.jar").toString();
        var resurrection = read(jar, "fuzs/mutantmonsters/core/ZombieResurrection");
        assertTrue(resurrection.methods.stream().anyMatch(m -> m.name.equals("update")
                        && m.desc.equals("(Lfuzs/mutantmonsters/world/entity/mutant/MutantZombie;)Z")),
                "ZombieResurrection.update drives the capped summons");
        var zombie = read(jar, "fuzs/mutantmonsters/world/entity/mutant/MutantZombie");
        assertTrue(zombie.methods.stream().anyMatch(m -> m.name.equals("m_6153_")
                        && m.desc.equals("()V") && (m.access & Opcodes.ACC_PROTECTED) != 0),
                "tickDeath override carries the downed/revive cycle");
        var skeleton = read(jar, "fuzs/mutantmonsters/world/entity/mutant/MutantSkeleton");
        assertTrue(skeleton.methods.stream().anyMatch(m -> m.name.equals("m_6667_")
                        && m.desc.equals("(Lnet/minecraft/world/damagesource/DamageSource;)V")),
                "die override spawns the cosmetic body parts");
    }
}
