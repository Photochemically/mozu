package dev.expedition.bridge.portal;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;
import java.io.IOException;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Bytecode contracts for the guardian follow goal: AI compatibility (attack goals win, no
 * combat-target follow), no forced chunk loading, rate-limited pathfinding, and the placement
 * batch mirroring links after the squad binds. Same style as the other bridge contract tests.
 */
class GuardFollowContractTest {
    private static final String BRIDGE="dev/expedition/bridge/";
    private static final String FOLLOW=BRIDGE+"portal/GuardFollowGoal";
    private static final String STATE=BRIDGE+"portal/MechanicState";
    private static final String EVENTS=BRIDGE+"portal/MechanicEvents";

    private static ClassNode read(String path) throws IOException {
        var node=new ClassNode();
        try(var in=GuardFollowContractTest.class.getResourceAsStream("/"+path+".class")) {
            new ClassReader(Objects.requireNonNull(in,path)).accept(node,ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);
        }
        return node;
    }

    private static MethodNode method(ClassNode node,String name) {
        return node.methods.stream().filter(m->m.name.equals(name)).findFirst().orElseThrow();
    }

    private static List<AbstractInsnNode> insns(MethodNode method) {
        var list=new ArrayList<AbstractInsnNode>();
        for(var insn:method.instructions)list.add(insn);
        return list;
    }

    private static List<MethodInsnNode> calls(MethodNode method) {
        var list=new ArrayList<MethodInsnNode>();
        for(var insn:method.instructions)if(insn instanceof MethodInsnNode call)list.add(call);
        return list;
    }

    private static int indexOfName(List<? extends AbstractInsnNode> list,String name) {
        for(int i=0;i<list.size();i++) {
            var insn=list.get(i);
            if(insn instanceof MethodInsnNode call && call.name.equals(name))return i;
        }
        return -1;
    }

    private static int indexOfField(List<? extends AbstractInsnNode> list,String name) {
        for(int i=0;i<list.size();i++) {
            var insn=list.get(i);
            if(insn instanceof FieldInsnNode field && field.name.equals(name))return i;
        }
        return -1;
    }

    @Test void attachAddsTheFollowGoalAtPriorityThreeAndOnlyForPaidGuards() throws Exception {
        var goal=read(FOLLOW);
        var attach=method(goal,"attach");
        var callsToAddGoal=calls(attach).stream().filter(c->c.name.equals("addGoal")).toList();
        assertEquals(1,callsToAddGoal.size());
        var add=callsToAddGoal.get(0);
        var before=add.getPrevious();
        boolean pushedThree=false;
        while(before!=null && !(pushedThree)) {
            if(before instanceof InsnNode in && in.getOpcode()==Opcodes.ICONST_3) {pushedThree=true;break;}
            before=before.getPrevious();
        }
        assertTrue(pushedThree,"the follow goal must be added below the BiC attack goals (1)");
        assertTrue(calls(attach).stream().anyMatch(c->c.name.equals("has")&&c.owner.equals(STATE)),
                "only a paid guard mechanic attaches the follow goal");
    }

    @Test void followNeverTracksCombatTargetsAndNeverRepathsFromCanUse() throws Exception {
        var goal=read(FOLLOW);
        var canUse=method(goal,"canUse");
        var canUseCalls=calls(canUse);
        assertTrue(canUseCalls.stream().anyMatch(c->c.name.equals("getTarget")),
                "combat takes precedence: canUse must check the current attack target");
        assertTrue(canUseCalls.stream().anyMatch(c->c.name.equals("isLeashed")),
                "leashed guardians keep their leash behavior");
        assertTrue(canUseCalls.stream().anyMatch(c->c.name.equals("isPassenger"))
                && canUseCalls.stream().anyMatch(c->c.name.equals("getVehicle")),
                "ridden guardians keep their ride");
        assertTrue(canUseCalls.stream().noneMatch(c->c.name.equals("moveTo")),
                "no pathfinding happens before the goal starts");
    }

    @Test void tickRecomputesPathsOnCooldownAndNeverForcesChunkLoading() throws Exception {
        var goal=read(FOLLOW);
        var tick=method(goal,"tick");
        var tickCalls=calls(tick);
        assertEquals(1,tickCalls.stream().filter(c->c.name.equals("moveTo")).count(),
                "exactly one path recompute per tick pass");
        var list=insns(tick);
        int decrement=indexOfField(list,"pathCooldown");
        int moveTo=indexOfName(list,"moveTo");
        assertTrue(decrement>=0 && moveTo>decrement,"the cooldown gate precedes every recompute");
        assertEquals(2,tickCalls.stream().filter(c->c.name.equals("hasChunkAt")).count(),
                "both endpoints are confirmed loaded before any pathfinder call");
        var banned=Set.of("setChunkForced","forceLoad","addRegionTicket","registerTickingChunk","addFreshEntity");
        for(var name:ticksFor(goal))
            for(var insn:calls(method(goal,name)))
                assertFalse(banned.contains(insn.name),"follow must not force chunk loads");
    }

    private static List<String> ticksFor(ClassNode goal) {
        return goal.methods.stream().map(m->m.name).filter(n->n.equals("tick")).toList();
    }

    @Test void followFlagsMoveAndLookOnly() throws Exception {
        var goal=read(FOLLOW);
        var ctor=method(goal,"<init>");
        var refs=new HashSet<String>();
        for(var insn:ctor.instructions) {
            if(insn instanceof FieldInsnNode field && field.owner.endsWith("Goal$Flag"))
                refs.add(field.name);
        }
        assertTrue(refs.contains("MOVE")&&refs.contains("LOOK"),refs.toString());
        for(var m:goal.methods)for(var insn:m.instructions)
            if(insn instanceof FieldInsnNode field && field.owner.endsWith("Goal$Flag"))
                assertNotEquals("TARGET",field.name,"the follow goal must not claim the target selector");
    }

    @Test void tickAttachesTheFollowGoalBeforeOtherMechanicWork() throws Exception {
        var events=read(EVENTS);
        var tick=method(events,"tick");
        var list=insns(tick);
        int attach=indexOfName(list,"attach");
        int frenzy=indexOfName(list,"frenzyDue");
        assertTrue(attach>=0,"the follow goal must attach lazily after reloads");
        assertTrue(frenzy>attach,"attachment is a cheap tag check and runs first");
    }

    @Test void spawnReplacementsMirrorLinksAfterEveryMemberIsBound() throws Exception {
        var job=read(BRIDGE+"content/wda/WdaBuildJob");
        var spawn=method(job,"spawnReplacements");
        var list=insns(spawn);
        int lastBind=-1;
        for(int i=0;i<list.size();i++) {
            if(list.get(i) instanceof MethodInsnNode call && call.name.equals("bind")&&call.owner.equals(STATE))
                lastBind=i;
        }
        int mirror=indexOfName(list,"addGuardedUnit");
        assertTrue(lastBind>=0 && mirror>lastBind,
                "the guardian-side mirror must be written after every squad member is bound");
    }

    @Test void stateViewOnlyReadsMechanicData() throws Exception {
        var view=read(BRIDGE+"portal/MechanicView");
        var of=method(view,"of");
        for(var call:calls(of)) {
            assertFalse(call.name.equals("put")||call.name.equals("putBoolean")||call.name.equals("putDouble")
                            ||call.name.equals("putUUID")||call.name.equals("remove")||call.name.equals("merge"),
                    "the state view must stay read-only: "+call.name);
        }
    }
}
