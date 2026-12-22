package verify;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;
import org.spongepowered.asm.service.IClassBytecodeProvider;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.transformer.IMixinTransformer;

/** Real post-transformation calls on both the normal and overfull exit. No game bootstrap. */
final class TechSupplyWeave {
    static void verify(IClassBytecodeProvider provider,IMixinTransformer tx,MixinEnvironment env,boolean named)
            throws Exception {
        CityWeave.verify(provider,tx,env,named);
        var name="net.minecraft.world.level.storage.loot.LootTable";
        var node=provider.getClassNode(name,false);
        var fill=named?"fill":"m_287188_";
        if(!tx.transformClass(env,name,node))throw new AssertionError("No LootTable transformation");
        int calls=0,exits=0,handlers=0,pre=0,before=0,after=0;
        var routing=new RouteExecution();
        verifyHandlers(provider,tx,env,routing,named);
        verifySource(node,named);
        verifyBrush(provider,tx,env,named);
        verifyUnload(provider,named);
        verifyReceiptPaths(provider,tx,env,named);
        verifyRoom(provider,tx,env,named);
        verifyFreshChunk(provider,tx,env,named);
        verifyMenu(provider,tx,env,named);
        verifyForgeScreen(provider,tx,env);
        if(!named){
            verifyCrate(provider,tx,env);
            verifySpecialInventory(provider,tx,env,routing);
            verifyTransport(provider,tx,env);
            verifyFreight(provider,tx,env);
        }
        routing.verify(named);
        String gem="dev/expedition/bridge/content/wda/GemFill";
        String exterior="dev/expedition/bridge/content/wda/ExteriorFill";
        int outerBefore=0,outerAfter=0,over=0,warnings=0,slots=0;
        delegates(node,"expedition$overflow","overflow",exterior);
        delegates(node,"expedition$prioritize","prioritize",exterior);
        for(var method:node.methods) {
            boolean entry=method.name.equals(fill);
            boolean hook=method.name.endsWith("expedition$techSupply");
            boolean early=method.name.endsWith("expedition$gemBefore");
            if(!entry && !hook && !early)continue;
            boolean generated=false,shuffled=false;
            new Analyzer<BasicValue>(new BasicVerifier()).analyze(node.name,method);
            for(var op:method.instructions) {
                if(entry && op.getOpcode()==Opcodes.RETURN) {
                    var previous=op.getPrevious();
                    while(previous!=null && previous.getOpcode()<0)previous=previous.getPrevious();
                    if(!(previous instanceof MethodInsnNode c) || !c.name.endsWith("expedition$techSupply"))
                        throw new AssertionError("Uncovered native exit");
                    exits++;
                }
                if(op instanceof MethodInsnNode c) {
                    if(entry && c.owner.equals(node.name) && c.desc.endsWith("LootContext;)Lit/unimi/dsi/fastutil/objects/ObjectArrayList;"))
                        generated=true;
                    if(entry && c.owner.equals(node.name) && c.desc.startsWith("(Lit/unimi/dsi/fastutil/objects/ObjectArrayList;I"))
                        shuffled=true;
                    if(entry && c.name.endsWith("expedition$prioritize")){
                        if(!shuffled || !c.desc.endsWith("Lnet/minecraft/util/RandomSource;Ljava/util/List;)V"))
                            throw new AssertionError("Missing shuffled slot list");
                        slots++;
                    }
                    if(entry && c.name.endsWith("expedition$overflow")){
                        if(slots!=1 || exits!=0)throw new AssertionError("Overflow after return");
                        over++;
                    }
                    if(entry && c.owner.equals("org/slf4j/Logger") && c.name.equals("warn")){
                        if(over!=1 || exits!=0)throw new AssertionError("Wrong overflow marker");
                        warnings++;
                    }
                    if(entry && c.name.endsWith("expedition$gemBefore")) {
                        if(!generated || shuffled)throw new AssertionError("Expected after modifiers but before shuffle");
                        pre++;
                    }
                    if(early && c.owner.equals(exterior) && c.name.equals("before"))outerBefore++;
                    if(hook && c.owner.equals(exterior) && c.name.equals("after"))outerAfter++;
                    if(early && c.owner.equals(gem) && c.name.equals("before"))before++;
                    if(hook && c.owner.equals(gem) && c.name.equals("after"))after++;
                    if(entry && c.name.endsWith("expedition$techSupply") && !shuffled)
                        throw new AssertionError("Billed before shuffle");
                    if(entry && c.name.endsWith("expedition$techSupply"))calls++;
                    if(hook && c.owner.equals("dev/expedition/bridge/content/wda/TechSupplyPilot")
                            && c.name.equals("afterFill"))handlers++;
                }
            }
        }
        if(over!=1 || warnings!=1 || slots!=1)throw new AssertionError("Wrong overflow hook count");
        if(calls!=2 || exits!=2 || handlers!=1)throw new AssertionError("Wrong supply hook count: "+calls+"/"+exits+"/"+handlers);
        if(pre!=1 || before!=1 || after!=1)throw new AssertionError("Wrong gem hook count");
        var ctxName="net.minecraft.world.level.storage.loot.LootContext";
        var ctx=provider.getClassNode(ctxName,false);
        if(!tx.transformClass(env,ctxName,ctx) || !ctx.interfaces.contains(gem+"$Scope")
                || ctx.methods.stream().filter(m->m.name.equals("expedition$gemFill")).count()!=2)
            throw new AssertionError("Missing per-context gem identity");
        if(outerBefore!=1 || outerAfter!=1 || !ctx.interfaces.contains(exterior+"$Scope")
                || ctx.methods.stream().filter(m->m.name.equals("expedition$exterior")).count()!=2)
            throw new AssertionError("Missing exterior settlement");
        var vehicle=provider.getClassNode("net.minecraft.world.entity.vehicle.ContainerEntity",false);
        int vehicleFills=0;
        for(var method:vehicle.methods) {
            boolean clear=false;
            for(var op:method.instructions)if(op instanceof MethodInsnNode c) {
                if(c.owner.equals(vehicle.name) && c.desc.equals("(Lnet/minecraft/resources/ResourceLocation;)V")) {
                    var last=op.getPrevious();
                    while(last!=null && last.getOpcode()<0)last=last.getPrevious();
                    if(last instanceof TypeInsnNode cast && cast.getOpcode()==Opcodes.CHECKCAST
                            && cast.desc.equals("net/minecraft/resources/ResourceLocation")) {
                        last=last.getPrevious();
                        while(last!=null && last.getOpcode()<0)last=last.getPrevious();
                    }
                    clear=last!=null && last.getOpcode()==Opcodes.ACONST_NULL;
                }
                if(c.owner.equals(node.name) && c.name.equals(fill)) {
                    if(!clear)throw new AssertionError("Chest vehicle fill before clearing table");
                    vehicleFills++;
                }
            }
        }
        if(vehicleFills!=1)throw new AssertionError("Missing chest vehicle fill");
        System.out.println("Verified exterior settlement: per-context hold, chest vehicle and both native exits");
        verifyTracking(node,fill,ctx);
        if(!named) {
            for(String modifier:java.util.List.of("AffixConvertLootModifier","AffixLootModifier")) {
                String path="dev.shadowsoffire.apotheosis.adventure.loot."+modifier;
                var transformed=provider.getClassNode(path,false);
                if(!tx.transformClass(env,path,transformed))throw new AssertionError("Missing transform: "+modifier);
                if(modifier.equals("AffixLootModifier"))verifyAppend(transformed,"expedition$extraAdded");
                else verifyConversion(transformed);
            }
            var modName="dev.shadowsoffire.apotheosis.adventure.loot.GemLootModifier";
            var mod=provider.getClassNode(modName,false);
            if(!tx.transformClass(env,modName,mod))throw new AssertionError("No Apotheosis transformation");
            verifyAppend(mod,"expedition$gemAdded");
            System.out.println("Verified building affix conversion, extra equipment and gem origins on pinned Apotheosis");
            int adds=0,origins=0,bound=0;
            for(var m:mod.methods) {
                boolean capture=m.name.endsWith("expedition$gemAdded");
                if(!capture && !m.name.equals("doApply"))continue;
                new Analyzer<BasicValue>(new BasicVerifier()).analyze(mod.name,m);
                for(var op:m.instructions)if(op instanceof MethodInsnNode c) {
                    if(!capture && c.owner.endsWith("/ObjectArrayList") && c.name.equals("add"))adds++;
                    if(!capture && c.name.endsWith("expedition$gemAdded")) {
                        if(adds!=1)throw new AssertionError("Gem marked before append");
                        origins++;
                    }
                    if(capture && c.owner.equals(gem) && c.name.equals("appended"))bound++;
                }
            }
            if(adds!=1 || origins!=1 || bound!=1)throw new AssertionError("Gem origin missing or duplicated");
        }
        System.out.println("Verified gem source, pre-shuffle hold, slot settlement "+(named?"named (no Apotheosis)":"SRG + Apotheosis"));
        var box=provider.getClassNode("net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity",false);
        var unpack=box.methods.stream().filter(m->m.name.equals(named?"unpackLootTable":"m_59640_")).findFirst().orElseThrow();
        if(!tx.transformClass(env,box.name.replace('/','.'),box))throw new AssertionError("Missing unopened-box guard");
        var hopper=provider.getClassNode("net.minecraft.world.level.block.entity.HopperBlockEntity",false);
        verifyCompact(provider,box,hopper,unpack,named);
        if(!tx.transformClass(env,hopper.name.replace('/','.'),hopper))throw new AssertionError("Missing hopper guard");
        verifyFlow(hopper,named?"addItem":"m_59331_","(Lnet/minecraft/world/Container;Lnet/minecraft/world/entity/item/ItemEntity;)Z",
                "beforeIntake","collecting","afterIntake","collected");
        guard(hopper,named?"pushItemsTick":"m_155573_","expedition$deferTransfer",false);
        guard(hopper,named?"entityInside":"m_155567_","expedition$deferPickup",false);
        String recovery="dev/expedition/bridge/content/wda/HopperRecovery";
        delegates(hopper,"expedition$saveSlot","write",recovery);
        delegates(hopper,"expedition$readSlot","read",recovery);
        delegates(hopper,"expedition$resumeSlot","done",recovery);
        for(String method:new String[]{named?"load":"m_142466_",named?"saveAdditional":"m_183515_"}){
            var slot=hopper.methods.stream().filter(q->q.name.equals(method)).findFirst().orElseThrow();
            new Analyzer<BasicValue>(new BasicVerifier()).analyze(hopper.name,slot);
            boolean nativeInventory=false,verified=false;
            for(var op:slot.instructions){
                if(op instanceof MethodInsnNode c){
                    if(c.owner.endsWith("/ContainerHelper"))nativeInventory=true;
                    if(c.owner.equals(hopper.name)&&c.name.contains(method.equals("load")||method.equals("m_142466_")
                            ?"expedition$readSlot":"expedition$saveSlot"))verified=nativeInventory;
                }
                if(op.getOpcode()==Opcodes.RETURN&&!verified)throw new AssertionError("Missing hopper inventory proof "+method);
            }
        }
        System.out.println("Verified hopper inventory save/load and resume "+(named?"named":"SRG"));
        guard(box,unpack.name,"expedition$deferOpening",true);
        boolean cleared=false,filled=false;
        for(var op:unpack.instructions) {
            if(op instanceof FieldInsnNode f && f.getOpcode()==Opcodes.PUTFIELD
                    && f.desc.equals("Lnet/minecraft/resources/ResourceLocation;")
                    && f.getPrevious().getOpcode()==Opcodes.ACONST_NULL)cleared=true;
            if(op instanceof MethodInsnNode c && c.owner.equals(node.name) && c.name.equals(fill)) {
                if(!cleared || filled)throw new AssertionError("Unsafe table-consumption order");
                filled=true;
            }
        }
        if(!filled)throw new AssertionError("Missing native fill");
        var hooks=provider.getClassNode("net.minecraftforge.common.ForgeHooks",false);
        boolean assignsId=false;
        for(var m:hooks.methods)if(m.name.equals("loadLootTable"))for(var op:m.instructions)
            if(op instanceof MethodInsnNode call && call.owner.equals(node.name)
                    && call.name.equals("setLootTableId"))assignsId=true;
        if(!assignsId)throw new AssertionError("Forge did not assign original table identity");
        var block=provider.getClassNode("net.minecraft.world.level.block.entity.BlockEntity",false);
        boolean reads=false,writes=false;
        for(var m:block.methods)for(var op:m.instructions)if(op instanceof LdcInsnNode ldc && "ForgeData".equals(ldc.cst)) {
            if(m.name.equals(named?"saveAdditional":"m_183515_"))writes=true;
            if(m.name.equals(named?"load":"m_142466_"))reads=true;
        }
        if(!reads || !writes)throw new AssertionError("Missing ForgeData persistence");
        System.out.println("Verified tech supplies "+(named?"named":"SRG")+": pending guard, hopper tick/pickup, clear before fill, normal and overflow hooks");
    }

