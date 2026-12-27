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
    @Test void managedMovesRecheckOccupancyAfterDismountAndBeforeCommit() throws Exception {
        ordered(calls("portal/ManagedTransit","perform"),"live","belongsTo","acquire","available","bindLanding",
                "canConfirm","write","claim","stopRiding","live","canConfirm","isPassenger","owned","nearEntrance","inside","contains","near",
                "available","routeClear","setOverworldRift","approaching","putUUID","teleportTo","atLanding",
                "remove","saveAll","finish","release");
        ordered(calls("portal/ManagedTransit","finish"),"live","owned","canConfirm","atLanding","nativeIdentityMatches","landed");
        ordered(calls("portal/SafeLanding","available"),"safe","standingBox","vacant");
        ordered(calls("portal/SafeLanding","vacant"),"permits","players","isAlive","isRemoved","isSpectator","getBoundingBox","intersects");
        ordered(calls("portal/TravelEvents","tick"),"owned","atLanding","canConfirm","finish");
    }
    @Test void brokenPrivateExitSharesTheClaimAndConfirmsActualFeet() throws Exception {
        ordered(calls("portal/LivingReturnFallback","returnWithoutLimbo"),"live","moving","nearConnection","claim",
                "stopRiding","getPrivatePocketExit","live","isPassenger","origin","connectionClear","available","returnTerrain",
                "teleportTo","live","serverLevel","blockPosition","equals","setPortalCooldown","close");
        ordered(calls("portal/LivingReturnFallback","origin"),"getPocketAt","getBox","contains","hasAddon","nativeIdentityMatches","nativePocketId");
        ordered(calls("portal/ManagedTransit","routeClear"),"nativeIdentityMatches","sourceTerrain","stillClear");
        ordered(calls("portal/SafeLanding","sourceTerrain"),"solidEndFooting","awayFromGateway","ceiling","clearOfLava","hasOpenStep");
        for(var name:List.of("portal/FirstVisitService","portal/GoldPortalService"))
            ordered(calls(name,"enter"),"live","moving");
        ordered(calls("portal/ManagedTransit","leave"),"live","moving","begin");
        ordered(calls("portal/ManagedTransit","perform"),"claim","teleportTo","close","finish");
    }
    @Test void fullSessionMustBeVerifiedBeforeDistributionOrFieldCrateUnpack() throws Exception {
        ordered(calls("worldgen/TowerRouting","starting"),"requireReleaseRoot","unwrapKey","validate","verify","put");
        ordered(calls("worldgen/TowerRouting","releaseSession"),"pumpkinCatalog","trial","expired");
        ordered(calls("portal/FirstVisitService","enter"),"blockedForBuild","busy","beginEntry","start");
        ordered(calls("content/wda/WdaBuildQueue","enqueue"),"validateBeforeAllocation","requiresSettlement","requireTierStock","preparationStarted");
        ordered(calls("content/wda/CrateAccess","unpack"),"marker","pending","requireAccess","unpackLootTable");
        ordered(calls("content/wda/TechSupplyPilot","requireAccess"),"releaseSession","require");
    }
    @Test void reassignRechecksAfterNativeSaveAndCommitsInsideRollbackBoundary() throws Exception {
        String c="diagnostics/StateAuditCommands";
        ordered(calls(c,"recover"),"recoveryCheck","saveEverything","recoveryCheck","reopen");
        ordered(calls(c,"recoveryCheck"),"inspect","busy","inspect","nativeIdentityMatches","clearForRecovery");
        ordered(calls("content/wda/WdaBuildJob","step"),"ready","getChunk","advance","observe","close");
        ordered(calls("content/wda/KayraRun","prefix"),"getStructureManager","get","prefix");
    }
    @Test void keepReadPrecedesReservationAndCannotAllocateOnWorkerOrStop() throws Exception {
        String queue="content/wda/WdaBuildQueue";
        ordered(calls(queue,"enqueue"),"validateBeforeAllocation","preparationStarted","write","validate","bodyTemplates","submit","put");
        ordered(calls(queue,"tick"),"isDone","remove","join","getResourceManager","validateBeforeAllocation","planAndReserve");
        ordered(calls(queue,"planAndReserve"),"isSameThread","phase","prepare","reserve","addAddon","relocateTo","reserve","write");
        ordered(calls(queue,"stopping"),"remove","cancel","abortWarm");
        ordered(calls(queue,"abortWarm"),"fail","completeExceptionally","finishReport");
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
