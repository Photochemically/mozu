package dev.expedition.bridge.portal;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.*;
import java.io.IOException;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Check integration boundaries without loading Minecraft's client or constructing a world. */
class CombatCueContractTest {
    private static final String BASE="dev/expedition/bridge/";
    private static ClassNode read(String name) throws IOException {
        var node=new ClassNode();
        try(var in=CombatCueContractTest.class.getResourceAsStream("/"+BASE+name+".class")) {
            new ClassReader(Objects.requireNonNull(in,name)).accept(node,ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);
        }
        return node;
    }
    private static List<String> calls(ClassNode n,String method) {
        var result=new ArrayList<String>();
        for(var m:n.methods)if(m.name.equals(method))for(var i:m.instructions) {
            if(i instanceof MethodInsnNode c)result.add(c.name);
            if(i instanceof FieldInsnNode f)result.add(f.name);
        }
        return result;
    }
    private static void ordered(List<String> names,String... expected) {
        int index=0;
        for(String name:expected) {
            int offset=names.subList(index,names.size()).indexOf(name);
            assertTrue(offset>=0,name+" missing or out of order in "+names);
            index+=offset+1;
        }
    }

    @Test void buildCompletionFollowsSaveBarrierAndHasNoServerRendererDependency() throws Exception {
        for(var name:List.of("portal/BuildCueSync","portal/BuildCueSync$Update","portal/BuildCueSync$Received")) {
            try(var in=getClass().getResourceAsStream("/"+BASE+name+".class")) {
                var pool=new String(Objects.requireNonNull(in).readAllBytes(),java.nio.charset.StandardCharsets.ISO_8859_1);
                assertFalse(pool.contains("net/minecraft/client/") || pool.contains(BASE+"client/"),name);
            }
        }
        ordered(calls(read("portal/BuildCueSync"),"register"),"PLAY_TO_CLIENT","consumerMainThread");
        ordered(calls(read("portal/FirstVisitService"),"ready"),"activate","READY","publish","enterResolved");
        ordered(calls(read("portal/FirstVisitService"),"failed"),"FAILED","publish");
        ordered(calls(read("portal/GoldPortalService"),"enter"),"START","publish","activate","READY","publish","enterGold");
        var send=calls(read("portal/BuildCueSync"),"publish");
        ordered(send,"dimension","distanceToSqr","isRemotePresent","send");
        assertFalse(send.contains("getChunk"));
    }

    @Test void onlyClientSubscriberResolvesRendererAndTextureClasses() throws Exception {
        for(var name:List.of("ExpeditionBridge","portal/CombatCue","portal/CombatCueSync",
                "portal/CombatCueChannel","portal/CombatCueChannel$Received","portal/CombatCueChannel$Update")) {
            try(var in=getClass().getResourceAsStream("/"+BASE+name+".class")) {
                var pool=new String(Objects.requireNonNull(in).readAllBytes(),java.nio.charset.StandardCharsets.ISO_8859_1);
                assertFalse(pool.contains("net/minecraft/client/") || pool.contains("com/mojang/blaze3d/")
                        || pool.contains(BASE+"client/"),name);
            }
        }
        var renderer=read("client/CombatCueRenderer");
        var sub=renderer.visibleAnnotations.stream().filter(a->a.desc.endsWith("Mod$EventBusSubscriber;"))
                .findFirst().orElseThrow();
        var values=(List<?>)sub.values.get(sub.values.indexOf("value")+1);
        assertEquals(1,values.size());
        assertEquals("CLIENT",((String[])values.get(0))[1]);
    }

    @Test void updatesAreClientboundMainThreadOnlyWithAnExplicitTrackingLifecycle() throws Exception {
        var init=calls(read("ExpeditionBridge"),"<init>");
        assertTrue(init.contains("INSTANCE"));
        var net=read("portal/CombatCueChannel");
        ordered(calls(net,"register"),"PLAY_TO_CLIENT","messageBuilder","consumerMainThread","add");
        assertFalse(calls(net,"send").contains("ALL"));
        ordered(calls(net,"send"),"PLAYER","with","send");
        var sync=read("portal/CombatCueSync");
        ordered(calls(sync,"start"),"DUNGEON","owned","supported","computeIfAbsent");
        ordered(calls(sync,"flush"),"distanceToSqr","isInvisibleTo","read","shouldSend","send");
        assertTrue(calls(sync,"stop").contains("remove"));
        assertTrue(calls(sync,"leave").contains("remove"));
        assertTrue(calls(sync,"stopped").contains("clear"));
        for(var m:sync.methods)for(var name:calls(sync,m.name))
            assertFalse(Set.of("getAllEntities","getChunk","addRegionTicket","setGlowingTag","setHealth",
                    "setCustomName","addEffect","getPlayers","addTag").contains(name),name);
    }

    @Test void effectPulsesFollowAcceptedDamageAndCommittedArmor() throws Exception {
        var settlement=calls(read("portal/MechanicEvents"),"settle");
        ordered(settlement,"accepted","pulse","commitArmor","armorBroken","pulse");
        assertFalse(calls(read("portal/MechanicEvents"),"damage").contains("pulse"));
    }

    @Test void badgesRequireVisibleEntitiesAndTheClientDropsStaleIdentities() throws Exception {
        var renderer=read("client/CombatCueRenderer");
        var draw=calls(renderer,"render");
        ordered(draw,"AFTER_ENTITIES","hideGui","getEntity","getUUID","isAlive","isInvisibleTo","hasLineOfSight","link","badges");
        ordered(draw,"hasLineOfSight","activePartner","compareTo","get","activePartner","equals","distanceToSqr","bond","badges");
        ordered(calls(renderer,"bond"),"transfer","transfer","bead","bead");
        ordered(calls(read("portal/MechanicEvents"),"settle"),"recordHit","pulse");
        assertTrue(calls(renderer,"quad").contains("text"));
        for(var m:renderer.methods) {
            var names=calls(renderer,m.name);
            assertFalse(names.contains("textSeeThrough") || names.contains("disableDepthTest")
                    || names.contains("setGlowingTag") || names.contains("setTeam"));
        }
        assertTrue(calls(renderer,"leave").contains("remove"));
        assertTrue(calls(renderer,"clientTick").contains("removeIf"));
        assertTrue(calls(renderer,"logout").contains("clear"));
        assertTrue(calls(renderer,"unload").contains("clear"));
    }
}
