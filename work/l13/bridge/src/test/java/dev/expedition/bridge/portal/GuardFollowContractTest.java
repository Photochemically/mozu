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
        var gates=calls(method(goal,"freeToFollow"));
        for(var name:List.of("getTarget","isLeashed","isPassenger","has"))
            assertTrue(gates.stream().anyMatch(c->c.name.equals(name)),name);
        for(var name:List.of("canUse","canContinueToUse")) {
            var checks=calls(method(goal,name));
            assertTrue(checks.stream().anyMatch(c->c.name.equals("freeToFollow")));
            assertFalse(checks.stream().anyMatch(c->c.name.equals("moveTo")||c.name.equals("createPath")));
        }
        var canUse=calls(method(goal,"canUse"));
        assertTrue(canUse.stream().anyMatch(c->c.name.equals("scanDue")));
    }

    @Test void tickReevaluatesRunningGoalsAndChecksTheActualPathEndBeforeMoving() throws Exception {
        var goal=read(FOLLOW);
        assertTrue(insns(method(goal,"requiresUpdateEveryTick")).stream().anyMatch(i->i.getOpcode()==Opcodes.ICONST_1));
        var tick=method(goal,"tick");
        var list=insns(tick);
        int before=-1;
        for(var name:List.of("getGameTime","scanDue","select","reached","pathDue","hasChunkAt","createPath",
                "getEntityPosAtNode","reached","moveTo")) {
            // Both the computed overlap and the navigation endpoint must be checked.
            int offset=indexOfName(list.subList(before+1,list.size()),name);
            assertTrue(offset>=0,name);
            before+=offset+1;
        }
        assertTrue(calls(tick).stream().anyMatch(c->c.name.equals("fail")));
        assertTrue(calls(method(goal,"fail")).stream().anyMatch(c->c.name.equals("failed")));
        assertEquals(1,calls(tick).stream().filter(c->c.name.equals("moveTo")).count());
        assertEquals(5,calls(tick).stream().filter(c->c.name.equals("hasChunkAt")).count());
        var banned=Set.of("setChunkForced","forceLoad","addRegionTicket","registerTickingChunk",
                "getEntitiesOfClass","getChunk","teleportTo","addFreshEntity");
        for(var m:goal.methods)for(var call:calls(m))assertFalse(banned.contains(call.name),call.name);
    }

    @Test void loadedAlliesRepairTheirOwnLinksEvenWithOneEntryAlreadyPresent() throws Exception {
        var tick=insns(method(read(EVENTS),"tick"));
        assertTrue(indexOfName(tick,"repairMirror")>=0);
        var state=read(STATE);
        var repair=insns(method(state,"repairMirror"));
        assertTrue(indexOfName(repair,"loadedGuardian")>=0);
        assertTrue(indexOfName(repair,"addGuardedUnit")>indexOfName(repair,"loadedGuardian"));
        assertEquals(-1,indexOfName(repair,"guardedUnits"));
        assertTrue(calls(method(state,"loadedGuardian")).stream().anyMatch(c->c.name.equals("protects")));
        assertTrue(calls(method(state,"activeGuardian")).stream().anyMatch(c->c.name.equals("loadedGuardian")));
        assertEquals(2,calls(method(read(BRIDGE+"portal/MechanicView"),"of")).stream()
                .filter(c->c.owner.equals(STATE)&&c.name.equals("activeGuardian")).count());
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