    private static final String TRACE="dev/expedition/bridge/content/wda/ApoTrace";
    private static void verifyTracking(ClassNode table,String fill,ClassNode ctx)throws Exception {
        if(!ctx.interfaces.contains(TRACE+"$Scope") ||
                ctx.methods.stream().filter(m->m.name.equals("expedition$trace")).count()!=2)
            throw new AssertionError("Missing building context");
        int begins=0,rolls=0,priority=0,shuffles=0,iterators=0;
        for(var op:table.methods.stream().filter(m->m.name.equals(fill)).findFirst().orElseThrow().instructions)
            if(op instanceof MethodInsnNode c) {
                if(c.name.endsWith("expedition$beginRoll"))begins++;
                if(c.owner.equals(table.name) && c.desc.startsWith("(Lit/unimi/dsi/fastutil/objects/ObjectArrayList;I"))shuffles++;
                if(c.name.endsWith("expedition$prioritize")){
                    if(shuffles!=1)throw new AssertionError("Supply priority before shuffle");
                    priority++;
                }
                if(c.owner.endsWith("/ObjectArrayList") && c.name.equals("iterator")){
                    if(priority!=1)throw new AssertionError("Missing overflow priority before item loop");
                    iterators++;
                }
                if(c.owner.equals(table.name) && c.desc.endsWith("LootContext;)Lit/unimi/dsi/fastutil/objects/ObjectArrayList;")) {
                    if(begins!=1)throw new AssertionError("Record before generating items");
                    rolls++;
                }
            }
        if(begins!=1 || rolls!=1 || shuffles!=1 || priority!=1 || iterators!=1)throw new AssertionError("Unexpected roll count");
        delegates(table,"expedition$beginRoll","begin");
    }
    private static void verifyCompact(IClassBytecodeProvider provider,ClassNode box,ClassNode hopper,
            MethodNode unpack,boolean named)throws Exception {
        String path="net.minecraft.world.level.block.entity.";
        var dropper=provider.getClassNode(path+"DropperBlockEntity",false);
        var parent=provider.getClassNode(path+"DispenserBlockEntity",false);
        if(!dropper.superName.equals(parent.name) || !parent.superName.equals(box.name) || !hopper.superName.equals(box.name))
            throw new AssertionError("Small container inheritance mismatch");
        String size=named?"getContainerSize":"m_6643_";
        for(var type:java.util.List.of(hopper,parent,dropper)){
            if(type.methods.stream().anyMatch(m->m.name.equals(unpack.name) && m.desc.equals(unpack.desc)))
                throw new AssertionError("Custom unpack bypass "+type.name);
            var method=type.methods.stream().filter(m->m.name.equals(size) && m.desc.equals("()I")).findFirst();
            if(type==dropper){
                if(method.isPresent())throw new AssertionError("Custom dropper size");
                continue;
            }
            var code=method.orElseThrow().instructions;
            var ops=java.util.Arrays.stream(code.toArray()).filter(i->i.getOpcode()>=0).toList();
            if(type==hopper){
                if(ops.size()!=4 || !(ops.get(1) instanceof FieldInsnNode items) || items.getOpcode()!=Opcodes.GETFIELD
                        || !(ops.get(2) instanceof MethodInsnNode read) || !read.name.equals("size")
                        || ops.get(3).getOpcode()!=Opcodes.IRETURN)throw new AssertionError("Hopper storage changed");
                boolean initialized=false;
                for(var m:type.methods)if(m.name.equals("<init>"))for(var op:m.instructions)
                    if(op instanceof FieldInsnNode write && write.getOpcode()==Opcodes.PUTFIELD && write.name.equals(items.name)
                            && write.getPrevious() instanceof MethodInsnNode make && make.owner.equals("net/minecraft/core/NonNullList")
                            && make.getPrevious().getPrevious().getOpcode()==Opcodes.ICONST_5)initialized=true;
                if(!initialized)throw new AssertionError("Hopper backing slots changed");
            }else if(ops.size()!=2 || ops.get(1).getOpcode()!=Opcodes.IRETURN
                    || !(ops.get(0) instanceof IntInsnNode literal && literal.operand==9))
                throw new AssertionError("Unsupported compact container size "+type.name);
        }
        System.out.println("Verified compact loot containers 5/9 and inherited unpack: "+(named?"named":"SRG"));
    }
    private static void verifyFreshChunk(IClassBytecodeProvider provider,IMixinTransformer tx,MixinEnvironment env,
                                         boolean named)throws Exception{
        String name="net.minecraft.world.level.chunk.LevelChunk";
        String desc="(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/chunk/ProtoChunk;Lnet/minecraft/world/level/chunk/LevelChunk$PostLoadProcessor;)V";
        var chunk=provider.getClassNode(name,false);
        if(!tx.transformClass(env,name,chunk))throw new AssertionError("No chunk transformation");
        delegates(chunk,"expedition$freshLoot","promoted","dev/expedition/bridge/content/wda/NaturalBuildings");
        int hits=0,returns=0,construction=0;
        for(var method:chunk.methods){
            boolean target=method.name.equals("<init>") && method.desc.equals(desc);
            boolean hook=false;
            for(var op:method.instructions){
                if(op instanceof MethodInsnNode call && call.name.endsWith("expedition$freshLoot")){
                    if(!target)throw new AssertionError("Old chunk constructor was patched");
                    hook=true;hits++;
                }
                if(target && op.getOpcode()==Opcodes.RETURN){
                    if(!hook)throw new AssertionError("Missing fresh chunk hook");
                    returns++;
                }
            }
            if(target)new Analyzer<BasicValue>(new BasicVerifier()).analyze(chunk.name,method);
        }
        var map=provider.getClassNode("net.minecraft.server.level.ChunkMap",false);
        for(var method:map.methods)for(var op:method.instructions)
            if(op instanceof MethodInsnNode call && call.owner.equals(chunk.name)
                    && call.name.equals("<init>") && call.desc.equals(desc))construction++;
        if(hits!=1 || returns!=1 || construction!=1)throw new AssertionError("Promotion boundary changed");
        System.out.println("Verified fresh LevelChunk promotion only: "+(named?"named":"SRG"));
    }
    private static void delegates(ClassNode owner,String suffix,String target)throws Exception {
        delegates(owner,suffix,target,TRACE);
    }
    private static void delegates(ClassNode owner,String suffix,String target,String type)throws Exception {
        var m=owner.methods.stream().filter(a->a.name.endsWith(suffix)).findFirst().orElseThrow();
        new Analyzer<BasicValue>(new BasicVerifier()).analyze(owner.name,m);
        int calls=0;
        for(var op:m.instructions)if(op instanceof MethodInsnNode c && c.owner.equals(type) && c.name.equals(target))calls++;
        if(calls!=1)throw new AssertionError("Wrong capture "+target);
    }
    private static MethodNode apply(ClassNode node)throws Exception {
        var method=node.methods.stream().filter(m->m.name.equals("doApply")).findFirst().orElseThrow();
        new Analyzer<BasicValue>(new BasicVerifier()).analyze(node.name,method);
        return method;
    }
    private static void verifyConversion(ClassNode mod)throws Exception {
        int starts=0,edits=0,ends=0,returns=0;
        for(var op:apply(mod).instructions) {
            if(op instanceof MethodInsnNode c) {
                if(c.name.endsWith("expedition$conversionStart"))starts++;
                if(c.name.equals("createLootItem") && c.owner.endsWith("/LootController")) {
                    if(starts!=1)throw new AssertionError("Missing pre-conversion state");
                    edits++;
                }
                if(c.name.endsWith("expedition$conversionEnd"))ends++;
            }
            if(op.getOpcode()==Opcodes.ARETURN) {
                if(++returns!=ends)throw new AssertionError("Missing completion on modifier exit");
            }
        }
        if(starts!=1 || edits!=1 || ends<1 || ends!=returns)throw new AssertionError("Modifier changed");
        delegates(mod,"expedition$conversionStart","original");
        delegates(mod,"expedition$conversionEnd","converted");
    }
    private static void verifyForgeScreen(IClassBytecodeProvider provider,IMixinTransformer tx,MixinEnvironment env)
            throws Exception {
        String name="net.minecraftforge.network.NetworkHooks";
        var c=provider.getClassNode(name,false);
        if(!tx.transformClass(env,name,c))throw new AssertionError("Missing Forge screen scope");
        int overloads=0;
        for(var m:c.methods)if(m.name.equals("openScreen")){
            boolean leaf=m.desc.contains("Ljava/util/function/Consumer;");
            int enter=0,created=0,bound=0,post=0,leave=0,returns=0;
            for(var op:m.instructions){
                if(op instanceof MethodInsnNode call){
                    if(call.name.endsWith("expedition$screenStart"))enter++;
                    if((call.name.equals("createMenu") || call.name.equals("m_7208_")) && enter==1)created++;
                    if(call.name.endsWith("expedition$screenBound") && created==1)bound++;
                    if(call.name.equals("post") && bound==1)post++;
                    if(call.name.endsWith("expedition$screenEnd"))leave++;
                }
                if(op.getOpcode()==Opcodes.RETURN && leaf && ++returns!=leave)throw new AssertionError("Missing screen exit");
            }
            if(!leaf && enter+leave!=0)throw new AssertionError("Double Forge frame");
            if(leaf){
                new Analyzer<BasicValue>(new BasicVerifier()).analyze(c.name,m);
                if(enter!=1 || created!=1 || bound!=1 || post!=1 || returns!=3 || leave!=3)
                    throw new AssertionError("Forge screen order");
            }
            overloads++;
        }
        if(overloads!=3)throw new AssertionError("Missing Forge overloads");
        System.out.println("Verified custom Forge screen and all exits before player interaction");
    }
    private static void verifyMenu(IClassBytecodeProvider provider,IMixinTransformer tx,MixinEnvironment env,boolean named) throws Exception {
        var name="net.minecraft.server.level.ServerPlayer";
        var player=provider.getClassNode(name,false);
        if(!tx.transformClass(env,name,player) || !player.interfaces.contains("dev/expedition/bridge/content/wda/MenuWindow$Scope"))
            throw new AssertionError("Missing menu window");
        var method=player.methods.stream().filter(m->m.name.equals(named?"openMenu":"m_5893_")
            && m.desc.equals("(Lnet/minecraft/world/MenuProvider;)Ljava/util/OptionalInt;")).findFirst().orElseThrow();
        new Analyzer<BasicValue>(new BasicVerifier()).analyze(player.name,method);
        int begins=0,exits=0,ends=0;boolean created=false,bound=false,posted=false,covered=false;
        for(var op:method.instructions) {
            if(op instanceof MethodInsnNode c){
                if(c.name.endsWith("expedition$openStart"))begins++;
                if(c.name.equals(named?"createMenu":"m_7208_") && begins==1)created=true;
                if(c.name.endsWith("expedition$openBound") && created)bound=true;
                if(c.name.equals("post") && bound)posted=true;
                if(c.name.endsWith("expedition$openEnd")){ends++;if(posted)covered=true;}
            }
            if(op.getOpcode()==Opcodes.ARETURN && ++exits!=ends)throw new AssertionError("Uncovered menu return");
        }
        if(begins!=1 || !covered || exits!=ends)throw new AssertionError("Menu handoff order");
        System.out.println("Verified menu scope through Forge open event and all ordinary returns");
    }

