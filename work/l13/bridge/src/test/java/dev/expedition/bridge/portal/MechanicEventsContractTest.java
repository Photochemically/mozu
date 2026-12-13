package dev.expedition.bridge.portal;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;
import java.io.IOException;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Inspect the actual Forge registration and damage hook, not just handler names. */
class MechanicEventsContractTest {
    private static final String BRIDGE="dev/expedition/bridge/";
    private static ClassNode read(String path) throws IOException {
        var node=new ClassNode();
        try(var in=MechanicEventsContractTest.class.getResourceAsStream("/"+path+".class")) {
            new ClassReader(Objects.requireNonNull(in,path)).accept(node,ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);
        }
        return node;
    }

    @Test void constructsAndRegistersExactlyOnceOnForgeBus() throws Exception {
        int count=0;
        for(var method:read(BRIDGE+"ExpeditionBridge").methods) {
            for(var insn:method.instructions) {
                if(!(insn instanceof TypeInsnNode type) || type.getOpcode()!=Opcodes.NEW
                        || !type.desc.equals(BRIDGE+"portal/MechanicEvents"))continue;
                assertEquals("<init>",method.name);
                var field=assertInstanceOf(FieldInsnNode.class,insn.getPrevious());
                assertEquals("net/minecraftforge/common/MinecraftForge",field.owner);
                assertEquals("EVENT_BUS",field.name);
                var call=assertInstanceOf(MethodInsnNode.class,insn.getNext().getNext().getNext());
                assertEquals("register",call.name);
                assertEquals("net/minecraftforge/eventbus/api/IEventBus",call.owner);
                count++;
            }
        }
        assertEquals(1,count);
    }

    @Test void subscribesToFinalDamageAndAllSettlementHooks() throws Exception {
        var subscriptions=new HashSet<String>();
        for(var m:read(BRIDGE+"portal/MechanicEvents").methods) {
            if(m.visibleAnnotations==null)continue;
            for(var annotation:m.visibleAnnotations)if(annotation.desc.endsWith("/SubscribeEvent;")) {
                subscriptions.add(m.desc);
                if(m.name.equals("damage")) {
                    assertEquals("LOWEST",((String[])annotation.values.get(annotation.values.indexOf("priority")+1))[1]);
                    int ready=-1, mobCheck=-1;
                    for(var i:m.instructions) {
                        if(i instanceof MethodInsnNode call && call.name.equals("strikeReady"))ready=m.instructions.indexOf(i);
                        if(i instanceof MethodInsnNode call && call.name.equals("activeGuardian"))mobCheck=m.instructions.indexOf(i);
                    }
                    assertTrue(ready>=0 && mobCheck>ready,"player strikes must be processed before mob-only defenses");
                }
            }
        }
        for(var event:List.of("entity/living/LivingDamageEvent","entity/living/LivingEvent$LivingTickEvent",
                "TickEvent$ServerTickEvent","entity/EntityLeaveLevelEvent","server/ServerStoppingEvent","server/ServerStoppedEvent"))
            assertTrue(subscriptions.contains("(Lnet/minecraftforge/event/"+event+";)V"),event);
    }

    @Test void forgeAppliesArmorBeforeDamageHookForPlayersAndMobs() throws Exception {
        for(String owner:List.of("LivingEntity","player/Player")) {
            var method=read("net/minecraft/world/entity/"+owner).methods.stream()
                    .filter(m->m.name.equals("actuallyHurt")).findFirst().orElseThrow();
            var calls=new ArrayList<String>();
            for(var insn:method.instructions)if(insn instanceof MethodInsnNode m)calls.add(m.name);
            assertTrue(calls.indexOf("getDamageAfterArmorAbsorb")>=0
                    && calls.indexOf("getDamageAfterArmorAbsorb")<calls.indexOf("onLivingDamage")
                    && calls.indexOf("onLivingDamage")<calls.indexOf("setHealth"),owner+" "+calls);
        }
    }
}
