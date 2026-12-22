package dev.expedition.bridge.city;

import java.nio.file.*;
import java.util.*;
import java.security.MessageDigest;
import java.util.jar.JarFile;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Actual development-mapped Forge and the pinned optional original. Do not initialise the game. */
class CityHooksTest {
    private static ClassNode load(String name) throws Exception{
        var n=new ClassNode();
        try(var stream=CityHooksTest.class.getResourceAsStream("/"+name+".class")){
            new ClassReader(Objects.requireNonNull(stream,name)).accept(n,ClassReader.SKIP_FRAMES);
        }
        return n;
    }
    private static void ordered(String owner,String method,String... names) throws Exception {
        for(var candidate:load(owner).methods)if(candidate.name.equals(method)){
            int i=0;
            for(var ins:candidate.instructions)if(ins instanceof MethodInsnNode call&&call.name.equals(names[i])
                    &&++i==names.length)return;
        }
        fail(owner+"."+method+" expected "+Arrays.toString(names));
    }
    @Test void actualForgeJoinOccursBeforeInsertionAndTheAddedFlag() throws Exception {
        ordered("net/minecraft/world/level/entity/PersistentEntitySectionManager","addEntity","post","addEntityWithoutEvent");
        ordered("net/minecraft/server/level/ServerLevel","addEntity","addNewEntity","onAddedToWorld");
        ordered("net/minecraft/world/level/NaturalSpawner","isValidPositionForMob","checkSpawnPosition");
        ordered("net/minecraft/world/level/BaseSpawner","serverTick","checkSpawnPositionSpawner",
                "onFinalizeSpawnSpawner","tryAddFreshEntityWithPassengers");
        ordered("net/minecraft/world/entity/ai/village/VillageSiege","trySpawn","finalizeSpawn","moveTo",
                "addFreshEntityWithPassengers");
    }
    @Test void realForgeReasonsMustHaveAnExplicitCategoryAndSavedTypeIsNotFresh() throws Exception {
        var reasons=load("net/minecraft/world/entity/MobSpawnType").fields.stream()
                .filter(f->(f.access&Opcodes.ACC_ENUM)!=0).toList();
        assertEquals(16,reasons.size());
        for(var r:reasons)assertNotEquals(CityDanger.Source.OTHER,CityDanger.Source.of(r.name),r.name);
        var mob=load("net/minecraft/world/entity/Mob");
        assertTrue(mob.methods.stream().anyMatch(m->m.name.equals("readAdditionalSaveData")&&Arrays.stream(m.instructions.toArray())
                .anyMatch(i->i instanceof LdcInsnNode s&&"forge:spawn_type".equals(s.cst))));
    }
    @Test void neverForceALoadOrIssueRewardOrTouchMobStats() throws Exception {
        String guard="dev/expedition/bridge/city/CitySpawnGuard";
        ordered(guard+"$Session","sample","isPositionEntityTicking","areEntitiesLoaded","getChunkNow","survey");
        ordered(guard,"joining","loadedFromDisk","take","isAddedToWorld","join");
        ordered(guard+"$Session","join","site","decide","setCanceled");
        for(String suffix:List.of("","$Session")){
            for(var method:load(guard+suffix).methods)for(var ins:method.instructions)if(ins instanceof MethodInsnNode c){
                // ChunkEvent already carries the object being unloaded. Its accessor never requests a chunk.
                if(c.owner.equals("net/minecraftforge/event/level/ChunkEvent$Unload")&&c.name.equals("getChunk"))continue;
                assertFalse(Set.of("getChunk","getChunkAt","getBlockState","getBlockEntity","setBlock","setItem",
                        "setSpawnCancelled","setResult","setHealth","getAttribute","addFreshEntity","discard","getAllEntities")
                        .contains(c.name),c.owner+"."+c.name);
            }
        }
    }
    @Test void optionalApotheosisOriginalWritesBothObservedMarkers() throws Exception {
        String path=System.getenv("MOZU_APO_JAR");
        assumeTrue(path!=null&&!path.isBlank());
        assertEquals("5ed8c17cf62837bb649d1054e3e4fe93c4d9bdec98fe9f332e2637a260da30da",
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(Path.of(path)))));
        try(var jar=new JarFile(path)){
            for(var test:Map.of("BossEvents","apoth.miniboss","ApothBoss","apoth.boss").entrySet()){
                var n=new ClassNode();
                try(var in=jar.getInputStream(jar.getJarEntry("dev/shadowsoffire/apotheosis/adventure/boss/"+test.getKey()+".class"))){
                    new ClassReader(in).accept(n,ClassReader.SKIP_FRAMES);
                }
                String desc=test.getKey().equals("BossEvents")?"(Ljava/lang/String;Ljava/lang/String;)V":"(Ljava/lang/String;Z)V";
                boolean write=false;
                for(var m:n.methods){
                    int left=0;
                    for(var ins:m.instructions){
                        if(ins instanceof LdcInsnNode s&&test.getValue().equals(s.cst))left=12;
                        if(left-- > 0&&ins instanceof MethodInsnNode c&&c.owner.endsWith("/CompoundTag")&&c.desc.equals(desc))write=true;
                    }
                }
                assertTrue(write,test.getValue());
            }
        }
    }
}