    private static void verifyCrate(IClassBytecodeProvider provider,IMixinTransformer tx,MixinEnvironment env) throws Exception {
        var name="blusunrize.immersiveengineering.common.blocks.wooden.WoodenCrateBlockEntity";
        var box=provider.getClassNode(name,false);
        if(!tx.transformClass(env,name,box))throw new AssertionError("Missing IE hooks");
        int paths=0;
        for(var m:box.methods)if(m.name.equals("getInventory") || m.name.equals("getBlockEntityDrop")){
            new Analyzer<BasicValue>(new BasicVerifier()).analyze(box.name,m);
            var want=m.name.equals("getInventory")?"expedition$engineerList":"expedition$engineerDrop";
            boolean seen=false;
            for(var op:m.instructions){
                if(op instanceof MethodInsnNode call && call.name.endsWith(want)) {seen=true;paths++;}
                if(!seen && op instanceof FieldInsnNode field && field.name.equals("inventory"))
                    throw new AssertionError("IE list accessed before settlement");
            }
            if(!seen)throw new AssertionError(want);
        }
        if(paths!=2)throw new AssertionError("IE paths "+paths);
        int init=0,cap=0;
        for(var m:box.methods)for(var op:m.instructions){
            if(m.name.equals("<init>") && op instanceof MethodInsnNode c && c.owner.endsWith("/IEInventoryHandler") && c.name.equals("<init>")){
                var self=c.getPrevious();
                if(!(self instanceof VarInsnNode v) || v.var!=0 || !(self.getPrevious() instanceof IntInsnNode n) || n.operand!=27)
                    throw new AssertionError("IE crate slot binding changed");
                init++;
            }
            if(m.name.equals("getCapability") && op instanceof FieldInsnNode f && f.name.equals("inventoryCap"))cap++;
        }
        if(init!=1 || cap!=1)throw new AssertionError("IE crate capability changed "+init+"/"+cap);
        System.out.println("Verified engineer crate backing list and packing calls");
    }

