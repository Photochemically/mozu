package dev.expedition.bridge.portal;

import java.util.*;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import static org.junit.jupiter.api.Assertions.*;

/** Check the production control paths without initializing a game. */
class TransitHooksTest {
    private static List<String> calls(String owner,String method) throws Exception {
        var node=new ClassNode();
        try(var input=TransitHooksTest.class.getResourceAsStream("/dev/expedition/bridge/"+owner+".class")){
            new ClassReader(Objects.requireNonNull(input)).accept(node,ClassReader.SKIP_FRAMES);
        }
        var calls=new ArrayList<String>();
        for(var m:node.methods)if(m.name.equals(method))
            for(var ins:m.instructions)if(ins instanceof MethodInsnNode c)calls.add(c.name);
        assertFalse(calls.isEmpty(),owner+"."+method);return calls;
    }
    private static void ordered(List<String> calls,String... names){
        int i=0;
        for(var call:calls)if(call.equals(names[i])&&++i==names.length)return;
        fail("Missing ordered call "+names[i]+" among "+calls);
    }
    @Test void routineAndExplicitSavesUseTheSameWriter() throws Exception {
        ordered(calls("storage/ExpeditionSavedData","save"),"isDirty","store");
        ordered(calls("storage/PortalCheckpoint","write"),"isSameThread","store");
        ordered(calls("storage/PortalCheckpoint","store"),"setDirty","createTempFile","writeCompressed","move","setDirty");
    }
    @Test void noUnownedCallbackAndNoGlobalOperationScanOnHotPaths() throws Exception {
        var tick=calls("portal/TravelEvents","tick");var ready=calls("portal/FirstVisitService","ready");
        ordered(tick,"owned","atLanding","finish","write","hasLanded","isClear","releaseIfClear");
        ordered(ready,"presence","nearEntrance","pending","permits","enterResolved");
        ordered(calls("portal/FirstVisitService","enter"),"busy","beginEntry","start","join");
        ordered(calls("portal/FirstVisitService","tick"),"retain","sample");
        for(var path:List.of(tick,ready,calls("portal/PortalVisitEvents","tick")))
            assertTrue(Collections.disjoint(path,Set.of("operations","snapshot")));
        ordered(calls("portal/ManagedTransit","enterResolved"),"owned","route","hasLanded","divert");
        ordered(calls("portal/ManagedTransit","perform"),"bindLanding","write","putUUID","teleportTo","atLanding","saveAll","finish","write");
    }
    @Test void closureCheckpointsBeforeFirstEditAndVerifiesAfterEachWrite() throws Exception {
        ordered(calls("portal/PortalVisitEvents","removeLoadedEntrance"),
                "inspect","retirement","write","setEntranceBlock","inspect","retirement","getDestination","portalId",
                "unregister","setEntranceBlock","inspect","retirement","entranceRemoved");
    }
    @Test void endpointReadDoesNotGenerateLoadResolveOrRepair() throws Exception {
        var read=calls("diagnostics/RouteInspection","read");
        ordered(read,"getChunkNow","getBlockState","getBlockEntities","getDestination","localTarget");
        for(var path:List.of(read,calls("content/NativeRiftInstaller","localTarget")))
            assertTrue(Collections.disjoint(path,Set.of("getChunk","getBlockEntity","setDestination","setBlock",
                    "setChanged","getOrCreate","receiveEntity","resolve","register")));
    }

    @Test void abortedGenerationStillFreesWindowsAndCompletesTheWaitingFuture() throws Exception {
        for(String method:List.of("tick","stopping")) {
            ordered(calls("content/wda/WdaBuildQueue",method),
                    "releaseAfterFailure","fail","completeExceptionally","finishReport");
        }
        ordered(calls("content/wda/WdaBuildQueue","fail"),"quarantine","afterFailure");
        ordered(calls("portal/FirstVisitService","failed"),"remove","afterFailure");
        ordered(calls("storage/GenerationActivation","activate"),"write","saveEverything","generationComplete","write");
    }

    @Test void nativePlacementAndIndexWritesRemainBehindWindowChecks() throws Exception {
        ordered(calls("content/wda/WdaBuildJob","step"),"ready","setBlock","close",
                "ready","getChunk","placeInChunk","close","ready","setStartForStructure",
                "addReferenceForStructure","close","beginRelease");
    }
}
