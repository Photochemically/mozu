package dev.expedition.bridge.diagnostics;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Read the locked Forge/DD bytecode without initializing a game or loading any client classes. */
class ExpeditionDoorContractTest {
    private static final String DD="org/dimdev/dimdoors/block/";
    private static final String PORTAL="dev/expedition/bridge/portal/";
    private static ClassNode read(String owner)throws Exception {
        var node=new ClassNode();
        try(var in=Objects.requireNonNull(ExpeditionDoorContractTest.class.getResourceAsStream("/"+owner+".class"),owner)){
            new ClassReader(in).accept(node,ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);
        }
        return node;
    }
    private static boolean calls(ClassNode node,String owner,String method) {
        for(var m:node.methods)for(var op:m.instructions)
            if(op instanceof MethodInsnNode call && call.owner.equals(owner) && call.name.equals(method))return true;
        return false;
    }

    @Test void ddManualTogglePostsOneVanillaGameEventAfterTheWrite()throws Exception {
        var use=read(DD+"door/DimensionalDoorBlock").methods.stream().filter(m->m.name.equals("use")).findFirst().orElseThrow();
        boolean written=false;
        int events=0;
        var fields=new HashSet<String>();
        for(var op:use.instructions){
            if(op instanceof MethodInsnNode call && call.name.equals("setBlock"))written=true;
            if(op instanceof FieldInsnNode field && field.owner.equals("net/minecraft/world/level/gameevent/GameEvent"))
                fields.add(field.name);
            if(op instanceof MethodInsnNode call && call.name.equals("gameEvent")) {
                assertTrue(written);events++;
            }
        }
        assertEquals(Set.of("BLOCK_OPEN","BLOCK_CLOSE"),fields);
        assertEquals(1,events);
        assertTrue(calls(read("net/minecraft/server/level/ServerLevel"),"net/minecraftforge/common/ForgeHooks","onVanillaGameEvent"));
    }
    @Test void cueUsesLevelRecipientsAndDirectPlayerAudio()throws Exception {
        var node=read(PORTAL+"CrimsonDoorEvents");
        assertTrue(calls(node,"net/minecraft/server/level/ServerLevel","players"));
        assertTrue(calls(node,"net/minecraft/server/level/ServerPlayer","playNotifySound"));
        for(var m:node.methods)for(var op:m.instructions)if(op instanceof MethodInsnNode call)
            assertFalse(Set.of("getPlayerList","addEffect","playSound").contains(call.name));
    }
    @Test void customBlockRetainsTheNativeRiftTickerAndRegistration()throws Exception {
        var custom=read(PORTAL+"ExpeditionDoorBlock");
        assertEquals(DD+"door/DimensionalDoorBlock",custom.superName);
        for(var node:List.of(custom,read(DD+"door/DimensionalDoorBlockRegistrar$AutoGenDimensionalDoorBlock")))
            assertTrue(calls(node,DD+"entity/EntranceRiftBlockEntity","tick"));
        assertTrue(calls(read(PORTAL+"ExpeditionDoors"),"org/dimdev/dimdoors/api/block/entity/MutableBlockEntityType","addBlock"));
    }
}