    private static void verifyRoom(IClassBytecodeProvider provider,IMixinTransformer tx,MixinEnvironment env,boolean named) throws Exception {
        var prefix="net.minecraft.world.level.levelgen.feature.";
        var scope=provider.getClassNode(prefix+"FeaturePlaceContext",false);
        if(!tx.transformClass(env,prefix+"FeaturePlaceContext",scope)
                || !scope.interfaces.contains("dev/expedition/bridge/content/wda/RoomOrigin$Scope"))
            throw new AssertionError("Missing feature context scope");
        var room=provider.getClassNode(prefix+"MonsterRoomFeature",false);
        if(!tx.transformClass(env,prefix+"MonsterRoomFeature",room))throw new AssertionError("Missing room source");
        var order=new java.util.ArrayList<String>();
        for(var m:room.methods)if(m.name.equals(named?"place":"m_142674_") || m.name.contains("expedition$room")){
            new Analyzer<BasicValue>(new BasicVerifier()).analyze(room.name,m);
            for(var op:m.instructions)if(op instanceof MethodInsnNode c){
                if(c.name.equals(named?"setLootTable":"m_222766_"))order.add("chest");
                if(c.name.endsWith("expedition$roomPlaced")){
                    var prior=c.getPrevious();
                    while(prior!=null && prior.getOpcode()<0)prior=prior.getPrevious();
                    if(!(prior instanceof VarInsnNode v) || v.var!=21)throw new AssertionError("Not the chest position");
                    order.add("record");
                }
                if(c.name.equals(named?"setEntityId":"m_252803_"))order.add("spawner");
                if(c.name.endsWith("expedition$roomFinish"))order.add("seal");
            }
        }
        if(!order.equals(java.util.List.of("chest","record","spawner","seal")))throw new AssertionError(order);
        System.out.println("Verified monster room position capture and successful spawner boundary");
    }

    private static void verifyFlow(ClassNode owner,String name,String desc,String before,String start,String after,String finish)throws Exception{
        var m=owner.methods.stream().filter(method->method.name.equals(name)&&method.desc.equals(desc)).findFirst().orElseThrow();
        new Analyzer<BasicValue>(new BasicVerifier()).analyze(owner.name,m);
        String path="dev/expedition/bridge/content/wda/GroundSensors";
        delegates(owner,"expedition$"+before,start,path);delegates(owner,"expedition$"+after,finish,path);
        int stage=0;
        for(var ins:m.instructions)if(ins instanceof MethodInsnNode c){
            if(c.name.endsWith("expedition$"+before)&&stage==0)stage=1;
            else if(c.owner.equals(owner.name)&&c.getOpcode()==Opcodes.INVOKESTATIC&&stage==1)stage=2;
            else if(c.name.endsWith("expedition$"+after)&&stage==2)stage=3;
            else if(c.name.endsWith("expedition$"+before)||c.name.endsWith("expedition$"+after))throw new AssertionError(desc);
        }
        if(stage!=3)throw new AssertionError("Ground transfer ordering "+name);
        System.out.println("Verified ground transfer "+name);
    }
    private static void verifyReceiptPaths(IClassBytecodeProvider provider,IMixinTransformer tx,MixinEnvironment env,
                                           boolean named)throws Exception {
        String observer="dev/expedition/bridge/content/wda/NativeTransfers";
        String suffix=named?"Named":"Srg";
        for(String[] route:new String[][]{
            {"net.minecraft.world.entity.item.ItemEntity","playerTouch","m_6123_","pickup","receive"},
            {"net.minecraft.world.entity.ai.behavior.BehaviorUtils","throwItem","m_217133_","gift","thrown"},
            {"net.minecraft.advancements.AdvancementRewards","grant","m_9989_","award","award","overflow","thrown"},
            {"net.silentchaos512.lib.util.PlayerUtils","giveItem","giveItem","packageStore","receive","packageDrop","thrown"}}){
            String name=route[0];
            if(named && name.startsWith("net.silent"))continue;
            var node=provider.getClassNode(name,false);
            if(!tx.transformClass(env,name,node))throw new AssertionError("No receipt transformation "+name);
            if(name.endsWith(".ItemEntity")){
                verifyFlow(node,named?"merge":"m_32017_","(Lnet/minecraft/world/entity/item/ItemEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/item/ItemEntity;Lnet/minecraft/world/item/ItemStack;)V",
                        "beforeMerge","merging","afterMerge","merged");
                var travel=node.methods.stream().filter(m->m.name.equals("changeDimension") && m.desc.contains("ITeleporter;")).findFirst().orElseThrow();
                new Analyzer<BasicValue>(new BasicVerifier()).analyze(node.name,travel);
                delegates(node,"expedition$afterTravel","travelled","dev/expedition/bridge/content/wda/GroundSensors");
                var paths=new java.util.ArrayList<String>();
                for(var ins:travel.instructions)if(ins instanceof MethodInsnNode call){
                    if(call.name.equals("changeDimension") && call.getOpcode()==Opcodes.INVOKESPECIAL)paths.add("change");
                    if(call.name.endsWith("expedition$afterTravel"))paths.add("observe");
                    if(call.owner.equals(node.name)&&call.desc.equals("()V"))paths.add("neighbours");
                }
                if(!paths.equals(java.util.List.of("change","observe","neighbours")))throw new AssertionError("Item travel "+paths);
            }
            var calls=new java.util.ArrayList<String>();var expected=new java.util.ArrayList<String>();
            for(int i=3;i<route.length;i+=2){
                String hook="expedition$"+route[i]+suffix;
                delegates(node,hook,route[i+1],observer);
                expected.add(hook);
            }
            for(var method:node.methods)if(method.name.equals(route[named?1:2])){
                new Analyzer<BasicValue>(new BasicVerifier()).analyze(node.name,method);
                for(var op:method.instructions)if(op instanceof MethodInsnNode c)
                    for(var hook:expected)if(c.name.endsWith(hook))calls.add(hook);
            }
            if(!calls.equals(expected))throw new AssertionError(name+" receipt dispatch "+calls);
        }
        System.out.println("Verified inventory receipt routes: "+(named?"named":"SRG + Silent Lib"));
    }
    private static void verifyUnload(IClassBytecodeProvider provider,boolean named)throws Exception {
        var map=provider.getClassNode("net.minecraft.server.level.ChunkMap",false);
        int saved=0,unloaded=0;
        for(var m:map.methods){
            var trace=new java.util.ArrayList<String>();
            for(var op:m.instructions)if(op instanceof MethodInsnNode c){
                if(c.name.equals("<init>") && c.owner.endsWith("/ChunkEvent$Unload"))trace.add("unload");
                if(c.name.equals("<init>") && c.owner.endsWith("/ChunkDataEvent$Save"))trace.add("event");
                if(c.owner.equals(map.name) && c.name.equals(named?"save":"m_140258_"))trace.add("save");
                if(c.owner.endsWith("/ServerLevel") && c.desc.equals("(Lnet/minecraft/world/level/chunk/LevelChunk;)V"))trace.add("clear");
                if(c.owner.endsWith("/ChunkSerializer") && c.name.equals(named?"write":"m_63454_"))trace.add("serialize");
                if(c.owner.equals(map.name) && c.desc.equals("(Lnet/minecraft/world/level/ChunkPos;Lnet/minecraft/nbt/CompoundTag;)V"))trace.add("write");
            }
            if(trace.equals(java.util.List.of("unload","save","clear")))unloaded++;
            if(trace.equals(java.util.List.of("serialize","event","write")))saved++;
        }
        if(saved!=1 || unloaded!=1)throw new AssertionError("Unknown Forge unload order "+unloaded+"/"+saved);
        System.out.println("Verified Forge unload, serialized witness and brush result: "+(named?"named":"SRG"));
    }
    private static void verifyBrush(IClassBytecodeProvider provider,IMixinTransformer tx,MixinEnvironment env,boolean named)
            throws Exception {
        String name="net.minecraft.world.level.block.entity.BrushableBlockEntity";
        var node=provider.getClassNode(name,false);
        if(!tx.transformClass(env,name,node))throw new AssertionError("No brush transformation");
        delegates(node,"expedition$selected","selected","dev/expedition/bridge/content/wda/NativeRewards");
        var selected=new java.util.ArrayList<String>();var dropped=new java.util.ArrayList<String>();
        String hook=named?"expedition$brushNamed":"expedition$brushSrg";
        int delegates=0;
        for(var m:node.methods){
            boolean select=m.name.equals(named?"unpackLootTable":"m_276797_");
            boolean drop=m.name.equals(named?"dropContent":"m_276934_");
            boolean handler=m.name.endsWith(hook);
            if(!select && !drop && !handler)continue;
            new Analyzer<BasicValue>(new BasicVerifier()).analyze(node.name,m);
            for(var op:m.instructions){
                if(select && op instanceof FieldInsnNode f && f.getOpcode()==Opcodes.PUTFIELD){
                    if(f.name.equals(named?"item":"f_276563_"))selected.add("item");
                    if(f.name.equals(named?"lootTable":"f_276466_"))selected.add("clear");
                }
                if(op instanceof MethodInsnNode c){
                    if(select && c.name.endsWith("expedition$selected"))selected.add("select");
                    if(drop && c.name.endsWith(hook))delegates++;
                    if(c.name.equals(named?"addFreshEntity":"m_7967_"))dropped.add(handler?"spawn":"duplicate");
                    if(handler && c.owner.endsWith("/NativeRewards") && c.name.equals("dropped"))dropped.add("observe");
                }
            }
        }
        if(delegates!=1 || !selected.equals(java.util.List.of("item","select","clear"))
                || !dropped.equals(java.util.List.of("spawn","observe")))
            throw new AssertionError("Brush route "+delegates+" "+selected+" "+dropped);
    }
    private static void verifySource(ClassNode table,boolean named)throws Exception {
        delegates(table,"expedition$sideResult","generated","dev/expedition/bridge/content/wda/NativeRewards");
        int top=0,raw=0;
        for(var method:table.methods) {
            boolean list=method.name.equals(named?"getRandomItems":"m_230922_") && method.desc.startsWith("(Lnet/minecraft/world/level/storage/loot/LootContext;)");
            boolean child=method.name.equals(named?"getRandomItemsRaw":"m_79131_") && method.desc.startsWith("(Lnet/minecraft/world/level/storage/loot/LootContext;");
            if(!list && !child)continue;
            new Analyzer<BasicValue>(new BasicVerifier()).analyze(table.name,method);
            var order=new java.util.ArrayList<String>();
            for(var op:method.instructions) {
                if(op instanceof MethodInsnNode c) {
                    if(c.name.endsWith("expedition$rawBegin"))order.add("capture");
                    if(c.name.endsWith("expedition$childBegin"))order.add("enter");
                    if(c.name.endsWith("expedition$childEnd"))order.add("exit");
                    if(c.name.endsWith("expedition$beforeModifiers"))order.add("snapshot");
                    if(c.name.endsWith("expedition$sideResult"))order.add("result");
                    if(c.owner.equals(table.name) && c.name.equals(named?"getRandomItemsRaw":"m_79131_"))order.add("draw");
                    if(c.owner.equals("net/minecraftforge/common/ForgeHooks") && c.name.equals("modifyLoot"))order.add("modify");
                }
                if(op.getOpcode()==Opcodes.RETURN)order.add("return");
            }
            if(list) {
                if(!order.equals(java.util.List.of("capture","draw","snapshot","modify","result")))throw new AssertionError(order);
                top++;
            } else {
                if(!order.equals(java.util.List.of("enter","exit","return")))throw new AssertionError(order);
                raw++;
            }
        }
        if(top!=1 || raw!=1)throw new AssertionError("Missing original roll boundary");
        System.out.println("Verified signed city raw child boundaries before Forge global modifiers");
    }
    private static void verifyAppend(ClassNode mod,String hook)throws Exception {
        int adds=0,captured=0;
        for(var op:apply(mod).instructions)if(op instanceof MethodInsnNode c) {
            if(c.owner.endsWith("/ObjectArrayList") && c.name.equals("add"))adds++;
            if(c.name.endsWith(hook)) {
                if(adds!=1)throw new AssertionError("Captured before append");
                captured++;
            }
        }
        if(captured!=1 || adds!=1)throw new AssertionError("Changed append path");
        delegates(mod,hook,"appended");
    }

