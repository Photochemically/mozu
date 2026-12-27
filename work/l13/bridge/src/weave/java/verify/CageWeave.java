package verify;

import java.util.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;
import org.spongepowered.asm.service.IClassBytecodeProvider;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.transformer.IMixinTransformer;

/** Inspect actual injected bytecode, including the production-only Apotheosis implementation. */
final class CageWeave {
    private static AbstractInsnNode previousOp(AbstractInsnNode at){
        do {at=at.getPrevious();} while(at!=null&&at.getOpcode()<0);
        return Objects.requireNonNull(at);
    }
    private static void verifySite(ClassNode node,String target,String hook,String owner,String method) throws Exception {
        var caller=node.methods.stream().filter(m->m.name.equals(target)).findFirst().orElseThrow();
        var handler=node.methods.stream().filter(m->m.name.contains("expedition$"+hook)).findFirst().orElseThrow();
        if(calls(caller,node.name,handler.name)!=1 || calls(handler,"dev/expedition/bridge/content/wda/"+owner,method)!=1)
            throw new AssertionError("Incorrect site hook "+hook);
        for(var m:List.of(caller,handler))new Analyzer<BasicValue>(new BasicVerifier()).analyzeAndComputeMaxs(node.name,m);
    }
    private static final String WATCH="dev/expedition/bridge/diagnostics/CageWatch";

