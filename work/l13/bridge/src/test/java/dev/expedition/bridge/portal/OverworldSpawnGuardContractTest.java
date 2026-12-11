package dev.expedition.bridge.portal;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins the Forge event surface the overworld environmental spawn guard relies on, without
 * bootstrapping a Minecraft world: the {@code PositionCheck} result-based contract, the
 * classification inputs the listener reads, and the pocket independence of the rule.
 */
class OverworldSpawnGuardContractTest {
    private ClassNode read(String owner) throws Exception {
        var n=new ClassNode();
        try(var in=Objects.requireNonNull(getClass().getClassLoader().getResourceAsStream(owner+".class"),owner)) {
            new ClassReader(in).accept(n,ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);
        }
        return n;
    }

    @Test void pinnedForgeEventSurface() throws Exception {
        // PositionCheck is the canEntitySpawn hook for every spawn path, result-based (DENY
        // prevents the spawn at that position), and exposes the reason and the spawned mob.
        var check=read("net/minecraftforge/event/entity/living/MobSpawnEvent$PositionCheck");
        assertTrue(check.visibleAnnotations.stream().anyMatch(a->a.desc.equals("Lnet/minecraftforge/eventbus/api/Event$HasResult;")),
                "PositionCheck must stay a HasResult event");
        assertTrue(check.methods.stream().anyMatch(m->m.name.equals("getSpawnType")&&m.desc.equals("()Lnet/minecraft/world/entity/MobSpawnType;")),
                "PositionCheck.getSpawnType() must exist");
        assertTrue(check.methods.stream().anyMatch(m->m.name.equals("getEntity")
                        &&(m.desc.equals("()Lnet/minecraft/world/entity/Entity;")||m.desc.equals("()Lnet/minecraft/world/entity/Mob;"))),
                "PositionCheck.getEntity() must exist");
        assertTrue(check.methods.stream().anyMatch(m->m.name.equals("getLevel")&&m.desc.equals("()Lnet/minecraft/world/level/ServerLevelAccessor;"))
                        || read("net/minecraftforge/event/entity/living/MobSpawnEvent").methods.stream().anyMatch(
                        m->m.name.equals("getLevel")&&m.desc.equals("()Lnet/minecraft/world/level/ServerLevelAccessor;")),
                "PositionCheck.getLevel() must exist (inherited from MobSpawnEvent)");

        // MobSpawnType must keep a NATURAL constant so environmental spawns stay identifiable.
        var type=read("net/minecraft/world/entity/MobSpawnType");
        assertTrue(type.fields.stream().anyMatch(f->f.name.equals("NATURAL")&&f.desc.equals("Lnet/minecraft/world/entity/MobSpawnType;")),
                "MobSpawnType.NATURAL must exist");
    }

    @Test void pinnedListenerSurfaceAndClassificationPath() throws Exception {
        var listener=read("dev/expedition/bridge/portal/OverworldSpawnGuard");
        var methods=listener.methods.stream()
                .filter(m->m.desc.equals("(Lnet/minecraftforge/event/entity/living/MobSpawnEvent$PositionCheck;)V")).toList();
        assertEquals(1,methods.size(),"exactly one PositionCheck handler");
        assertTrue(methods.get(0).visibleAnnotations.stream().anyMatch(a->a.desc.equals("Lnet/minecraftforge/eventbus/api/SubscribeEvent;")),
                "handler must be subscribed");

        boolean readsSpawnType=false,readsOverworldKey=false,readsMonsterCategory=false,readsMonsterType=false,
                readsEntityKey=false,deniesResult=false;
        for(var m:listener.methods)for(var insn:m.instructions) {
            if(insn instanceof MethodInsnNode call) {
                if(call.owner.equals("net/minecraftforge/event/entity/living/MobSpawnEvent$PositionCheck")
                        &&call.name.equals("getSpawnType"))readsSpawnType=true;
                if(call.name.equals("dimension")
                        &&(call.owner.equals("net/minecraft/server/level/ServerLevel")||call.owner.equals("net/minecraft/world/level/Level")))
                    readsOverworldKey=true;
                if(call.name.equals("getKey")
                        &&(call.owner.equals("net/minecraft/core/DefaultedRegistry")||call.owner.equals("net/minecraft/core/Registry")))
                    readsEntityKey=true;
                if(call.name.equals("setResult")
                        &&(call.owner.equals("net/minecraftforge/event/entity/living/MobSpawnEvent$PositionCheck")
                        ||call.owner.equals("net/minecraftforge/eventbus/api/Event")))deniesResult=true;
            }
            if(insn instanceof FieldInsnNode field) {
                if(field.owner.equals("net/minecraft/world/level/Level")&&field.name.equals("OVERWORLD"))readsOverworldKey=true;
                if(field.owner.equals("net/minecraft/world/entity/MobCategory")&&field.name.equals("MONSTER"))readsMonsterCategory=true;
                if(field.owner.equals("net/minecraft/world/entity/MobSpawnType")&&field.name.equals("NATURAL"))readsSpawnType=true;
            }
            if(insn instanceof TypeInsnNode type && type.desc.equals("net/minecraft/world/entity/monster/Monster"))readsMonsterType=true;
        }
        assertTrue(readsSpawnType,"must discriminate on the NATURAL spawn reason");
        assertTrue(readsOverworldKey,"must discriminate on Level.OVERWORLD");
        assertTrue(readsMonsterCategory,"must consult MobCategory for hostile classification");
        assertTrue(readsMonsterType,"must consult the Monster subclass hierarchy for hostile classification");
        assertTrue(readsEntityKey,"must read the entity type registry key for the namespace check");
        assertTrue(deniesResult,"must deny through Event.setResult");

        // The rule must route through the pure policy, not inline decisions.
        boolean callsPolicy=false;
        for(var m:listener.methods)for(var insn:m.instructions)
            if(insn instanceof MethodInsnNode call&&call.owner.equals("dev/expedition/bridge/domain/OverworldSpawnPolicy")
                    &&call.name.equals("denyOverworldEnvironmentalSpawn"))callsPolicy=true;
        assertTrue(callsPolicy,"listener must delegate to OverworldSpawnPolicy");

        // Denials must be observable through the session counters used by the audit snapshot.
        boolean countsDenied=false;
        for(var m:listener.methods)for(var insn:m.instructions)
            if(insn instanceof FieldInsnNode field
                    &&field.owner.equals("dev/expedition/bridge/portal/SpawnGuardCounters")
                    &&field.name.equals("OVERWORLD_NATURAL_DENIED"))countsDenied=true;
        assertTrue(countsDenied,"listener must count overworld denials in SpawnGuardCounters");
    }

    @Test void overworldGuardStaysPocketIndependent() throws Exception {
        // This guard must not read pocket state, the dungeon catalog roster or any dimdoors
        // registry: overworld spawn rules answer before and independently of pocket rules.
        var listener=read("dev/expedition/bridge/portal/OverworldSpawnGuard");
        for(var m:listener.methods)for(var insn:m.instructions) {
            if(insn instanceof MethodInsnNode call) {
                assertFalse(call.owner.startsWith("org/dimdev/dimdoors"),
                        "guard must not read dimdoors state: "+call.owner+"."+call.name);
                assertFalse(call.owner.equals("dev/expedition/bridge/content/DungeonCatalogLoader"),
                        "guard must not read the dungeon catalog roster");
                assertFalse(call.owner.equals("dev/expedition/bridge/portal/InstanceSpawnGuard"),
                        "guard must not depend on the pocket respawn guard");
            }
        }
    }
}