    private static void verifyFreight(IClassBytecodeProvider provider,IMixinTransformer tx,MixinEnvironment env)
            throws Exception {
        String belt="com.simibubi.create.content.kinetics.belt.";
        String basin="com.simibubi.create.content.processing.basin.Basin";
        String[][] paths={
            {"blusunrize.immersiveengineering.common.blocks.metal.FluidPumpBlockEntity","outputFluid","fill","iePump"},
            {"blusunrize.immersiveengineering.common.blocks.metal.FluidPipeBlockEntity$PipeFluidHandler","fill","fill","iePipe"},
            {"blusunrize.immersiveengineering.common.blocks.wooden.WoodenBarrelBlockEntity","tickServer","fill","ieBarrel"},
            {"blusunrize.immersiveengineering.common.blocks.multiblocks.logic.CokeOvenLogic","tickServer","getStackInSlot","coal","getStackInSlot","fill","coked","canStart","fillFluidContainer","canEnd"},
            {"com.simibubi.create.content.fluids.drain.ItemDrainBlockEntity","continueProcessing","emptyItem","beginEmpty","emptyItem","fill","endEmpty"},
            {"com.simibubi.create.content.fluids.spout.SpoutBlockEntity","whenItemHeld","fillCycle","handleProcessingOnItem","setFluid","endFill"},
            {"com.simibubi.create.content.fluids.FluidNetwork","tick","startPump","drainKind","drainAmount","fillTarget"},
            {basin+"Recipe","apply","beforeRecipe","extractItem","extractItem","getRequiredAmount","getFluidInTank","shrink","rollResults","acceptOutputs","recipeResult"},
            {basin+"BlockEntity","acceptOutputs","acceptOutputsInner","forbidInsertion","acceptedOutputs"},
            {basin+"BlockEntity","write","serializeNBT","serializeNBT","saveMachine"},
            {basin+"BlockEntity","read","deserializeNBT","deserializeNBT","readMachine"},
            {basin+"BlockEntity","tick","resumeMachine"},
            {basin+"BlockEntity","tryClearingSpoutputOverflow","beforeSpout","insertItemStacked","insertItemStacked","afterSpout"},
            {basin+"Block","lambda$updateEntityAfterFallOn$3","enterBasin","insertItem","m_146870_","enteredBasin"},
            {basin+"Block","lambda$use$2","beforeWater","tryEmptyItemIntoBE","afterWater"},
            {basin+"Block","lambda$use$2","beforeTake","m_150079_","setStackInSlot","onEmptied","afterTake"},
            {"net.minecraftforge.items.VanillaInventoryCodeHooks","lambda$extractHook$0","beforePull","extractItem","extractItem","m_6836_","afterPull"},
            {"net.minecraftforge.items.VanillaInventoryCodeHooks","lambda$insertHook$2","beforeDispatch","putStackInInventoryAllSlots","afterDispatch"},
            {"net.minecraftforge.items.VanillaInventoryCodeHooks","putStackInInventoryAllSlots","bindDispatch","insertStack"},
            {"com.simibubi.create.content.logistics.tunnel.BrassTunnelBlockEntity","setStackToDistribute","sendData","loaded"},
            {"com.simibubi.create.content.logistics.tunnel.BrassTunnelBlockEntity","distribute","startSplit","insertIntoTunnel","insertIntoTunnel","copyStackWithSize","notifyUpdate","endSplit"},
            {"com.simibubi.create.content.logistics.tunnel.BrassTunnelBlockEntity","insertIntoTunnel","offer","handleInsertion","remainder","air","m_7967_","remainder"},
            {"com.simibubi.create.content.kinetics.saw.SawBlockEntity","insertItem","enter","clear","insertItem","m_146870_","accepted"},
            {"com.simibubi.create.content.kinetics.saw.SawBlockEntity","applyRecipe","beforeRecipe","getRecipes","clear","setStackInSlot","products"},
            {"com.simibubi.create.content.kinetics.saw.SawBlockEntity","tick","sendToBelt","handleInsertion","leftover","setStackInSlot","sent","air","m_7967_","clear","cleared"},
            {"com.simibubi.create.content.kinetics.crusher.CrushingWheelControllerBlockEntity","intakeItem","enter","clear","setStackInSlot","m_146870_","accepted"},
            {"com.simibubi.create.content.kinetics.crusher.CrushingWheelControllerBlockEntity","applyRecipe","beforeRecipe","findRecipe","clear","rollResults","setStackInSlot","products"},
            {"com.simibubi.create.content.kinetics.crusher.CrushingWheelControllerBlockEntity","tick","sendToBelt","handleInsertion","leftover","setStackInSlot","sent","air","m_7967_","clear","cleared"},
            {belt+"transport.BeltCrusherInteractionHandler","checkForCrushers","crusher","m_41777_","insertItemStacked","consumed","notifyUpdate"},
            {"com.simibubi.create.content.kinetics.millstone.MillstoneBlock","m_5548_","fall","insertItem","m_146870_","inMill"},
            {"com.simibubi.create.content.kinetics.millstone.MillstoneBlock","lambda$use$0","opening","m_150079_","setStackInSlot","sendData","taken"},
            {"com.simibubi.create.content.kinetics.millstone.MillstoneBlockEntity","process","beforeGrind","m_41774_","rollResults","afterGrind"},
            {"com.simibubi.create.content.kinetics.saw.SawBlockEntity","write","serializeNBT","saveMachine"},
            {"com.simibubi.create.content.kinetics.saw.SawBlockEntity","read","deserializeNBT","readMachine"},
            {"com.simibubi.create.content.kinetics.saw.SawBlockEntity","tick","resumeMachine"},
            {"com.simibubi.create.content.kinetics.crusher.CrushingWheelControllerBlockEntity","write","serializeNBT","saveMachine"},
            {"com.simibubi.create.content.kinetics.crusher.CrushingWheelControllerBlockEntity","read","deserializeNBT","readMachine"},
            {"com.simibubi.create.content.kinetics.crusher.CrushingWheelControllerBlockEntity","tick","resumeMachine"},
            {"com.simibubi.create.content.kinetics.millstone.MillstoneBlockEntity","write","serializeNBT","saveMachine"},
            {"com.simibubi.create.content.kinetics.millstone.MillstoneBlockEntity","read","deserializeNBT","readMachine"},
            {"com.simibubi.create.content.kinetics.millstone.MillstoneBlockEntity","tick","resumeMachine"},
            {"com.simibubi.create.content.logistics.tunnel.BrassTunnelBlockEntity","write","m_128365_","saveMachine"},
            {"com.simibubi.create.content.logistics.tunnel.BrassTunnelBlockEntity","read","m_41712_","readMachine"},
            {"com.simibubi.create.content.logistics.tunnel.BrassTunnelBlockEntity","tick","resumeMachine"},
            {belt+"behaviour.DirectBeltInputBehaviour","defaultInsertionCallback","emptySaw","getCapability","m_41777_","insertItemStacked","feed"},
            {belt+"BeltBlock","lambda$entityInside$0","beforeBelt","insertItem","afterBelt"},
            {belt+"transport.BeltFunnelInteractionHandler","checkForFunnels","simulate","insert","beforeOutlet","insert","afterOutlet"},
            {belt+"BeltBlockEntity","write","getInventory","write","stamp"},
            {belt+"BeltBlockEntity","read","getInventory","read","restore"},
            {belt+"BeltBlockEntity","tick","resume","getInventory","tick"},
            {belt+"BeltBlockEntity","tryInsertingFromSide","beforeCopy","copy","addItem","acceptedCopy"},
            {belt+"transport.BeltInventory","tick","handleInsertion","remove","removedSource","eject"},
            {belt+"transport.BeltInventory","applyToEachWithin","apply","didntChangeFrom","getOutputs","addAll","add","processed"},
            {belt+"transport.BeltInventory","addItem","add","queued"},
            {belt+"transport.BeltInventory","eject","prepareEjection","m_7967_","ejected"},
            {"com.simibubi.create.content.logistics.funnel.FunnelBlock","m_7892_","beforeFunnel","tryInsert","afterFunnel"},
            {"com.simibubi.create.foundation.blockEntity.behaviour.inventory.InvManipulationBehaviour","insert","funnelTarget","insertItemStacked"},
            {"blusunrize.immersiveengineering.common.blocks.metal.conveyors.ExtractConveyor","lambda$tickServer$1","beforeConveyorDraw","extractItem","extractItem","observeConveyorDrop","m_7967_","onItemDeployed","afterConveyorDraw"},
            {"com.simibubi.create.content.logistics.funnel.FunnelBlockEntity","activateExtractor","beforeFunnelDraw","extract","extract","observeFunnelDrop","m_7967_","afterFunnelDraw"},
            {"com.simibubi.create.foundation.blockEntity.behaviour.inventory.InvManipulationBehaviour","extract","selectedExtractor","extract","extract"},
            {"blusunrize.immersiveengineering.api.utils.ItemUtils","lambda$tryInsertEntity$0","insertItem","realInsertion","insertItem","afterInsertion"}
        };
        var nodes=new java.util.HashMap<String,ClassNode>();
        for(var path:paths){
            var name=path[0];var node=nodes.get(name);
            if(node==null){
                node=provider.getClassNode(name,false);
                if(!tx.transformClass(env,name,node))throw new AssertionError("Missing logistics hook "+name);
                nodes.put(name,node);
                int linked=0;
                for(var method:node.methods)for(var ins:method.instructions)
                    if(ins instanceof MethodInsnNode call && (call.owner.endsWith("/OvenWitness")||call.owner.contains("/LiquidLinks$")||call.owner.endsWith("/BasinWater$Pump")||call.owner.endsWith("/Freight")||call.owner.endsWith("/FreightMachines")||call.owner.endsWith("/MillFreight")||call.owner.endsWith("/BasinFreight")||call.owner.endsWith("/ExternalDraw")))linked++;
                if(linked==0)throw new AssertionError("Missing handoff "+name);
            }
            var m=node.methods.stream().filter(f->f.name.equals(path[1])
                    &&(!path[1].equals("extract")||f.desc.contains("Ljava/util/function/Predicate;"))
                    &&(!name.equals(basin+"Recipe")||f.desc.endsWith("Recipe;Z)Z"))).findFirst().orElseThrow();
            new Analyzer<BasicValue>(new BasicVerifier()).analyze(node.name,m);
            // A server save/read may return before the final packet branch.
            // Verify every return in the transformed method, not just one name.
            if(path[path.length-1].equals("saveMachine")||path[path.length-1].equals("readMachine")){
                int returns=0;
                for(var op:m.instructions)if(op.getOpcode()==Opcodes.RETURN){
                    returns++;
                    var prev=op.getPrevious();
                    while(prev!=null&&prev.getOpcode()<0)prev=prev.getPrevious();
                    if(!(prev instanceof MethodInsnNode c)||!c.owner.equals(node.name)
                            ||!c.name.contains("expedition$"+path[path.length-1]))
                        throw new AssertionError("Missing machine checkpoint at return "+name+"/"+m.name);
                }
                if(returns==0)throw new AssertionError("No machine return "+name);
            }
            if(path[path.length-1].equals("resumeMachine")){
                var first=m.instructions.getFirst();
                while(first!=null&&!(first instanceof MethodInsnNode))first=first.getNext();
                // Mixin may allocate CallbackInfo first, but no native tick call may precede the hook.
                for(var op=first;op!=null;op=op.getNext())if(op instanceof MethodInsnNode c){
                    if(c.owner.equals(node.name)&&c.name.contains("expedition$resumeMachine"))break;
                    if(!c.owner.endsWith("/CallbackInfo"))throw new AssertionError("Late machine resume "+name);
                }
                if(name.endsWith("BrassTunnelBlockEntity")&&!node.interfaces.contains("dev/expedition/bridge/content/wda/MachineRecovery$Tunnel"))
                    throw new AssertionError("Missing native tunnel buffer accessor");
            }
            int step=2,real=0;
            for(var op:m.instructions)if(op instanceof MethodInsnNode c){
                if(step<path.length && (c.name.equals(path[step]) || c.owner.equals(node.name)
                        && c.name.contains("expedition$"+path[step])))step++;
                if(path[1].equals("lambda$tryInsertEntity$0") && c.name.equals("insertItem")){
                    int expected=real++==0?Opcodes.ICONST_1:Opcodes.ICONST_0;
                    boolean found=false;
                    for(var prev=op.getPrevious();prev!=null;prev=prev.getPrevious()){
                        if(prev.getOpcode()==Opcodes.ICONST_0||prev.getOpcode()==Opcodes.ICONST_1){
                            found=prev.getOpcode()==expected;break;
                        }
                    }
                    if(!found)throw new AssertionError("IE simulation flag");
                }
            }
            if(step!=path.length || path[1].equals("lambda$tryInsertEntity$0")&&real!=2)
                throw new AssertionError("Unexpected freight order "+name+" "+path[1]+" step "+step);
        }
        // The callback at TAIL must receive the copied argument, not
        // the original. Check both its local slot and the handoff target.
        var copy=nodes.get(belt+"BeltBlockEntity").methods.stream()
                .filter(m->m.name.equals("tryInsertingFromSide")).findFirst().orElseThrow();
        int link=0;
        for(var op:copy.instructions){
            if(op instanceof MethodInsnNode c && c.name.equals("copy"))link=1;
            else if(link==1 && op.getOpcode()>=0){
                if(!(op instanceof VarInsnNode v && v.getOpcode()==Opcodes.ASTORE && v.var==1))
                    throw new AssertionError("Create no longer replaces argument 1");
                link=2;
            }else if(link==2 && op instanceof MethodInsnNode c && c.name.equals("addItem"))link=3;
            else if(link==3 && op instanceof VarInsnNode v && v.getOpcode()==Opcodes.ALOAD && v.var==1)link=4;
            else if(link==4 && op instanceof MethodInsnNode c && c.name.contains("expedition$acceptedCopy"))link=5;
        }
        if(link!=5)throw new AssertionError("Missing copied belt argument at handoff");
        var tick=nodes.get(belt+"transport.BeltInventory").methods.stream().filter(m->m.name.equals("tick")).findFirst().orElseThrow();
        boolean inserting=false,lazy=false,removed=false;
        for(var op:tick.instructions){
            if(op instanceof MethodInsnNode c && c.name.equals("handleInsertion"))inserting=true;
            if(inserting && op instanceof FieldInsnNode field && op.getOpcode()==Opcodes.PUTFIELD && field.name.equals("lazyClientItem"))lazy=true;
            if(inserting && op instanceof MethodInsnNode c && c.name.equals("remove") && c.owner.equals("java/util/Iterator")){
                if(!lazy)throw new AssertionError("No original token before release");
                removed=true;inserting=false;
            }
            if(op instanceof MethodInsnNode c && c.name.contains("expedition$removedSource")){
                if(!removed)throw new AssertionError("Switch confirmed too early");
                break;
            }
        }
        if(!removed)throw new AssertionError("Missing source departure");
        var reservoir=nodes.get(basin+"BlockEntity");
        String wet="dev/expedition/bridge/content/wda/TankRecovery";
        delegates(reservoir,"expedition$saveMachine","write",wet);
        delegates(reservoir,"expedition$readMachine","read",wet);
        delegates(reservoir,"expedition$resumeMachine","done",wet);
        for(var s:new String[][]{
            {"metal.FluidPumpBlockEntity","iePump"},{"metal.FluidPipeBlockEntity$PipeFluidHandler","iePipe"},
            {"wooden.WoodenBarrelBlockEntity","ieBarrel"}}){
            var owner=nodes.get("blusunrize.immersiveengineering.common.blocks."+s[0]);
            delegates(owner,"expedition$"+s[1],"engineering","dev/expedition/bridge/content/wda/BasinWater$Pump");
        }
        String ieApi="blusunrize.immersiveengineering.";
        var api=java.util.Map.of(
                "common.blocks.multiblocks.logic.CokeOvenLogic$State",new String[]{"getTank","getInventory"},
                "api.multiblocks.blocks.env.IMultiblockContext",new String[]{"getState","getLevel"},
                "api.multiblocks.blocks.env.IMultiblockLevel",new String[]{"getRawLevel"});
        for(var entry:api.entrySet()){
            var cl=provider.getClassNode(ieApi+entry.getKey(),false);
            for(var key:entry.getValue())if((cl.access&Opcodes.ACC_PUBLIC)==0||cl.methods.stream()
                    .noneMatch(method->method.name.equals(key)&&method.desc.startsWith("()")
                            &&(method.access&Opcodes.ACC_PUBLIC)!=0))throw new AssertionError("Missing public oven API "+key);
        }
        String wda="dev/expedition/bridge/content/wda/";
        var oven=nodes.get(ieApi+"common.blocks.multiblocks.logic.CokeOvenLogic");
        for(var key:new String[]{"coal","canStart","coked","canEnd"})
            delegates(oven,"expedition$"+key,key.equals("coal")||key.equals("canStart")?"before":"finish",wda+"OvenWitness");
        var drain=nodes.get("com.simibubi.create.content.fluids.drain.ItemDrainBlockEntity");
        delegates(drain,"expedition$beginEmpty","before",wda+"LiquidLinks$Empty");
        delegates(drain,"expedition$endEmpty","finish",wda+"LiquidLinks$Empty");
        var spout=nodes.get("com.simibubi.create.content.fluids.spout.SpoutBlockEntity");
        delegates(spout,"expedition$fillCycle","before",wda+"LiquidLinks$Fill");
        delegates(spout,"expedition$fillCycle","produced",wda+"LiquidLinks$Fill");
        delegates(spout,"expedition$endFill","finish",wda+"LiquidLinks$Fill");
        delegates(nodes.get("com.simibubi.create.content.fluids.spout.SpoutBlockEntity"),
                "expedition$fillCycle","fillItem","com/simibubi/create/content/fluids/spout/FillingBySpout");
        var network=nodes.get("com.simibubi.create.content.fluids.FluidNetwork");
        for(String suffix:new String[]{"drainKind","drainAmount","fillTarget"}){
            var hook=network.methods.stream().filter(x->x.name.contains("expedition$"+suffix)).findFirst().orElseThrow();
            new Analyzer<BasicValue>(new BasicVerifier()).analyze(network.name,hook);
            int calls=0;
            for(var ins:hook.instructions)if(ins instanceof MethodInsnNode call
                    &&call.owner.endsWith("/IFluidHandler")&&call.name.equals(suffix.startsWith("drain")?"drain":"fill"))calls++;
            if(calls!=1)throw new AssertionError("Repeated native transfer "+suffix);
            for(var call:suffix.startsWith("drain")?new String[]{"start","drained"}:new String[]{"before","after"})
                delegates(network,"expedition$"+suffix,call,wda+"LiquidLinks$Transfer");
        }
        var inventory=nodes.get(belt+"transport.BeltInventory");
        if(!inventory.interfaces.contains("dev/expedition/bridge/content/wda/BeltRecovery$Waiting"))
            throw new AssertionError("Queue view not applied");
        var storage=inventory.methods.stream().filter(x->x.name.equals("write")).findFirst().orElseThrow();
        boolean serializesItems=false;
        for(var op:storage.instructions)if(op instanceof FieldInsnNode f&&f.owner.equals(inventory.name)){
            if(f.name.equals("items"))serializesItems=true;
            if(f.name.equals("toInsert"))throw new AssertionError("Revisit queue recovery: native serialization changed");
        }
        if(!serializesItems)throw new AssertionError("Belt inventory shape");
        // The hopper relay relies on this exact native argument becoming the queued stack.
        var segment=provider.getClassNode(belt+"transport.ItemHandlerBeltSegment",false);
        var insert=segment.methods.stream().filter(x->x.name.equals("insertItem")).findFirst().orElseThrow();
        int guard=-1,wrap=-1,enqueue=-1,skip=-1;
        for(var op:insert.instructions){
            var prev=op.getPrevious();
            if(op instanceof JumpInsnNode jump&&op.getOpcode()==Opcodes.IFNE&&prev instanceof VarInsnNode v&&v.var==3){
                guard=insert.instructions.indexOf(op);skip=insert.instructions.indexOf(jump.label);
            }
            if(op instanceof MethodInsnNode call){
                if(call.name.equals("<init>")&&call.owner.endsWith("/TransportedItemStack")
                        &&prev instanceof VarInsnNode v&&v.getOpcode()==Opcodes.ALOAD&&v.var==2)wrap=insert.instructions.indexOf(op);
                if(call.name.equals("addItem")&&call.owner.endsWith("/BeltInventory"))enqueue=insert.instructions.indexOf(op);
            }
        }
        if(guard<0||guard>=wrap||wrap>=enqueue||enqueue>=skip)throw new AssertionError("Belt argument or simulation changed");
        System.out.println("Verified freight routes: IE pump/pipe/barrel, coke oven and canning, drain/pump/spout, hand water, recipe drain, hopper belt argument, Create belt entry, copy, process, queue, exit, controller save/load, brass tunnel, saw intake and output, mill and crusher cycles, five machine buffers, basin mix and hopper extraction, side output, belt funnel, ground funnel and IE real insertion, IE conveyor draw and Create free funnel draw");
    }
    private static void verifyTransport(IClassBytecodeProvider provider,IMixinTransformer tx,MixinEnvironment env)
            throws Exception {
        String name="com.simibubi.create.content.contraptions.MountedStorageManager";
        var node=provider.getClassNode(name,false);
        if(!tx.transformClass(env,name,node))throw new AssertionError("Missing Create transport hooks");
        var order=new java.util.ArrayList<String>();
        for(String method:new String[]{"addBlock","unmount"}){
            var m=node.methods.stream().filter(f->f.name.equals(method)).findFirst().orElseThrow();
            new Analyzer<BasicValue>(new BasicVerifier()).analyze(node.name,m);
            for(var op:m.instructions)if(op instanceof MethodInsnNode call){
                if(call.owner.equals(node.name) && call.name.equals("addStorage") && call.desc.contains("MountedItemStorage;"))
                    order.add("store");
                if(call.owner.endsWith("/MountedItemStorage") && call.name.equals("unmount"))order.add("handoff");
                for(String marker:new String[]{"mounted","beforeLanding","afterLanding"})
                    if(call.owner.equals(node.name) && call.name.contains("expedition$"+marker))order.add(marker);
            }
        }
        if(!order.equals(java.util.List.of("store","mounted","beforeLanding","handoff","afterLanding")))
            throw new AssertionError("Unexpected transfer order "+order);
        int mounted=0,landed=0,positions=0;
        for(var method:node.methods)for(var op:method.instructions)if(op instanceof MethodInsnNode call){
            if(call.owner.endsWith("/TransportProbe") && call.name.equals("mount"))mounted++;
            if(call.owner.endsWith("/TransportProbe") && call.name.equals("land"))landed++;
            if(method.name.contains("Landing") && call.owner.endsWith("$StructureBlockInfo") && call.name.equals("f_74675_"))positions++;
        }
        if(mounted!=1 || landed!=2 || positions!=2)throw new AssertionError("Unbound transfer or unmapped position");
        System.out.println("Verified custom Create manager mount and both sides of item unmount in SRG");
    }

