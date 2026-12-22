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
    @Test void cityObservationsUseExistingVanillaHooksAndDoNotDecideSpawns() throws Exception {
        var mixin="dev/expedition/bridge/mixin/NaturalSpawnObservationMixin";
        for(String method:List.of("categoryAttempt","selected","typeResult","positionResult")){
            var hook=load(mixin).methods.stream().filter(m->m.name.equals("expedition$"+method)).findFirst().orElseThrow();
            int calls=0;
            for(var ins:hook.instructions)if(ins instanceof MethodInsnNode call){
                if(call.owner.endsWith("/city/CitySpawnGuard")&&call.name.equals("observe"))calls++;
                assertFalse(List.of("cancel","setReturnValue","setCanceled","setResult").contains(call.name));
            }
            assertEquals(1,calls,method);
        }
        ordered("dev/expedition/bridge/city/CitySpawnGuard","observe","isSameThread","watching","sample","accepts","phase");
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
    @Test void realCageOwnerTrackingEndAndAdmissionBoundaries() throws Exception {
        var guard="dev/expedition/bridge/city/CitySpawnGuard";
        var base="net/minecraft/world/level/";
        assertTrue(load(base+"block/entity/SpawnerBlockEntity$1").methods.stream().anyMatch(m->m.name.equals("getSpawnerBlockEntity")));
        assertTrue(load("net/minecraft/world/entity/vehicle/MinecartSpawner$1").methods.stream().anyMatch(m->m.name.equals("getSpawnerEntity")));
        ordered("net/minecraft/server/level/ServerLevel$EntityCallbacks","onTrackingEnd","onRemovedFromWorld","<init>","post");
        ordered(guard,"position","getSpawner","tag");
        ordered(guard,"initialize","getSpawner","tag");
        ordered(guard,"cage","getSpawnerBlockEntity","isRemoved","getLevel","getSpawner","getBlockPos");
        ordered(guard,"leaving","getLevel","isSameThread","leave");
        ordered(guard+"$Session","join","watching","site","urban","saturated","setCanceled","evaluate","reserve");
        ordered(guard+"$Session","finish","departed","finish","settle");
        var session=guard+"$Session";
        ordered(session,"census","scanLimit","getEntities","add","window");
        // The cylinder test must run in the bounded query's predicate, before
        // the engine counts matches. Rejecting corners afterwards undercounts.
        var query=load(session).methods.stream().filter(m->m.name.equals("census")).findFirst().orElseThrow();
        var filter=Arrays.stream(query.instructions.toArray()).filter(i->i instanceof InvokeDynamicInsnNode d&&d.name.equals("test")
                &&d.bsmArgs[2] instanceof org.objectweb.asm.Type t&&t.getDescriptor().equals("(Lnet/minecraft/world/entity/Mob;)Z"))
                .map(i->(Handle)((InvokeDynamicInsnNode)i).bsmArgs[1]).findFirst().orElseThrow();
        assertEquals(session,filter.getOwner());
        ordered(session,filter.getName(),"isAlive","hostile","blockPosition","district");
        ordered(guard+"$Session","preview","census","forSource","gate");
        ordered("dev/expedition/bridge/city/CityBlocks","deck","loaded","getBlockState","solid");
    }
    @Test void neverForceALoadOrIssueRewardOrTouchMobStats() throws Exception {
        String guard="dev/expedition/bridge/city/CitySpawnGuard";
        ordered(guard+"$Session","sample","isPositionEntityTicking","areEntitiesLoaded","getChunkNow","survey");
        ordered(guard,"joining","loadedFromDisk","consume","isAddedToWorld","join");
        ordered(guard+"$Session","evaluate","site","decide","check");
        ordered(guard+"$Session","join","evaluate","setCanceled");
        ordered(guard+"$Session","natural","getFirstPassenger","evaluate","evaluate","put","mark");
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
    @Test void roofAuditCannotRequestChunksMaterializeEntitiesOrWriteDoors() throws Exception {
        var audit="dev/expedition/bridge/city/RoofAudit";
        var physical="dev/expedition/bridge/portal/EntranceInspection";
        ordered(audit,"inspect","atRoof","inspect","classify");
        ordered(physical,"inspect","getChunkNow","getBlockState","getBlockState","getBlockEntities","getDestination","portalId","classify");
        for(var owner:List.of(audit,physical))for(var method:load(owner).methods)for(var ins:method.instructions)if(ins instanceof MethodInsnNode call)
            assertFalse(Set.of("getChunk","getBlockEntity","setBlock","setBlockState","setDestination","setDirty").contains(call.name));
    }
    @Test void crowdAndThreatChecksUseTheBoundedLevelAccessor() throws Exception {
        var owner="dev/expedition/bridge/city/";
        for(var name:List.of("CitySpawnGuard$Session","CityBlocks")){
            var path=load(owner+name);
            var method=path.methods.stream().filter(m->m.name.equals(name.equals("CityBlocks")?"enemyInside":"census")).findFirst().orElseThrow();
            assertTrue(Arrays.stream(method.instructions.toArray()).anyMatch(i->i instanceof MethodInsnNode n
                    &&n.name.equals("getEntities")&&n.desc.endsWith("Ljava/util/List;I)V")));
        }
    }
    @Test void vanillaSpecialOriginsAreExplicitAndRaidWavesStartBeforeFinalize() throws Exception {
        String prefix="net/minecraft/world/";
        for(var row:List.of(
                "entity/raid/Raid joinRaid EVENT",
                "level/levelgen/PatrolSpawner spawnPatrolMember PATROL",
                "entity/ai/village/VillageSiege trySpawn EVENT",
                "level/levelgen/PhantomSpawner tick NATURAL",
                "entity/monster/Evoker$EvokerSummonSpellGoal performSpellCasting MOB_SUMMONED",
                "entity/monster/Zombie hurt REINFORCEMENT")){
            var args=row.split(" ");
            var owner=load(prefix+args[0]);
            assertTrue(owner.methods.stream().filter(m->m.name.equals(args[1])).flatMap(m->Arrays.stream(m.instructions.toArray()))
                    .anyMatch(i->i instanceof FieldInsnNode f&&f.owner.endsWith("/MobSpawnType")&&args[2].equals(f.name)),row);
        }
        ordered(prefix+"entity/raid/Raid","joinRaid","setCurrentRaid","finalizeSpawn","addFreshEntityWithPassengers");
    }
    private static ClassNode original(JarFile jar,String path)throws Exception{
        var n=new ClassNode();
        try(var in=jar.getInputStream(Objects.requireNonNull(jar.getJarEntry(path+".class"),path))){
            new ClassReader(in).accept(n,ClassReader.SKIP_FRAMES);
        }
        return n;
    }
    @Test void pinnedBicSummonsUseExplicitOriginsAndNightWarningIsSeparate() throws Exception {
        String path=System.getenv("MOZU_BIC_JAR");
        assumeTrue(path!=null&&!path.isBlank());
        assertEquals("9f242f4f3330f3d0d985f5f3ce9a92fe09016ff9c6162252f201d17009b28d7d",
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(Path.of(path)))));
        String base="net/mcreator/borninchaosv/procedures/";
        try(var jar=new JarFile(path)){
            for(var test:Map.of("Bonecall",3,"BonecallerSupRan",2,"BonescallerKoghdaSushchnostRaniena",2).entrySet()){
                int calls=0;
                for(var m:original(jar,base+test.getKey()+"Procedure").methods)for(var ins:m.instructions){
                    if(ins instanceof MethodInsnNode call&&call.owner.endsWith("/EntityType")&&call.name.equals("m_262496_")){
                        var arg=ins.getPrevious();
                        while(arg!=null&&arg.getOpcode()<0)arg=arg.getPrevious();
                        assertTrue(arg instanceof FieldInsnNode f&&f.owner.endsWith("/MobSpawnType")&&"MOB_SUMMONED".equals(f.name));
                        calls++;
                    }
                }
                assertEquals(test.getValue().intValue(),calls,test.getKey());
            }
            var calls=new HashSet<String>();
            for(var m:original(jar,base+"BadFeelingactivationProcedure").methods)for(var ins:m.instructions)
                if(ins instanceof MethodInsnNode call)calls.add(call.name);
            assertTrue(calls.containsAll(List.of("m_5594_","m_7785_","m_5661_")));
            assertTrue(Collections.disjoint(calls,Set.of("m_262496_","m_7967_","m_47205_")));
        }
    }
    @Test void optionalApotheosisOriginalWritesBothObservedMarkers() throws Exception {
        String path=System.getenv("MOZU_APO_JAR");
        assumeTrue(path!=null&&!path.isBlank());
        assertEquals("5ed8c17cf62837bb649d1054e3e4fe93c4d9bdec98fe9f332e2637a260da30da",
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(Path.of(path)))));
        try(var jar=new JarFile(path)){
            var logic=original(jar,"dev/shadowsoffire/apotheosis/spawn/spawner/ApothSpawnerTile$SpawnerLogicExt");
            for(var name:List.of("getSpawnerBlockEntity","checkSpawnPositionSpawner","m_151311_"))
                assertTrue(logic.methods.stream().anyMatch(m->m.name.equals(name)),name);
            var calls=logic.methods.stream().filter(m->m.name.equals("m_151311_")).flatMap(m->Arrays.stream(m.instructions.toArray()))
                    .filter(i->i instanceof MethodInsnNode).map(i->((MethodInsnNode)i).name).toList();
            assertTrue(calls.containsAll(List.of("checkSpawnPositionSpawner","onFinalizeSpawnSpawner","m_8860_")));
            var wrapper=original(jar,"dev/shadowsoffire/apotheosis/spawn/spawner/LyingLevel");
            assertTrue(wrapper.methods.stream().filter(m->m.name.equals("m_6018_"))
                    .flatMap(m->Arrays.stream(m.instructions.toArray()))
                    .anyMatch(i->i instanceof FieldInsnNode f&&f.name.equals("wrapped")&&f.desc.endsWith("/ServerLevel;")));
            for(var test:Map.of("BossEvents","apoth.miniboss","ApothBoss","apoth.boss","ApothMiniboss","apoth.miniboss").entrySet()){
                var n=original(jar,"dev/shadowsoffire/apotheosis/adventure/boss/"+test.getKey());
                if(test.getKey().equals("BossEvents")){
                    var order=new ArrayList<String>();
                    for(var m:n.methods)for(var ins:m.instructions){
                        if(ins instanceof MethodInsnNode call){
                            if(call.name.equals("canSpawn"))assertEquals("naturalBosses",m.name);
                            if(m.name.equals("naturalBosses")&&Set.of("canSpawn","m_47205_","setResult","forEach").contains(call.name))
                                order.add(call.name);
                        }else if(ins instanceof FieldInsnNode f&&m.name.equals("naturalBosses")&&f.name.equals("bossSpawnCooldown"))
                            order.add(f.name);
                    }
                    assertEquals(List.of("canSpawn","m_47205_","setResult","forEach","bossSpawnCooldown"),order);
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
