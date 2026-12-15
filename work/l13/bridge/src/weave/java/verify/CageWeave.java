package verify;

import java.util.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;
import org.spongepowered.asm.service.IClassBytecodeProvider;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.transformer.IMixinTransformer;

/** Inspect actual injected bytecode, including the production-only Apotheosis implementation. */
final class CageWeave {
    private static final String WATCH="dev/expedition/bridge/diagnostics/CageWatch";

    static void verify(IClassBytecodeProvider provider,IMixinTransformer tx,MixinEnvironment env,boolean named)
            throws Exception {
        var targets=new LinkedHashMap<String,List<String>>();
        var tick=named?"serverTick":"m_151311_";
        var delay=named?"delay":"m_151350_";
        targets.put("net.minecraft.world.level.BaseSpawner",List.of(
                (named?"isNearPlayer":"m_151343_")+"#cageNear",
                (named?"getOrCreateNextSpawnData":"m_253144_")+"#cageCurrent",
                (named?"setNextSpawnData":"m_142667_")+"#cageNext",
                tick+"#cageAttempt",tick+(named?"#cageCheckDev":"#cageCheck"),delay+"#cageReset"));
        targets.put("net.minecraftforge.event.ForgeEventFactory",List.of("checkSpawnPositionSpawner#cagePosition"));
        targets.put("net.minecraft.server.level.ServerLevel",List.of((named?"addEntity":"m_8872_")+"#added"));
        if(!named)targets.put("dev.shadowsoffire.apotheosis.spawn.spawner.ApothSpawnerTile$SpawnerLogicExt",
                List.of("isActivated#cageActive",tick+"#cageAttempt",delay+"#cageReset",
                        "checkSpawnRules#cageCheck","checkSpawnPositionSpawner#cagePosition"));
        var watch=provider.getClassNode(WATCH,false);
        var placement=watch.methods.stream().filter(h->h.name.equals("placement")).findFirst().orElseThrow();
        if(calls(placement,"net/minecraft/world/entity/SpawnPlacements",named?"checkSpawnRules":"m_217074_")!=2)
            throw new AssertionError("Expected one direct and one observed placement path");
        int links=0;
        for(var item:targets.entrySet()){
            var cls=provider.getClassNode(item.getKey(),false);
            if(!tx.transformClass(env,item.getKey(),cls))throw new AssertionError("No weave on "+cls.name);
            var found=new HashMap<String,Integer>();
            for(var m:cls.methods){
                if(m.name.contains("expedition$") || item.getValue().stream().anyMatch(k->k.startsWith(m.name+"#")))
                    new Analyzer<BasicValue>(new BasicVerifier()).analyze(cls.name,m);
                for(var i:m.instructions) {
                    if(!(i instanceof MethodInsnNode call) || !call.owner.equals(cls.name)
                            || !(call.name.contains("expedition$cage") || call.name.endsWith("expedition$added")))continue;
                    var key=m.name+"#"+call.name.substring(call.name.lastIndexOf("expedition$")+"expedition$".length());
                    if(!item.getValue().contains(key))throw new AssertionError("Unexpected injection "+key);
                    var handler=cls.methods.stream().filter(h->h.name.equals(call.name) && h.desc.equals(call.desc))
                            .findFirst().orElseThrow();
                    if(key.endsWith("#added") && calls(handler,WATCH,"addition")!=1)
                        throw new AssertionError("Missing final admission observation");
                    if(key.contains("#cageCheck") && calls(handler,WATCH,"placement")!=1)
                        throw new AssertionError("Missing predicate delegation");
                    int count=found.merge(key,1,Integer::sum);
                    if(count>1 && (key.endsWith("#cageAttempt") || key.contains("#cageCheck")))
                        throw new AssertionError("Duplicate injection "+key);
                }
            }
            if(!found.keySet().equals(new HashSet<>(item.getValue())))
                throw new AssertionError("Missing injection "+cls.name+" expected "+item.getValue()+" got "+found);
            links+=found.size();
        }
        System.out.println("Cage weave "+(named?"named":"SRG")+" verified "+targets.size()+" targets, "+links+" links");
    }

    private static int calls(MethodNode method,String owner,String name){
        int n=0;
        for(var i:method.instructions)
            if(i instanceof MethodInsnNode c && c.owner.equals(owner) && c.name.equals(name))n++;
        return n;
    }
}