    private static void verifySpecialInventory(IClassBytecodeProvider provider,IMixinTransformer tx,MixinEnvironment env,RouteExecution routing)
            throws Exception {
        var paths=java.util.Map.of(
                "com.simibubi.create.foundation.blockEntity.behaviour.inventory.VersionedInventoryWrapper","inventory",
                "com.simibubi.create.foundation.item.ItemHandlerWrapper","wrapped",
                "com.simibubi.create.content.contraptions.mounted.ItemHandlerModifiableFromIInventory","inventory",
                "blusunrize.immersiveengineering.common.util.inventory.WrappingItemHandler","wrapped",
                "blusunrize.immersiveengineering.common.gui.BlockEntityInventory","tile");
        for(var entry:paths.entrySet()){
            var name=entry.getKey();
            var node=provider.getClassNode(name,false);
            boolean backing=name.endsWith("FromIInventory") || name.endsWith("BlockEntityInventory");
            String hook=backing?"expedition$source":"expedition$route";
            if(!tx.transformClass(env,name,node) || !node.interfaces.contains(
                    "dev/expedition/bridge/content/wda/HandlerPath$"+(backing?"Backing":"Layer")))
                throw new AssertionError("Missing handler mixin "+name);
            routing.add(node);
            if(name.endsWith(".WrappingItemHandler"))routing.add(provider.getClassNode(name+"$IntRange",false));
            var route=node.methods.stream().filter(m->m.name.equals(hook)).findFirst().orElseThrow();
            new Analyzer<BasicValue>(new BasicVerifier()).analyze(node.name,route);
            var fields=new java.util.HashSet<String>();
            boolean band=false;
            for(var op:route.instructions){
                if(op instanceof FieldInsnNode f && f.owner.equals(node.name))fields.add(f.name);
                if(op instanceof MethodInsnNode c && c.owner.equals(node.name) && c.name.equals("isAcessible"))band=true;
            }
            if(!fields.contains(entry.getValue()))throw new AssertionError("Unbound special inventory "+name);
            if(name.endsWith(".WrappingItemHandler") && (!band || !fields.contains("allowExtract")
                    || node.methods.stream().noneMatch(m->m.name.equals("expedition$insertable"))))
                throw new AssertionError("IE access check missing");
        }
        var equal=provider.getClassNode("com.simibubi.create.foundation.utility.SameSizeCombinedInvWrapper",false);
        routing.add(equal);
        if(!equal.superName.equals("net/minecraftforge/items/wrapper/CombinedInvWrapper") ||
                equal.methods.stream().noneMatch(m->m.name.equals("getIndexForSlot") && m.desc.equals("(I)I")))
            throw new AssertionError("Unverified equal-size routing");
        System.out.println("Verified custom Create and IE inventory paths and range guards");
    }

