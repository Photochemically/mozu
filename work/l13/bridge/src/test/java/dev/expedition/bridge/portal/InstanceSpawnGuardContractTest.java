package dev.expedition.bridge.portal;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins the Forge 1.20.1 spawn-event surface the instance respawn filter relies on:
 * MobSpawnEvent.SpawnPlacementCheck (HasResult), MobSpawnType.NATURAL and the subscribed
 * guard with its NATURAL-only branch.
 */
class InstanceSpawnGuardContractTest {
    private ClassNode read(String owner) throws Exception {
        var n=new ClassNode();
        try(var in=Objects.requireNonNull(getClass().getClassLoader().getResourceAsStream(owner+".class"),owner)) {
            new ClassReader(in).accept(n,ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);
        }
        return n;
    }

    @Test void pinnedSpawnPlacementCheckSurface() throws Exception {
        var check=read("net/minecraftforge/event/entity/living/MobSpawnEvent$SpawnPlacementCheck");
        assertTrue(check.visibleAnnotations.stream().anyMatch(a->a.desc.equals("Lnet/minecraftforge/eventbus/api/Event$HasResult;")),
                "SpawnPlacementCheck must stay a HasResult event");
        assertTrue(check.methods.stream().anyMatch(m->m.name.equals("getEntityType")&&m.desc.equals("()Lnet/minecraft/world/entity/EntityType;")));
        assertTrue(check.methods.stream().anyMatch(m->m.name.equals("getPos")&&m.desc.equals("()Lnet/minecraft/core/BlockPos;")));
        assertTrue(check.methods.stream().anyMatch(m->m.name.equals("getSpawnType")&&m.desc.equals("()Lnet/minecraft/world/entity/MobSpawnType;")));
        assertTrue(check.methods.stream().anyMatch(m->m.name.equals("getLevel")&&m.desc.equals("()Lnet/minecraft/world/level/ServerLevelAccessor;")));
        var spawnType=read("net/minecraft/world/entity/MobSpawnType");
        assertTrue(spawnType.fields.stream().anyMatch(f->f.name.equals("NATURAL")&&f.desc.equals("Lnet/minecraft/world/entity/MobSpawnType;")),
                "MobSpawnType.NATURAL must exist");
    }

    @Test void pinnedGuardSubscriptionAndNaturalOnlyBranch() throws Exception {
        var guard=read("dev/expedition/bridge/portal/InstanceSpawnGuard");
        var handlers=guard.methods.stream().filter(m->m.desc.equals("(Lnet/minecraftforge/event/entity/living/MobSpawnEvent$SpawnPlacementCheck;)V")).toList();
        assertEquals(1,handlers.size(),"spawn guard must be subscribed exactly once");
        assertTrue(handlers.get(0).visibleAnnotations.stream().anyMatch(a->a.desc.equals("Lnet/minecraftforge/eventbus/api/SubscribeEvent;")));
        // The guard must read getSpawnType and compare against NATURAL: any signature drift fails here.
        boolean readsSpawnType=false,readsNatural=false;
        for(var insn:handlers.get(0).instructions) {
            if(insn instanceof MethodInsnNode call
                    && call.owner.equals("net/minecraftforge/event/entity/living/MobSpawnEvent$SpawnPlacementCheck")
                    && call.name.equals("getSpawnType"))readsSpawnType=true;
            if(insn instanceof FieldInsnNode field
                    && field.owner.equals("net/minecraft/world/entity/MobSpawnType")
                    && field.name.equals("NATURAL"))readsNatural=true;
        }
        assertTrue(readsSpawnType,"guard must branch on SpawnPlacementCheck.getSpawnType()");
        assertTrue(readsNatural,"guard must only filter MobSpawnType.NATURAL");
        // The roster must come from the loaded catalog, not from a hardcoded local set.
        boolean readsCatalog=false;
        for(var m:guard.methods)for(var insn:m.instructions)
            if(insn instanceof MethodInsnNode call&&call.owner.equals("dev/expedition/bridge/content/DungeonCatalogLoader")
                    &&call.name.equals("current"))readsCatalog=true;
        assertTrue(readsCatalog,"guard must read the roster from DungeonCatalogLoader.current()");
    }

    @Test void pinnedDecisionCountersAndDenyLogging() throws Exception {
        // Every roster decision must be observable: denied and allowed attempts are counted
        // separately for pockets and limbo, so runtime batches can tell the three outcomes apart.
        var guard=read("dev/expedition/bridge/portal/InstanceSpawnGuard");
        var counters=Set.of("LIMBO_ROSTER_ALLOWED","LIMBO_ROSTER_DENIED","POCKET_ROSTER_ALLOWED","POCKET_ROSTER_DENIED");
        var seen=new HashSet<String>();
        for(var m:guard.methods)for(var insn:m.instructions)
            if(insn instanceof FieldInsnNode field&&field.owner.equals("dev/expedition/bridge/portal/SpawnGuardCounters"))
                seen.add(field.name);
        assertEquals(counters,seen,"guard must count each roster decision kind");
    }
}