    static void verify(IClassBytecodeProvider provider,IMixinTransformer tx,MixinEnvironment env,boolean named)
            throws Exception {
        verifyCitySpawnHooks(provider,tx,env,named);
        // NativeChunk deliberately mirrors just this traversal. Fail the compatibility
        // check if a Forge update changes the order or introduces a second callback.
        var vanilla=provider.getClassNode("net.minecraft.world.level.levelgen.structure.StructureStart",false);
        var loop=vanilla.methods.stream().filter(m->m.name.equals(named?"placeInChunk":"m_226850_")).findFirst().orElseThrow();
        var nativeOrder=new ArrayList<String>();
        for(var step:loop.instructions)if(step instanceof MethodInsnNode method){
            if(method.owner.endsWith("/StructurePiece")&&method.name.equals(named?"postProcess":"m_213694_"))nativeOrder.add("piece");
            if(method.owner.endsWith("/Structure")&&method.name.equals(named?"afterPlace":"m_214110_"))nativeOrder.add("finish");
            if(method.owner.endsWith("/BoundingBox")&&method.desc.endsWith("/BoundingBox;)Z"))nativeOrder.add("clip");
        }
        if(!nativeOrder.equals(List.of("clip","piece","finish")))throw new AssertionError("Native traversal changed "+nativeOrder);
        System.out.println("Ordered native chunk traversal verified "+(named?"named":"SRG"));
        String template="net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate";
        var target=provider.getClassNode(template,false);
        var paletteField=target.fields.stream().filter(f->f.name.equals(named?"palettes":"f_74482_")
                && f.desc.equals("Ljava/util/List;")).findFirst().orElseThrow();
        // Reproduce the full pack's widened SRG field. Vanilla named stays private.
        if(!named)paletteField.access=(paletteField.access&~(org.objectweb.asm.Opcodes.ACC_PRIVATE
                |org.objectweb.asm.Opcodes.ACC_PROTECTED))|org.objectweb.asm.Opcodes.ACC_PUBLIC;
        if(!tx.transformClass(env,template,target))throw new AssertionError("Missing keep weave");
        var place=target.methods.stream().filter(m->m.name.equals(named?"placeInWorld":"m_230328_")).findFirst().orElseThrow();
        var hook=target.methods.stream().filter(m->m.name.contains("expedition$kayraSlice")).findFirst().orElseThrow();
        if(calls(place,target.name,hook.name)!=1||calls(hook,"dev/expedition/bridge/content/wda/KayraSlices","pick")!=1)
            throw new AssertionError("Wrong keep slice injection");
        var palette=target.methods.stream().filter(m->m.name.equals("expedition$keepPalette")).findFirst().orElseThrow();
        if(!target.interfaces.contains("dev/expedition/bridge/content/wda/KayraSlices$Source")
                ||calls(palette,"java/lang/reflect/Field","get")!=1
                ||calls(palette,"java/lang/Class","getDeclaredField")!=2
                ||java.util.stream.StreamSupport.stream(palette.instructions.spliterator(),false)
                    .noneMatch(i->i instanceof org.objectweb.asm.tree.LdcInsnNode c && paletteField.name.equals(c.cst)))throw new AssertionError("Unbound keep palette");
        new Analyzer<BasicValue>(new BasicVerifier()).analyzeAndComputeMaxs(target.name,palette);
        int empties=0,arrays=0,processed=0;
        boolean sliced=false;
        for(var insn:place.instructions)if(insn instanceof MethodInsnNode call){
            if(call.owner.equals("java/util/List")&&call.name.equals("isEmpty"))empties++;
            if(call.name.equals(hook.name)){
                if(empties!=2 || arrays!=0 || !(call.getNext() instanceof VarInsnNode local)
                        ||local.getOpcode()!=org.objectweb.asm.Opcodes.ASTORE || local.var!=7)
                    throw new AssertionError("Slice must replace the palette local after the original empty check");
                sliced=true;
            }
            if(call.name.equals("newArrayListWithCapacity")){
                // The liquid lists have keepLiquids ? clipped.size() : 0. The third is unconditional.
                var capacity=previousOp(call);
                if(arrays<2){
                    if(capacity.getOpcode()!=org.objectweb.asm.Opcodes.ICONST_0
                            ||previousOp(capacity).getOpcode()!=org.objectweb.asm.Opcodes.GOTO)
                        throw new AssertionError("Expected conditional liquid buffer");
                    capacity=previousOp(previousOp(capacity));
                }
                if(!sliced||!(capacity instanceof MethodInsnNode size)||!size.name.equals("size")
                        ||!(previousOp(size) instanceof VarInsnNode src)
                        ||src.getOpcode()!=org.objectweb.asm.Opcodes.ALOAD||src.var!=7)
                    throw new AssertionError("Scratch allocation must size the clipped palette");
                arrays++;
            }
            if(call.name.equals("processBlockInfos")){
                if(!sliced||arrays!=3||!(previousOp(previousOp(call)) instanceof VarInsnNode src)
                        ||src.getOpcode()!=org.objectweb.asm.Opcodes.ALOAD||src.var!=7)
                    throw new AssertionError("Processor must receive the clipped palette");
                processed++;
            }
        }
        if(arrays!=3||processed!=1)throw new AssertionError("Unexpected scratch allocation or processor order");
        for(var m:List.of(place,hook))new Analyzer<BasicValue>(new BasicVerifier()).analyzeAndComputeMaxs(target.name,m);
        System.out.println("Keep template slice verified "+(named?"named":"SRG"));
        verifySite(target,named?"createEntityIgnoreException":"m_74543_","painting","TemplateDecor","beforeEntity");
        for(var block:List.of("ChestBlock","CarvedPumpkinBlock")){
            String name="net.minecraft.world.level.block."+block;
            var type=provider.getClassNode(name,false);
            if(!tx.transformClass(env,name,type))throw new AssertionError("Missing hook "+name);
            if(block.equals("ChestBlock"))verifySite(type,named?"isBlockedChestByBlock":"m_51499_","treasureLid","TreasureLid","accessible");
            else verifySite(type,named?"onPlace":"m_6807_","decor","TemplateDecor","decorative");
        }
        System.out.println("Verified painting, pumpkin and chest hooks "+(named?"named":"SRG"));
        var targets=new LinkedHashMap<String,List<String>>();
        var tick=named?"serverTick":"m_151311_";
        var delay=named?"delay":"m_151350_";
        targets.put("net.minecraft.world.level.BaseSpawner",List.of(
                (named?"isNearPlayer":"m_151343_")+"#cageNear",
                (named?"getOrCreateNextSpawnData":"m_253144_")+"#cageCurrent",
                (named?"setNextSpawnData":"m_142667_")+"#cageNext",
                tick+"#cageAttempt",tick+(named?"#cageCheckDev":"#cageCheck"),delay+"#cageReset"));
        targets.put("net.minecraftforge.event.ForgeEventFactory",List.of("checkSpawnPositionSpawner#cagePosition","checkSpawnPlacements#cageEndPredicate"));
        targets.put("net.minecraft.server.level.ServerLevel",List.of((named?"addEntity":"m_8872_")+"#added"));
        if(!named)targets.put("dev.shadowsoffire.apotheosis.spawn.spawner.ApothSpawnerTile$SpawnerLogicExt",
                List.of("isActivated#cageActive",tick+"#cageAttempt",delay+"#cageReset",
                        "checkSpawnRules#cageCheck","checkSpawnPositionSpawner#cagePosition"));
        targets.put("net.minecraft.world.level.chunk.LevelChunk",List.of((named?"setBlockState":"m_6978_")+"#cageRemoved"));
        if(!named)for(String type:List.of("RestlessSpirit","BabySkeleton","DecrepitSkeleton"))
            targets.put("net.mcreator.borninchaosv.procedures."+type+"NaturalnoieUsloviiePoiavlieniiaSushchnostiProcedure",
                    List.of("execute#cageBiome"));
        if(!named)targets.put("net.mcreator.borninchaosv.procedures.DreadHoundSpProcedure",List.of("execute#cageBiome"));
        var watch=provider.getClassNode(WATCH,false);
        var placement=watch.methods.stream().filter(h->h.name.equals("placement")).findFirst().orElseThrow();
        if(calls(placement,"dev/expedition/bridge/content/wda/CagePredicate","evaluate")!=2 ||
                watch.methods.stream().filter(h->h.name.startsWith("lambda$placement$")).mapToInt(h->
                    calls(h,"net/minecraft/world/entity/SpawnPlacements",named?"checkSpawnRules":"m_217074_")).sum()!=2)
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
                    if(key.endsWith("#cageBiome")){
                        if(cls.name.endsWith("/DreadHoundSpProcedure")) {
                            var ids=new ArrayList<String>();
                            for(var insn:handler.instructions)
                                if(insn instanceof LdcInsnNode ldc && ldc.cst instanceof String id && id.contains(":"))ids.add(id);
                            if(!ids.equals(List.of("born_in_chaos_v1:dread_hound")))
                                throw new AssertionError("Shared procedure must target the ordinary hound alone");
                        }
                        if(calls(handler,"dev/expedition/bridge/content/wda/CagePredicate","adapt")!=1
                                || !afterChecksBeforeDimension(m,call))throw new AssertionError("Unsafe BiC injection: "+cls.name);
                    }
                    if(key.endsWith("#added") && calls(handler,WATCH,"addition")!=1)
                        throw new AssertionError("Missing final admission observation");
                    if(key.contains("#cageCheck") && calls(handler,WATCH,"placement")!=1)
                        throw new AssertionError("Missing predicate delegation");
                    int count=found.merge(key,1,Integer::sum);
                    if(count>1 && (key.endsWith("#cageAttempt") || key.endsWith("#cageBiome") || key.contains("#cageCheck")))
                        throw new AssertionError("Duplicate injection "+key);
                }
            }
            if(!found.keySet().equals(new HashSet<>(item.getValue())))
                throw new AssertionError("Missing injection "+cls.name+" expected "+item.getValue()+" got "+found);
            links+=found.size();
        }
        System.out.println("Cage weave "+(named?"named":"SRG")+" verified "+targets.size()+" targets, "+links+" links");
    }

    private static boolean afterChecksBeforeDimension(MethodNode m,MethodInsnNode hook){
        int sky=0,light=0,dimensions=0;
        boolean gamerule=false,exclusion=false,seen=false;
        for(var insn:m.instructions){
            if(insn==hook) {
                if(!gamerule || !exclusion || sky!=2 || light!=2 || dimensions!=0)return false;
                seen=true;
            }
            if(insn instanceof LdcInsnNode ldc && "mushroom_fields".equals(ldc.cst))exclusion=true;
            if(insn instanceof MethodInsnNode c){
                if(c.name.equals("m_46207_"))gamerule=true;
                if(c.name.equals("m_46861_"))sky++;
                if(c.name.equals("m_46803_"))light++;
                if(c.name.equals("m_46472_") && c.owner.equals("net/minecraft/world/level/Level"))dimensions++;
            }
        }
        return seen && dimensions==1;
    }

    // The city view shares the pocket and dimension probes. Inspect the
    // transformed overload and all return sites in both actual mappings.
    private static void verifyCitySpawnHooks(IClassBytecodeProvider provider,IMixinTransformer tx,
                                              MixinEnvironment env,boolean named) throws Exception {
        var target="net.minecraft.world.level.NaturalSpawner";
        var cls=provider.getClassNode(target,false);
        var expected=Map.of("categoryAttempt",named?"spawnCategoryForPosition":"m_47038_",
                "selected",named?"getRandomSpawnMobAt":"m_220429_",
                "typeResult",named?"isValidSpawnPostitionForType":"m_220421_",
                "positionResult",named?"isValidPositionForMob":"m_46991_");
        if(!tx.transformClass(env,target,cls))throw new AssertionError("Missing "+target);
        var found=new HashSet<String>();
        for(var handler:cls.methods){
            int observers=calls(handler,"dev/expedition/bridge/city/CitySpawnGuard","observe");
            if(observers==0)continue;
            String marker="expedition$";
            int start=handler.name.lastIndexOf(marker);
            if(start<0||observers!=1)throw new AssertionError(handler.name);
            String hook=handler.name.substring(start+marker.length());
            if(!found.add(hook)||!expected.containsKey(hook))throw new AssertionError(hook);
            new Analyzer<BasicValue>(new BasicVerifier()).analyze(cls.name,handler);
            int paths=0;
            for(var caller:cls.methods){
                int calls=calls(caller,cls.name,handler.name);
                if(calls==0)continue;
                paths++;
                if(!caller.name.equals(expected.get(hook)))throw new AssertionError(caller.name+" / "+hook);
                new Analyzer<BasicValue>(new BasicVerifier()).analyze(cls.name,caller);
                if(hook.equals("categoryAttempt")){
                    if(calls!=1||!caller.desc.contains("NaturalSpawner$SpawnPredicate;"))throw new AssertionError(caller.desc);
                }else{
                    int returns=0;
                    for(var ins:caller.instructions)if(ins.getOpcode()==org.objectweb.asm.Opcodes.IRETURN ||
                            ins.getOpcode()==org.objectweb.asm.Opcodes.ARETURN)returns++;
                    if(calls!=returns)throw new AssertionError(hook+" covered "+calls+" / "+returns);
                }
            }
            if(paths!=1)throw new AssertionError(hook+" overloads: "+paths);
        }
        if(!found.equals(expected.keySet()))throw new AssertionError(found.toString());
        System.out.println("Verified city spawn search and draw/type/mob returns on NaturalSpawner "+(named?"named":"SRG"));
    }

    private static int calls(MethodNode method,String owner,String name){
        int n=0;
        for(var i:method.instructions)
            if(i instanceof MethodInsnNode c && c.owner.equals(owner) && c.name.equals(name))n++;
        return n;
    }
}