    private static void verifyHandlers(IClassBytecodeProvider provider,IMixinTransformer tx,MixinEnvironment env,RouteExecution routing,boolean named)
            throws Exception {
        for(String kind:java.util.List.of("Ranged","CombinedInv","Recipe")){
            var layer=provider.getClassNode("net.minecraftforge.items.wrapper."+kind+"Wrapper",false);
            if(!tx.transformClass(env,layer.name.replace('/','.'),layer)
                    || !layer.interfaces.contains("dev/expedition/bridge/content/wda/HandlerPath$Layer"))
                throw new AssertionError("Missing handler route "+kind);
            routing.add(layer);
            var route=layer.methods.stream().filter(m->m.name.equals("expedition$route")).findFirst().orElseThrow();
            new Analyzer<BasicValue>(new BasicVerifier()).analyze(layer.name,route);
            var used=new java.util.HashSet<String>();
            for(var op:route.instructions)if(op instanceof FieldInsnNode f && f.owner.equals(layer.name))used.add(f.name);
            if(!used.equals(kind.equals("Ranged")?java.util.Set.of("compose","minSlot","maxSlot")
                    :kind.equals("Recipe")?java.util.Set.of("inv"):java.util.Set.of("itemHandler","baseIndex","slotCount")))
                throw new AssertionError("Routing fields "+used);
        }
        var wrapper=provider.getClassNode("net.minecraftforge.items.wrapper.InvWrapper",false);
        var pair=provider.getClassNode("net.minecraft.world.CompoundContainer",false);
        String policy="dev/expedition/bridge/content/wda/PendingInventory";
        if(!tx.transformClass(env,wrapper.name.replace('/','.'),wrapper)
                || !tx.transformClass(env,pair.name.replace('/','.'),pair) || !pair.interfaces.contains(policy))
            throw new AssertionError("Missing inventory wrappers");
        var halves=pair.methods.stream().filter(m->m.name.equals("expedition$pendingHalf")).findFirst().orElseThrow();
        new Analyzer<BasicValue>(new BasicVerifier()).analyze(pair.name,halves);
        var fields=new java.util.HashSet<String>();
        for(var op:halves.instructions)if(op instanceof FieldInsnNode f && f.owner.equals(pair.name))fields.add(f.name);
        if(!fields.equals(named?java.util.Set.of("container1","container2"):java.util.Set.of("f_18910_","f_18911_")))
            throw new AssertionError("Wrong double chest fields "+fields);
        for(String method:java.util.List.of("insertItem","extractItem")) {
            String hook=method.equals("insertItem")?"expedition$deferInsert":"expedition$deferExtract";
            var target=wrapper.methods.stream().filter(m->m.name.equals(method)).findFirst().orElseThrow();
            var handler=wrapper.methods.stream().filter(m->m.name.endsWith(hook)).findFirst().orElseThrow();
            for(var m:new MethodNode[]{target,handler})new Analyzer<BasicValue>(new BasicVerifier()).analyze(wrapper.name,m);
            int calls=0,checks=0,returns=0;
            boolean guarded=false;
            for(var op:target.instructions) {
                if(op instanceof MethodInsnNode c) {
                    if(c.name.endsWith(hook))calls++;
                    else if(!guarded && !c.owner.startsWith("org/spongepowered/"))
                        throw new AssertionError("Early inventory access "+method);
                }
                if(calls==1 && op.getOpcode()==Opcodes.ARETURN)guarded=true;
            }
            for(var op:handler.instructions)if(op instanceof MethodInsnNode c) {
                if(c.owner.equals(policy) && c.name.equals("deferred"))checks++;
                if(c.name.equals("setReturnValue"))returns++;
            }
            if(calls!=1 || checks!=1 || returns!=1 || !guarded)throw new AssertionError("Unsafe handler "+method);
        }
        System.out.println("Verified standard handler insert/extract and both physical halves");
    }

