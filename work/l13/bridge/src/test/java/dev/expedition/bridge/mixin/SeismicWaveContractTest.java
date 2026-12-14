package dev.expedition.bridge.mixin;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;
import java.util.*;
import dev.expedition.bridge.domain.EnvironmentDestructionPolicy;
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

    private static MethodNode method(ClassNode owner,String name) {
        return owner.methods.stream().filter(m->m.name.equals(name)).findFirst().orElseThrow();
    }
    private static List<MethodInsnNode> calls(MethodNode method) {
        return Arrays.stream(method.instructions.toArray()).filter(MethodInsnNode.class::isInstance)
                .map(MethodInsnNode.class::cast).toList();
    }

    // Verify the production SRG hook against the exact owner, method and descriptor. Also
    // pin the number of injection sites so an added native spawn cannot silently escape.
    private static void redirect(String hook,MethodNode target,String name,int count) throws Exception {
        var m=calls(target).stream().filter(call->call.name.equals(name)).toList();
        assertEquals(count,m.size(),name);
        String site="L"+m.get(0).owner+";"+name+m.get(0).desc;
        assertTrue(m.stream().allMatch(i->site.equals("L"+i.owner+";"+i.name+i.desc)));
        var node=readOwn(hook);
        var redirects=node.methods.stream().filter(h->h.visibleAnnotations!=null)
                .flatMap(h->h.visibleAnnotations.stream()).filter(a->a.desc.endsWith("/Redirect;")).toList();
        assertTrue(redirects.stream().anyMatch(a->{
            var at=(AnnotationNode)a.values.get(a.values.indexOf("at")+1);
            return at.values.contains(site);
        }),hook+" missing "+site);
        assertTrue(java.nio.file.Files.readString(Path.of("src/main/resources/expedition_bridge.mixins.json")).contains("\""+hook+"\""));
    }

    /** Same pinning for the P2 cancel guards, which inject at the native removal calls. */
    private static void inject(String hook,MethodNode target,String name,int count) throws Exception {
        var m=calls(target).stream().filter(call->call.name.equals(name)).toList();
        assertEquals(count,m.size(),name);
        String site="L"+m.get(0).owner+";"+name+m.get(0).desc;
        assertTrue(m.stream().allMatch(i->site.equals("L"+i.owner+";"+i.name+i.desc)));
        var node=readOwn(hook);
        var injects=node.methods.stream().filter(h->h.visibleAnnotations!=null)
                .flatMap(h->h.visibleAnnotations.stream()).filter(a->a.desc.endsWith("/Inject;")).toList();
        assertTrue(injects.stream().anyMatch(a->{
            var at=a.values.get(a.values.indexOf("at")+1);
            if(at instanceof List<?> list)return list.stream().anyMatch(e->((AnnotationNode)e).values.contains(site));
            return ((AnnotationNode)at).values.contains(site);
        }),hook+" missing "+site);
        assertTrue(java.nio.file.Files.readString(Path.of("src/main/resources/expedition_bridge.mixins.json")).contains("\""+hook+"\""));
    }

    private static ClassNode readOwn(String hook) throws Exception {
        var node=new ClassNode();
        try(var in=SeismicWaveContractTest.class.getResourceAsStream("/dev/expedition/bridge/mixin/"+hook+".class")) {
            new ClassReader(Objects.requireNonNull(in)).accept(node,0);
        }
        return node;
    }

    @Test void seismicLeavesPlayersVanillaAndGuardsBothTouchedCells() {
        for(boolean below:List.of(false,true))for(boolean above:List.of(false,true)) {
            assertFalse(EnvironmentDestructionPolicy.blockMonsterWave(false,below,above));
            assertEquals(below||above,EnvironmentDestructionPolicy.blockMonsterWave(true,below,above));
        }
    }

    @Test void protectWritesButRetainTheParticlePath() throws Exception {
        var jar="libs/mutantmonsters-8.0.8.jar";
        var method=method(read(jar,"fuzs/mutantmonsters/core/SeismicWave"),"affectBlocks");
        redirect("SeismicWaveGuardMixin",method,"m_46207_",1);
        redirect("SeismicWaveGuardMixin",method,"m_141947_",1);
        var all=calls(method);
        var rule=all.stream().filter(i->i.name.equals("m_46207_")).findFirst().orElseThrow();
        var branch=rule.getNext();
        assertEquals(Opcodes.IFEQ,branch.getOpcode());
        var end=((JumpInsnNode)branch).label;
        var writes=Set.of("m_46597_","m_46961_","m_7471_","onBlockCaughtFire");
        var guarded=all.stream().filter(i->writes.contains(i.name)).toList();
        assertEquals(4,guarded.size());
        assertTrue(guarded.stream().allMatch(i->method.instructions.indexOf(i)>method.instructions.indexOf(branch)
                && method.instructions.indexOf(i)<method.instructions.indexOf(end)));
        assertTrue(all.stream().anyMatch(i->i.owner.endsWith("S2CSeismicWaveFluidParticlesMessage")
                && method.instructions.indexOf(i)>method.instructions.indexOf(end)));
        redirect("ResurrectionFamilyMixin",method(read(jar,"fuzs/mutantmonsters/core/ZombieResurrection"),
                "update"),"m_7967_",1);
    }

    @Test void pinnedDeathHasEighteenAttemptsAndInteractiveDamagingParts() throws Exception {
        var jar="libs/mutantmonsters-8.0.8.jar";
        var death=method(read(jar,"fuzs/mutantmonsters/world/entity/mutant/MutantSkeleton"),"m_6667_");
        assertTrue(Arrays.stream(death.instructions.toArray()).anyMatch(i->i instanceof IntInsnNode n
                && n.operand==18 && i.getNext().getOpcode()==Opcodes.IF_ICMPGE));
        assertTrue(calls(death).stream().anyMatch(i->i.name.equals("m_7967_")));
        var parts=read(jar,"fuzs/mutantmonsters/world/entity/MutantSkeletonBodyPart");
        assertTrue(calls(method(parts,"m_8119_")).stream().anyMatch(i->i.name.equals("m_6469_")));
        assertTrue(calls(method(parts,"m_6096_")).stream().anyMatch(i->i.name.equals("getItemPartLootTableId")));
        assertTrue(calls(method(parts,"m_6096_")).stream().anyMatch(i->i.name.equals("m_19983_")));
    }

    @Test void pinnedBicProceduresUseTheParentParameterForBothCallsAndDiscard() throws Exception {
        String jar=System.getenv("MOZU_BIC_JAR");
        if(jar==null || jar.isBlank())return; // same optional bytecode fixture as BonescallerPhaseContractTest
        for(boolean phantom:List.of(true,false)) {
            String proc=phantom?"PhantomCreeperKoghdaSushchnostRanienaProcedure":"SiameseskeletonsticProcedure";
            var execute=method(read(jar,"net/mcreator/borninchaosv/procedures/"+proc),"execute");
            assertEquals("(Lnet/minecraft/world/level/LevelAccessor;DDDLnet/minecraft/world/entity/Entity;"
                    +(phantom?"Lnet/minecraft/world/entity/Entity;":"")+")V",execute.desc);
            redirect((phantom?"Phantom":"Siamese")+"FamilyMixin",execute,"m_262496_",2);
            var discard=calls(execute).stream().filter(c->c.name.equals("m_146870_")).findFirst().orElseThrow();
            assertEquals(7,((VarInsnNode)discard.getPrevious()).var);
            assertEquals(2,calls(execute).stream().filter(c->c.name.equals("m_262496_")
                    && execute.instructions.indexOf(c)<execute.instructions.indexOf(discard)).count());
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
                "die override spawns hazardous body parts");
    }

    @Test void pinnedEndermanCloneAndTeleportShapesForTheP2Guards() throws Exception {
        var jar = Path.of("libs/mutantmonsters-8.0.8.jar").toString();
        var cloneGoal = read(jar, "fuzs/mutantmonsters/world/entity/mutant/MutantEnderman$CloneGoal");
        var createClone = method(cloneGoal, "createClone");
        assertEquals("(DDD)V", createClone.desc);
        var names=calls(createClone).stream().map(m->m.name).toList();
        assertTrue(names.indexOf("setCloner")>=0 && names.indexOf("setCloner")<names.indexOf("add"));
        assertTrue(names.indexOf("add")<names.indexOf("teleportTo") && names.indexOf("teleportTo")<names.indexOf("m_20359_")
                && names.indexOf("m_20359_")<names.indexOf("m_7967_"));
        inject("EndersoulCloneFamilyMixin",createClone,"add",1);
        var start=method(cloneGoal,"m_8056_");
        assertEquals(2,calls(start).stream().filter(c->c.name.equals("createClone")).count());
        assertTrue(Arrays.stream(start.instructions.toArray()).anyMatch(i->i instanceof IntInsnNode n
                && n.operand==7 && n.getNext().getOpcode()==Opcodes.IF_ICMPGE));
        var util=method(read(jar,"fuzs/mutantmonsters/util/EntityUtil"),"teleportTo");
        assertEquals("(Lnet/minecraft/world/entity/Mob;DDD)Z",util.desc);
        assertTrue(method(readOwn("EndermanTeleportGuardMixin"),"expedition$teleport").desc
                .endsWith("DDDLorg/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable;)V"));
        var root=read(jar,"fuzs/mutantmonsters/world/entity/mutant/MutantEnderman");
        assertFalse(root.methods.stream().anyMatch(m->m.name.equals("m_6095_")),"no getType morph");
        var move=calls(method(root,"teleportToPosition")).stream().map(m->m.name).toList();
        assertTrue(move.containsAll(List.of("isClone","teleportTo","setTeleportPosition")));
        var goal=read(jar,root.name+"$TeleportGoal");
        assertTrue(calls(method(goal,"lambda$start$0")).stream().anyMatch(m->m.name.equals("m_6034_")));
        assertTrue(calls(method(goal,"lambda$stop$1")).stream().anyMatch(m->m.name.equals("m_6021_")));
        redirect("EndermanGoalMixin",method(goal,"m_8056_"),"m_6034_",1);
        redirect("EndermanSmashMixin",method(read(jar,root.name+"$TeleSmashGoal"),"m_8037_"),"m_6021_",1);
        var clone=read(jar,"fuzs/mutantmonsters/world/entity/EndersoulClone");
        assertTrue(calls(method(clone,"teleportToEntity")).stream().anyMatch(m->m.name.equals("teleportTo")));
        assertTrue(Arrays.stream(method(clone,"m_20086_").instructions.toArray()).anyMatch(i->
                i instanceof FieldInsnNode n && n.name.equals("cloner") && n.getNext().getOpcode()==Opcodes.IFNONNULL));
    }

    @Test void pinnedBicSpiritVanishAndBurnProcedures() throws Exception {
        String jar = System.getenv("MOZU_BIC_JAR");
        if (jar == null || jar.isBlank()) return; // same optional bytecode fixture as BonescallerPhaseContractTest
        var nightmare = method(read(jar, "net/mcreator/borninchaosv/procedures/NightmareStalkerGonProcedure"), "execute");
        inject("NightmareVanishGuardMixin", nightmare, "m_146870_", 1);
        var spirit = method(read(jar, "net/mcreator/borninchaosv/procedures/SpiritGonProcedure"), "execute");
        inject("SpiritVanishGuardMixin", spirit, "m_146870_", 1);
        var burn = method(read(jar, "net/mcreator/borninchaosv/procedures/RestlessSpiritPriObnovlieniiTaktaSushchnostiProcedure"), "execute");
        inject("SpiritBurnGuardMixin", burn, "m_20254_", 1);
    }
}
