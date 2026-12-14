package dev.expedition.bridge.portal;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.*;
import java.io.IOException;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Bytecode contracts for the second mechanic batch: transferred symbiosis shares never re-split,
 * only confirmed transfers reduce local damage, adaptation decay stays gated,
 * and the bind rejects guardian/symbiont overlaps.
 */
class SymbiosisAdaptationContractTest {
    private static final String BRIDGE="dev/expedition/bridge/";
    private static final String EVENTS=BRIDGE+"portal/MechanicEvents";
    private static final String STATE=BRIDGE+"portal/MechanicState";
    private static final String DAMAGE=BRIDGE+"portal/MechanicDamage";

    private static ClassNode read(String path) throws IOException {
        var node=new ClassNode();
        try(var in=SymbiosisAdaptationContractTest.class.getResourceAsStream("/"+path+".class")) {
            new ClassReader(Objects.requireNonNull(in,path)).accept(node,ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);
        }
        return node;
    }

    private static MethodNode method(ClassNode node,String name) {
        return node.methods.stream().filter(m->m.name.equals(name)).findFirst().orElseThrow();
    }

    private static int indexOfCall(List<AbstractInsnNode> list,String name) {
        for(int i=0;i<list.size();i++) {
            if(list.get(i) instanceof MethodInsnNode call && call.name.equals(name))return i;
        }
        return -1;
    }

    private static int indexOfField(List<AbstractInsnNode> list,String name) {
        for(int i=0;i<list.size();i++) {
            if(list.get(i) instanceof FieldInsnNode field && field.name.equals(name))return i;
        }
        return -1;
    }

    private static List<AbstractInsnNode> insns(MethodNode method) {
        var list=new ArrayList<AbstractInsnNode>();
        for(var insn:method.instructions)list.add(insn);
        return list;
    }

    @Test void transferredSharesAreMarkedBeforeSplittingAndNeverResplit() throws Exception {
        var events=read(EVENTS);
        var damage=insns(method(events,"damage"));
        int noResplit=indexOfField(damage,"transfer");
        int activeSymbiont=indexOfCall(damage,"activeSymbiont");
        assertTrue(noResplit>=0 && activeSymbiont>noResplit,
                "a transferred share must check the marker before ever splitting again");
        assertTrue(indexOfCall(damage,"needsSettlement")>activeSymbiont);
        var settle=insns(method(events,"settle"));
        assertTrue(indexOfCall(settle,"recordHit")>indexOfCall(settle,"commitArmor"));
        assertEquals(-1,indexOfCall(settle,"hurt"),"the tick flush must never inflict a delayed second hit");
        var dispatch=insns(method(events,"afterDispatch"));
        assertTrue(indexOfCall(dispatch,"settle")>indexOfCall(dispatch,"accepted"));
        assertTrue(indexOfCall(dispatch,"setAmount")>indexOfCall(dispatch,"settle"));
        var scoped=events.methods.stream().filter(m->m.name.startsWith("lambda$afterDispatch")).findFirst().orElseThrow();
        var calls=insns(scoped);
        assertTrue(indexOfField(calls,"transfer")>=0 && indexOfCall(calls,"deliver")>indexOfField(calls,"transfer"));
        assertFalse(scoped.tryCatchBlocks.isEmpty(),"release transfer marker in finally");
        var deliver=insns(method(read(BRIDGE+"portal/SharedDamage"),"deliver"));
        assertTrue(indexOfCall(deliver,"hurt")>indexOfCall(deliver,"getFloat"));
        assertTrue(indexOfCall(deliver,"setFloat")>indexOfCall(deliver,"hurt"));
    }

    @Test void finalHookTargetsOnlyOnePostEventReturnAndUsesMappedCooldownField() throws Exception {
        var hooks=read("net/minecraftforge/common/ForgeHooks");
        var handler=method(hooks,"onLivingDamage");
        var hook=insns(handler);
        assertEquals(1,hook.stream().filter(i->i.getOpcode()==org.objectweb.asm.Opcodes.FRETURN).count());
        assertTrue(indexOfCall(hook,"post")>=0 && indexOfCall(hook,"getAmount")>indexOfCall(hook,"post"));
        var mixin=read(BRIDGE+"mixin/SharedDamageMixin");
        var callback=method(mixin,"expedition$share");
        assertTrue(indexOfCall(insns(callback),"afterDispatch")>=0);
        assertTrue(callback.visibleAnnotations.stream().anyMatch(a->a.desc.endsWith("/Inject;")
                && a.values.toString().contains(handler.name+handler.desc)));
        assertTrue(java.nio.file.Files.readString(java.nio.file.Path.of("src/main/resources/expedition_bridge.mixins.json")).contains("SharedDamageMixin"));
        assertTrue(java.nio.file.Files.readString(java.nio.file.Path.of("build/createMcpToSrg/output.tsrg")).contains("lastHurt f_20898_"));
        var category=insns(method(read(DAMAGE),"category"));
        assertTrue(indexOfCall(category,"typeHolder")>=0 && indexOfCall(category,"unwrapKey")>=0);
        assertEquals(-1,indexOfCall(category,"msgId"));
    }

    @Test void adaptationDecayIsGatedOnThePaidMechanicInTheTickHandler() throws Exception {
        var events=read(EVENTS);
        var tick=insns(method(events,"tick"));
        int has=indexOfCall(tick,"has");
        int decay=indexOfCall(tick,"decay");
        assertTrue(has>=0 && decay>has,"decay only runs for mobs with the paid adaptation mechanic");
    }

    @Test void bindRejectsGuardianAndSymbiontOverlaps() throws Exception {
        var state=read(STATE);
        var bind=insns(method(state,"bind"));
        int symbiosisCheck=indexOfCall(bind,"contains");
        int putSymbiont=indexOfCall(bind,"putUUID");
        assertTrue(symbiosisCheck>=0,"bind validates the symbiosis link against the settled squad");
        assertTrue(putSymbiont>symbiosisCheck,"the partner UUID is written only after validation");
    }

    @Test void quoteSplitsAtMostOnceAndTheLegacyOverloadDelegates() throws Exception {
        var damage=read(DAMAGE);
        var quote=method(damage,"quote");
        // The 4-arg compatibility overload forwards to the 6-arg pipeline, so there is exactly
        // one place that can split; the pure math tests pin the arithmetic.
        var selfCalls=new ArrayList<MethodInsnNode>();
        for(var insn:quote.instructions)
            if(insn instanceof MethodInsnNode call && call.name.equals("quote"))selfCalls.add(call);
        assertEquals(1,selfCalls.size(),"legacy overload delegates to the split pipeline");
        assertTrue(selfCalls.get(0).desc.startsWith("(FZZDZD"),selfCalls.get(0).desc);
        // The split factor is a compile-time constant inlined into the arithmetic; the pair math
        // is asserted by MechanicSymbiosisAdaptationTest at tag level.
    }
}