    private static void guard(ClassNode node,String method,String hook,boolean afterNull) throws Exception {
        var target=node.methods.stream().filter(m->m.name.equals(method)).findFirst().orElseThrow();
        var handler=node.methods.stream().filter(m->m.name.endsWith(hook)).findFirst().orElseThrow();
        for(var m:new MethodNode[]{target,handler})new Analyzer<BasicValue>(new BasicVerifier()).analyze(node.name,m);
        int nulls=0,calls=0,cancel=0,checks=0;
        boolean guarded=false;
        for(var op:target.instructions) {
            if(op.getOpcode()==Opcodes.IFNULL)nulls++;
            if(op instanceof MethodInsnNode call && call.name.endsWith(hook)) {
                if(nulls!=(afterNull?1:0))throw new AssertionError("Wrong trigger point "+method);
                calls++;
            }
            if(calls==1 && op.getOpcode()==Opcodes.RETURN)guarded=true;
            if(!guarded && (op.getOpcode()==Opcodes.PUTFIELD || (op instanceof MethodInsnNode c
                    && !c.owner.startsWith("org/spongepowered/") && !c.name.endsWith(hook))))
                throw new AssertionError("Native activity before guard "+method);
        }
        for(var op:handler.instructions)if(op instanceof MethodInsnNode c) {
            if(c.name.equals(afterNull?"deferOpening":"deferInventory"))checks++;
            if(c.name.equals("cancel"))cancel++;
        }
        if(!guarded || calls!=1 || cancel!=1 || checks!=1)throw new AssertionError("Guard missing "+method);
    }
}
