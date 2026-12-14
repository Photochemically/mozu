package dev.expedition.bridge.portal;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins the Forge event surface and vanilla APIs the instance-wide monster
 * environment protection relies on, without bootstrapping a Minecraft world.
 */
class EnvironmentProtectionContractTest {
    private ClassNode read(String owner) throws Exception {
        var n=new ClassNode();
        try(var in=Objects.requireNonNull(getClass().getClassLoader().getResourceAsStream(owner+".class"),owner)) {
            new ClassReader(in).accept(n,ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);
        }
        return n;
    }

    @Test void pinnedForgeEventsAndVanillaApiSurface() throws Exception {
        // EntityMobGriefingEvent is result-based (ALLOW/DEFAULT/DENY), not cancelable.
        var griefing=read("net/minecraftforge/event/entity/EntityMobGriefingEvent");
        assertTrue(griefing.visibleAnnotations.stream().anyMatch(a->a.desc.equals("Lnet/minecraftforge/eventbus/api/Event$HasResult;")),
                "EntityMobGriefingEvent must stay a HasResult event");
        var entityEvent=read("net/minecraftforge/event/entity/EntityEvent");
        assertTrue(entityEvent.methods.stream().anyMatch(m->m.name.equals("getEntity")&&m.desc.equals("()Lnet/minecraft/world/entity/Entity;")),
                "EntityEvent.getEntity() accessor must exist");

        // LivingDestroyBlockEvent is cancelable and exposes the position.
        var living=read("net/minecraftforge/event/entity/living/LivingDestroyBlockEvent");
        assertTrue(living.visibleAnnotations.stream().anyMatch(a->a.desc.equals("Lnet/minecraftforge/eventbus/api/Cancelable;")));
        assertTrue(living.methods.stream().anyMatch(m->m.name.equals("getPos")&&m.desc.equals("()Lnet/minecraft/core/BlockPos;")));

        // ExplosionEvent.Detonate exposes the affected block list we strip.
        var detonate=read("net/minecraftforge/event/level/ExplosionEvent$Detonate");
        assertTrue(detonate.methods.stream().anyMatch(m->m.name.equals("getAffectedBlocks")&&m.desc.equals("()Ljava/util/List;")));

        // Vanilla attribution surface used by the classification branch.
        var explosion=read("net/minecraft/world/level/Explosion");
        assertTrue(explosion.methods.stream().anyMatch(m->m.name.equals("getExploder")&&m.desc.equals("()Lnet/minecraft/world/entity/Entity;")),
                "Explosion.getExploder() must exist");
        assertTrue(explosion.methods.stream().anyMatch(m->m.name.equals("getPosition")&&m.desc.equals("()Lnet/minecraft/world/phys/Vec3;")));
        var tnt=read("net/minecraft/world/entity/item/PrimedTnt");
        assertTrue(tnt.methods.stream().anyMatch(m->m.name.equals("getOwner")&&m.desc.equals("()Lnet/minecraft/world/entity/LivingEntity;")),
                "PrimedTnt.getOwner() must exist");
    }

    @Test void pinnedListenerSurfaceAndAttributionPath() throws Exception {
        var listener=read("dev/expedition/bridge/portal/EnvironmentProtectionEvents");
        // The three handlers exist, are subscribed, and the mob-griefing one reads the entity.
        for(var sig:List.of("(Lnet/minecraftforge/event/entity/EntityMobGriefingEvent;)V",
                "(Lnet/minecraftforge/event/level/ExplosionEvent$Detonate;)V",
                "(Lnet/minecraftforge/event/entity/living/LivingDestroyBlockEvent;)V")) {
            var methods=listener.methods.stream().filter(m->m.desc.equals(sig)).toList();
            assertEquals(1,methods.size(),sig);
            assertTrue(methods.get(0).visibleAnnotations.stream().anyMatch(a->a.desc.equals("Lnet/minecraftforge/eventbus/api/SubscribeEvent;")),sig);
        }
        // The classification branch must read Explosion.getExploder() and PrimedTnt.getOwner();
        // a future rename or signature drift must fail here, not in the game.
        boolean readsExploder=false,readsTntOwner=false;
        for(var m:listener.methods) {
            for(var insn:m.instructions) {
                if(insn instanceof MethodInsnNode call) {
                    if(call.owner.equals("net/minecraft/world/level/Explosion")&&call.name.equals("getExploder"))readsExploder=true;
                    if(call.owner.equals("net/minecraft/world/entity/item/PrimedTnt")&&call.name.equals("getOwner"))readsTntOwner=true;
                }
            }
        }
        assertTrue(readsExploder,"listener must attribute the explosion through Explosion.getExploder()");
        assertTrue(readsTntOwner,"listener must attribute player-primed TNT through PrimedTnt.getOwner()");
        // Pocket identification must stay on the PocketIdentity addon, not the portal journal.
        var pocket=read("dev/expedition/bridge/content/PocketIdentity");
        assertTrue(pocket.methods.stream().anyMatch(m->m.name.equals("portalId")),
                "PocketIdentity.portalId() accessor must exist");
        boolean readsPocketAddon=false;
        for(var m:listener.methods)for(var insn:m.instructions)
            if(insn instanceof MethodInsnNode call&&call.owner.equals("dev/expedition/bridge/content/PocketIdentity")
                    &&call.name.equals("portalId"))readsPocketAddon=true;
        // inExpeditionPocket does not read portalId; it only checks hasAddon. The accessor pin above
        // guards the identity type; here we pin that the listener does not couple to the journal.
        assertFalse(readsPocketAddon,"pocket classification must not depend on PocketIdentity.portalId()");
    }

    @Test void forgeDetonationKeepsEntityAndTerrainListsSeparate() throws Exception {
        var forge=read("net/minecraftforge/event/level/ExplosionEvent$Detonate");
        var blocks=forge.methods.stream().filter(m->m.name.equals("getAffectedBlocks")).findFirst().orElseThrow();
        var entities=forge.methods.stream().filter(m->m.name.equals("getAffectedEntities")).findFirst().orElseThrow();
        assertTrue(Arrays.stream(blocks.instructions.toArray()).anyMatch(i -> i instanceof MethodInsnNode call
                && call.name.equals("getToBlow") && call.owner.equals("net/minecraft/world/level/Explosion")));
        assertTrue(Arrays.stream(entities.instructions.toArray()).anyMatch(i -> i instanceof FieldInsnNode f
                && f.getOpcode()==Opcodes.GETFIELD && f.name.equals("entityList")));
        var listener=read("dev/expedition/bridge/portal/EnvironmentProtectionEvents");
        var method=listener.methods.stream().filter(m->m.name.equals("explosionDetonate")).findFirst().orElseThrow();
        var calls=Arrays.stream(method.instructions.toArray()).filter(MethodInsnNode.class::isInstance)
                .map(i->((MethodInsnNode)i).name).toList();
        assertTrue(calls.containsAll(List.of("getAffectedBlocks","protectExplosion")));
        assertFalse(calls.contains("getAffectedEntities"));
        assertFalse(calls.contains("explosionMayBreakBlocks"),"outside centers must reach per-block filtering");
    }
}
