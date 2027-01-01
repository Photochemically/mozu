package verify;

import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.analysis.*;
import org.spongepowered.asm.launch.MixinBootstrap;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.transformer.IMixinTransformerFactory;
import org.spongepowered.asm.service.MixinService;

/** Reuse the project's standalone bytecode service. No class under test is initialized. */
public final class ExchangeWeave extends P2Weave {
    public static void main(String[] args) throws Exception {
        MixinBootstrap.init();
        var provider=(ExchangeWeave)MixinService.getService();
        var transition=MixinEnvironment.class.getDeclaredMethod("gotoPhase",MixinEnvironment.Phase.class);
        transition.setAccessible(true);
        transition.invoke(null,MixinEnvironment.Phase.DEFAULT);
        var env=MixinEnvironment.getCurrentEnvironment();
        boolean client=args.length==1;
        env.setSide(client?MixinEnvironment.Side.CLIENT:MixinEnvironment.Side.SERVER);
        var tx=provider.getInternal(IMixinTransformerFactory.class).createTransformer();
        Mixins.addConfiguration("expedition_exchange.mixins.json");
        boolean dev=client && args[0].equals("Dev");
        verifyShift(provider,tx,client && !dev);
        LimboWeave.monolith(provider,tx,env,dev);
        if(client)LimboWeave.shield(provider,dev);
        String targetName="net.minecraft.client.renderer.entity.DisplayRenderer$TextDisplayRenderer";
        var display=provider.getClassNode(targetName);
        boolean changed=tx.transformClass(env,targetName,display);
        if(client){
            String expected=args[0].equals("Srg")?"m_276924_":"renderInner";
            int calls=0,renders=0,cancels=0;
            for(var method:display.methods){
                if(!method.name.equals(expected) && !method.name.contains("exchange$figure"))continue;
                new Analyzer<BasicValue>(new BasicVerifier()).analyze(display.name,method);
                for(var op:method.instructions)if(op instanceof MethodInsnNode invoke){
                    if(invoke.name.contains("exchange$figure")){
                        if(!method.desc.startsWith("(Lnet/minecraft/world/entity/Display$TextDisplay;"))
                            throw new AssertionError("Erased bridge intercepted");
                        calls++;
                    }
                    if(invoke.owner.equals("dev/expedition/exchange/client/LimboRenderer") && invoke.name.equals("draw"))renders++;
                    if(invoke.name.equals("cancel"))cancels++;
                }
            }
            if(!changed || calls!=1 || renders!=1 || cancels!=1)
                throw new AssertionError(expected+" hooks="+calls+" renderers="+renders+" cancels="+cancels);
            System.out.println("WOVEN client "+expected+" concrete=1 erased=0");
            return;
        }
        if(changed)throw new AssertionError("Client hook loaded for server");
        System.out.println("WOVEN server: no client display hook");
        String sg="net.silentchaos512.gear.",craft=sg+"crafting.recipe.";
        String ap="dev.shadowsoffire.apotheosis.adventure.affix.",salvage=ap+"salvaging.";
        record Target(String owner,String method,String hook,int sites,String check) {}
        String mixer="blusunrize.immersiveengineering.common.blocks.multiblocks.logic.mixer.MixerLogic$State";
        for(var method:provider.getClassNode(mixer).methods)
            if(method.name.equals("readSaveNBT") || method.name.equals("writeSaveNBT"))
                for(var op:method.instructions)
                    if(op instanceof org.objectweb.asm.tree.FieldInsnNode f && f.name.equals("energy")
                            || op instanceof MethodInsnNode c && c.name.equals("getEnergy"))
                        throw new AssertionError("Recheck native mixer power persistence");
        Target[] targets={
            new Target("blusunrize.immersiveengineering.common.blocks.multiblocks.logic.arcfurnace.ArcFurnaceProcess","processFinish","settleInputs",1,"payable"),
            new Target("blusunrize.immersiveengineering.common.blocks.multiblocks.logic.arcfurnace.ArcFurnaceLogic","enqueueProcesses","arcQueue",1,"queued"),
            new Target("blusunrize.immersiveengineering.common.blocks.multiblocks.logic.arcfurnace.ArcFurnaceProcess","processFinish","arcComplete",1,"afterArc"),
            new Target("blusunrize.immersiveengineering.common.blocks.multiblocks.process.MultiblockProcess","canProcess","itemWait",1,"item"),
            new Target("blusunrize.immersiveengineering.common.blocks.multiblocks.process.MultiblockProcess","canProcess","tankWait",1,"fluid"),
            new Target("blusunrize.immersiveengineering.common.blocks.multiblocks.process.MultiblockProcess","canProcess","energyWait",1,"power"),
            new Target("blusunrize.immersiveengineering.common.blocks.multiblocks.process.MultiblockProcess","canProcess","batchSpace",1,"fits"),
            new Target("blusunrize.immersiveengineering.common.blocks.multiblocks.process.MultiblockProcessor","tickServer","jobSteps",1,"work"),
            new Target("blusunrize.immersiveengineering.api.fluid.FluidUtils","multiblockFluidOutput","startOutlet",1,"startPush"),
            new Target("blusunrize.immersiveengineering.api.fluid.FluidUtils","multiblockFluidOutput","outlet",1,"push"),
            new Target("blusunrize.immersiveengineering.api.fluid.FluidUtils","multiblockFluidOutput","connection",2,"afterPush"),
            new Target("blusunrize.immersiveengineering.common.fluids.ArrayFluidHandler","drain","amountPort",1,"pull"),
            new Target("blusunrize.immersiveengineering.common.fluids.ArrayFluidHandler","drain","typedPort",1,"pull"),
            new Target("blusunrize.immersiveengineering.common.fluids.ArrayFluidHandler","fill","fillPort",2,"supply"),
            new Target("blusunrize.immersiveengineering.common.blocks.metal.ClocheBlockEntity","tickServer","clocheSave",2,"changed"),
            new Target("blusunrize.immersiveengineering.common.blocks.metal.EnergyConnectorBlockEntity","tickServer","bufferOutput",1,"load"),
            new Target("blusunrize.immersiveengineering.common.blocks.metal.EnergyConnectorBlockEntity$ConnectorEnergyStorage","receiveEnergy","bufferInput",4,"deposit"),
            new Target("blusunrize.immersiveengineering.common.blocks.metal.EnergyConnectorBlockEntity$ConnectorEnergyStorage","extractEnergy","bufferPull",1,"load"),
            new Target("blusunrize.immersiveengineering.common.blocks.metal.FluidPumpBlockEntity","tickServer","waterPower",2,"debit"),
            new Target("blusunrize.immersiveengineering.common.blocks.metal.FluidPumpBlockEntity","gatherInfiniteFluidFromWorld","infinitePower",2,"debit"),
            new Target("blusunrize.immersiveengineering.common.blocks.metal.FluidPumpBlockEntity","outputFluid","pipePower",3,"debit"),
            new Target("blusunrize.immersiveengineering.common.blocks.metal.FluidPumpBlockEntity","canOutputPressurized","servicePower",2,"debit"),
            new Target("blusunrize.immersiveengineering.common.blocks.metal.FluidPumpBlockEntity","tickServer","reservoir",1,"send"),
            new Target("blusunrize.immersiveengineering.common.blocks.metal.FluidPumpBlockEntity","tickServer","forward",1,"send"),
            new Target("blusunrize.immersiveengineering.common.blocks.metal.FluidPumpBlockEntity","tickServer","intake",2,"intake"),
            new Target("blusunrize.immersiveengineering.common.blocks.metal.FluidPumpBlockEntity","tickServer","worldFill",2,"fill"),
            new Target("blusunrize.immersiveengineering.common.blocks.metal.FluidPumpBlockEntity","gatherInfiniteFluidFromWorld","infiniteFill",2,"fill"),
            new Target("blusunrize.immersiveengineering.common.blocks.metal.FluidPumpBlockEntity$SidedFluidHandler","fill","pumpIn",1,"fill"),
            new Target("blusunrize.immersiveengineering.common.blocks.metal.FluidPumpBlockEntity$SidedFluidHandler","drain","pumpOut",1,"drain"),
            new Target("blusunrize.immersiveengineering.api.wires.localhandlers.EnergyTransferHandler","transferPower","pathLoad",1,"segment"),
            new Target("blusunrize.immersiveengineering.api.wires.localhandlers.EnergyTransferHandler","transferPower","feedPoint",1,"available"),
            new Target("blusunrize.immersiveengineering.api.wires.localhandlers.EnergyTransferHandler","transferPower","wireIn",1,"transfer"),
            new Target("blusunrize.immersiveengineering.api.wires.localhandlers.EnergyTransferHandler","transferPower","wireOut",2,"transfer"),
            new Target(sg+"util.GearHelper","onBlockDestroyed","workWear",1,"wear"),
            new Target(mixer,"writeSaveNBT","savePower",1,"write"),
            new Target(mixer,"readSaveNBT","loadPower",1,"read"),
            new Target("blusunrize.immersiveengineering.common.blocks.multiblocks.logic.arcfurnace.ArcFurnaceLogic","tickServer","emptyBuffer",1,"onEarlyReturn"),
            new Target(craft+"GearPartSwapRecipe","assemble","swap",4,"fromGrid"),
            new Target(craft+"ModKitRemovePartRecipe","assemble","swap",2,"fromGrid"),
            new Target(craft+"smithing.CoatingSmithingRecipe","applyUpgrade","upgrade",2,"check"),
            new Target(craft+"smithing.UpgradeSmithingRecipe","applyUpgrade","upgrade",2,"check"),
            new Target(sg+"gear.trait.EnchantmentTrait","setEnchantmentsOnGear","rebuild",1,"rebuild"),
            new Target("blusunrize.immersiveengineering.common.crafting.ArcRecyclingRecipe","matches","kit",1,"protectedInput"),
            new Target("blusunrize.immersiveengineering.common.crafting.ArcRecyclingCalculator","makeRecipe","rates",1,"balance"),
            new Target(sg+"block.salvager.SalvagerTileEntity","getRecipe","gearSalvage",1,"protectedInput"),
            new Target(ap+"reforging.ReforgingMenu","m_6199_","preview",1,"preview"),
            new Target(ap+"reforging.ReforgingMenu$ReforgingResultSlot","m_8010_","take",1,"preview"),
            new Target(salvage+"SalvagingMenu","findMatch","match",1,"protectedInput"),
            new Target("blusunrize.immersiveengineering.common.blocks.multiblocks.logic.DieselGeneratorLogic","tickServer","checkFuel",1,"empty"),
            new Target("blusunrize.immersiveengineering.common.blocks.multiblocks.logic.DieselGeneratorLogic","tickServer","meterPower",1,"supply"),
            new Target("blusunrize.immersiveengineering.common.blocks.multiblocks.logic.DieselGeneratorLogic","tickServer","meterFuel",1,"debit"),
            new Target("blusunrize.immersiveengineering.common.blocks.multiblocks.process.MultiblockProcess","doProcessTick","meterDraw",2,"draw"),
            new Target("blusunrize.immersiveengineering.common.blocks.multiblocks.process.MultiblockProcess","processFinish","meterFinish",1,"finish"),
            new Target("blusunrize.immersiveengineering.common.blocks.multiblocks.process.MultiblockProcessInMachine","processFinish","meterIngredient",1,"drain"),
            new Target("blusunrize.immersiveengineering.common.blocks.multiblocks.process.MultiblockProcessInMachine","outputFluid","meterFluid",2,"fill"),
            new Target("blusunrize.immersiveengineering.common.blocks.multiblocks.logic.arcfurnace.ArcFurnaceLogic","tickServer","dispatchArc",1,"pushArc"),
            new Target("blusunrize.immersiveengineering.common.blocks.multiblocks.logic.mixer.MixerLogic","tickServer","dispatchFluid",1,"pushMixer"),
            new Target("blusunrize.immersiveengineering.common.blocks.multiblocks.blockimpl.MultiblockBEHelperCommon","getCapability","guardPorts",1,"wrap"),
            new Target(salvage+"SalvagingMenu","m_6366_","batch",1,"protectedInput"),
            new Target(salvage+"SalvagingTableTile$SalvagingItemHandler","insertItem","single",1,"remaining"),
            new Target(salvage+"SalvagingTableTile$SalvagingItemHandler","insertItem","roll",1,"outputs")
        };
        var classes=new java.util.HashMap<String,org.objectweb.asm.tree.ClassNode>();
        for(var target:targets) {
            var name=target.owner();
            var cls=classes.get(name);
            if(cls==null) {
                cls=provider.getClassNode(name);
                if(!tx.transformClass(env,name,cls)) throw new AssertionError("Missing transformation "+name);
                // BasicVerifier checks stack types but cannot guarantee Forge will resolve
                // Mixin-generated argument holder classes in the transformed module.
                for(var method:cls.methods) for(var instruction:method.instructions)
                    if(instruction instanceof MethodInsnNode invoke &&
                        invoke.owner.startsWith("org/spongepowered/asm/synthetic/args/"))
                        throw new AssertionError("Synthetic Args dependency: "+name+"."+method.name+" -> "+invoke.owner);
                if(target.hook().equals("emptyBuffer"))wearBranch(cls);
                classes.put(name,cls);
                for(var m:cls.methods) if(m.name.contains("exchange$") || m.name.startsWith("lambda$exchange"))
                    new Analyzer<BasicValue>(new BasicVerifier()).analyze(cls.name,m);
            }
            String hook="exchange$"+target.hook();
            int hooks=0,checks=0;
            for(var m:cls.methods) {
                if(!m.name.equals(target.method())&&!m.name.contains(hook)) continue;
                new Analyzer<BasicValue>(new BasicVerifier()).analyze(cls.name,m);
                for(var insn:m.instructions) if(insn instanceof MethodInsnNode call) {
                    if(m.name.equals(target.method()) && call.owner.equals(cls.name) && call.name.contains(hook)) hooks++;
                    if(m.name.contains(hook) && call.owner.startsWith("dev/expedition/exchange/")
                            &&call.name.equals(target.check())) checks++;
                }
            }
            if(hooks!=target.sites() || checks!=1) throw new AssertionError(target+" hooks="+hooks+" checks="+checks);
            System.out.println("WOVEN "+target.hook()+" sites="+hooks);
        }
        String part="blusunrize.immersiveengineering.api.multiblocks.blocks.registry.MultiblockBlockEntityDummy";
        String clock="blusunrize.immersiveengineering.common.blocks.multiblocks.logic.DieselGeneratorLogic$State";
        var clockNode=provider.getClassNode(clock);
        if(!tx.transformClass(env,clock,clockNode)||!clockNode.interfaces.contains("dev/expedition/exchange/DieselClock"))
            throw new AssertionError("Missing IE fuel clock");
        for(String method:java.util.List.of("exchange$countdown","exchange$burnTime")){
            var impl=clockNode.methods.stream().filter(m->m.name.equals(method)).findFirst().orElseThrow();
            new Analyzer<BasicValue>(new BasicVerifier()).analyze(clockNode.name,impl);
        }
        System.out.println("WOVEN diesel clock");
        var dummy=provider.getClassNode(part);
        if(dummy.methods.stream().anyMatch(m->m.name.equals("invalidateCaps")) || !tx.transformClass(env,part,dummy))
            throw new AssertionError("Check new IE part lifetime");
        var cleanup=dummy.methods.stream().filter(m->m.name.equals("invalidateCaps")).findFirst().orElseThrow();
        new Analyzer<BasicValue>(new BasicVerifier()).analyze(dummy.name,cleanup);
        var calls=new java.util.ArrayList<String>();
        for(var op:cleanup.instructions)if(op instanceof MethodInsnNode call)calls.add(call.owner+"."+call.name);
        if(!calls.equals(java.util.List.of("net/minecraft/world/level/block/entity/BlockEntity.invalidateCaps",
                "dev/expedition/exchange/LinePorts.detach")))throw new AssertionError(calls);
        System.out.println("WOVEN dummy cleanup sites=1");
        for(String machine:java.util.List.of("Squeezer","Fermenter","Refinery")){
            String name="blusunrize.immersiveengineering.common.blocks.multiblocks.logic."+machine+"Logic$State";
            var state=classes.get(name);
            if(state==null){
                state=provider.getClassNode(name);
                if(!tx.transformClass(env,name,state))throw new AssertionError("No queue hook "+name);
            }
            var access=state.methods.stream().filter(m->m.name.equals("exchange$processor")).findFirst().orElseThrow();
            new Analyzer<BasicValue>(new BasicVerifier()).analyze(state.name,access);
            if(!state.interfaces.contains("dev/expedition/exchange/QueueGauge"))throw new AssertionError(name);
            System.out.println("WOVEN read-only queue "+machine);
        }
        var pump=classes.get("blusunrize.immersiveengineering.common.blocks.metal.FluidPumpBlockEntity");
        if(!pump.interfaces.contains("dev/expedition/exchange/PumpGauge") ||
            pump.methods.stream().filter(m->m.name.equals("exchange$pumpTank")||m.name.equals("exchange$pumpFE")).count()!=2)
            throw new AssertionError("Pump gauges");
        verifyFeedback(provider);
    }

    // Compare bytecode only. Target jar lacks the game runtime and must never be initialized here.
    void logistics() throws Exception {
        String root="blusunrize.immersiveengineering.common.blocks.multiblocks.";
        String be="net.minecraft.world.level.block.entity.BlockEntity";
        sequence(be,"setRemoved","invalidateCaps");
        sequence(be,"onChunkUnloaded","invalidateCaps");
        var process=getClassNode(root+"process.MultiblockProcess");
        var exits=new java.util.ArrayList<String>();
        for(var m:process.methods)if(m.name.equals("canProcess")){
            String call="";
            for(var op:m.instructions){
                if(op instanceof MethodInsnNode c)call=c.name;
                if(op.getOpcode()==org.objectweb.asm.Opcodes.IRETURN)exits.add(call);
            }
        }
        if(!exits.equals(java.util.List.of("getLevelData","canOutputItem","canOutputFluid","additionalCanProcessCheck",
                "additionalCanProcessCheck")))throw new AssertionError("IE process exit order "+exits);
        sequence(root+"process.MultiblockProcess","canProcess","extractEnergy","canOutputItem","canOutputFluid","additionalCanProcessCheck");
        sequence(root+"logic.arcfurnace.ArcFurnaceProcess","getRecipeItemOutputs","getInventory","getStackInSlot","generateActualOutput");
        sequence(root+"logic.arcfurnace.ArcFurnaceLogic","enqueueProcesses","findRecipe","addProcessToQueue","getConsumedAdditives","setInputAmounts");
        sequence("blusunrize.immersiveengineering.api.fluid.FluidUtils","multiblockFluidOutput","fillFluidContainer","getNullable","fill","drain");
        String connector="blusunrize.immersiveengineering.common.blocks.metal.EnergyConnectorBlockEntity";
        sequence(connector,"tickServer","getEnergyStored","getMaxOutput","receiveEnergy","extractEnergy");
        sequence(connector+"$ConnectorEnergyStorage","extractEnergy","extractEnergy");
        sequence("blusunrize.immersiveengineering.api.wires.localhandlers.EnergyTransferHandler","transferPower","getAvailableEnergy","getRequestedEnergy","getBasicLoss","addTo","ceilIfClose","insertEnergy","extractEnergy","extractEnergy");
        String pumpOwner="blusunrize.immersiveengineering.common.blocks.metal.FluidPumpBlockEntity";
        sequence(pumpOwner,"tickServer","outputFluid","FluidTank.drain","canOutputPressurized","IFluidHandler.drain",
                "outputFluid","IFluidHandler.drain","gatherInfiniteFluidFromWorld","drainFluidBlock","FluidTank.fill",
                "extractEnergy","extractEnergy","drainFluidBlock","FluidTank.fill");
        sequence(pumpOwner,"gatherInfiniteFluidFromWorld","extractEnergy","FluidTank.fill","extractEnergy","FluidTank.fill");
        sequence(pumpOwner,"outputFluid","extractEnergy","IFluidHandler.fill","extractEnergy","extractEnergy","IFluidHandler.fill");
        sequence(pumpOwner,"canOutputPressurized","extractEnergy","extractEnergy");
        sequence(pumpOwner+"$SidedFluidHandler","drain","getAmount","drain");
        sequence("blusunrize.immersiveengineering.common.blocks.metal.EnergyConnectorBlockEntity$ConnectorEnergyStorage",
                "receiveEnergy","getMaxInput","getEnergyStored","modifyEnergyStored");
        sequence("blusunrize.immersiveengineering.api.wires.localhandlers.EnergyTransferHandler","update","transferPower","burnOverloaded");
        sequence("blusunrize.immersiveengineering.common.wires.IEWireTypes$EnergyWire","getBasicLossRate","getLossRatio","getLength","getMaxLength");
        sequence(root+"logic.DieselGeneratorLogic","tickServer","isEnabled","isEmpty","apply","distributeFlux","getBurnTime","getFluidAmount","drain");
        sequence(root+"process.MultiblockProcessor","tickServer","canProcess","doProcessTick");
        sequence(root+"process.MultiblockProcess","doProcessTick","extractEnergy","extractEnergy","processFinish");
        sequence(root+"process.MultiblockProcess","processFinish","outputFluid","onProcessFinish");
        sequence(root+"process.MultiblockProcessInMachine","outputFluid","getInternalTanks","fill","fill");
        sequence(root+"process.MultiblockProcessInMachine","processFinish","processFinish","drain");
        sequence(root+"blockimpl.MultiblockBEHelperDummy","getState","getOnMaster");
        sequence(root+"blockimpl.MultiblockBEHelperDummy","getOnMaster","getIMasterHelper");
        sequence(root+"blockimpl.MultiblockLevel","getBlockEntity","toAbsolute","getSafeBE");
        sequence(root+"blockimpl.MultiblockBEHelperDummy","getIMasterHelper","masterPosInMB","getBlockEntity","getMasterHelper");
        sequence("blusunrize.immersiveengineering.api.multiblocks.blocks.util.CapabilityPosition","opposing","posInMultiblock","offsetRelative","getOpposite");
        sequence("dev.expedition.exchange.LineTransfer","destination","opposing","getBlockEntity","getHelper","getState","getBlockEntity","toAbsolute","getCapability");
        sequence("blusunrize.immersiveengineering.common.blocks.wooden.WoodenBarrelBlockEntity","writeCustomNBT","writeTank");
        sequence(root+"blockimpl.MultiblockBEHelperCommon","getCapability","getMasterHelper","ComponentInstance.getCapability","IMultiblockLogic.getCapability");
        sequence(root+"logic.arcfurnace.ArcFurnaceLogic","tickServer","shouldTickModulo","outputItems");
        sequence(root+"logic.mixer.MixerLogic","tickServer","tickServer","enqueueNewRecipes","outputFluids","markMasterDirty");
        sequence(root+"logic.mixer.MixerLogic$State","<init>","fillOnly","drainOnly");
    }

    static void verifyFeedback(ExchangeWeave provider) throws Exception {
        var bindings=new java.util.HashSet<String>();
        var namespaces=java.util.List.of("blusunrize/immersiveengineering/","com/simibubi/create/",
                "dev/shadowsoffire/apotheosis/","dev/shadowsoffire/placebo/","net/silentchaos512/gear/",
                "top/theillusivec4/curios/","com/aizistral/enigmaticlegacy/");
        var used=new java.util.HashSet<String>();
        for(String helper:java.util.List.of("LoadoutDesk","LoadoutFrame","LoadoutScan","LoadoutReview","LoadoutCost","LoadoutCost$Bill","RepairDesk","RepairShelf","RepairRoster","RepairWatch","FieldWear$Curios","FieldSurvey","FieldFind","Departure","DepartureDesk","DepartureBag","DepartureLights","FieldSupplies$Pressure","FieldLens","FindShelf","FindShelf$Mill","FindShelf$Crusher","FieldPack","FieldSupplies$Pressure","SilentParts$Native","GearRepair$Native","GearFeedback","GearFeedback$Apoth","SalvageEstimate","YieldPreview$Wheel","YieldPreview$Arc","ArcBalance","ServiceAnvil$Apoth","ProductionCost","ArcResale","MetalRoutes","KineticRoute","IndustrialRoutes","ArcLine","ArcReservation","FeedPlan","FluidLines","ArcWear","LinePorts","LinePorts$Lease","LineItems","LineTank","LineTransfer","DieselGuard","PlantMeter","PlantMeter$Point","PlantMeter$Window","GridLinks","PlantStock","PumpHooks","FlowHooks","ArcReceipt","ArcOrders","PlantLive","ScrapFeed$Stamp")){
            var cls=provider.getClassNode("dev.expedition.exchange."+helper);
            for(var m:cls.methods){
                new Analyzer<BasicValue>(new BasicVerifier()).analyze(cls.name,m);
                for(var insn:m.instructions){
                    String owner,name,desc;
                    boolean field,stat;
                    if(insn instanceof MethodInsnNode call){
                        owner=call.owner;name=call.name;desc=call.desc;field=false;
                        stat=call.getOpcode()==org.objectweb.asm.Opcodes.INVOKESTATIC;
                    }else if(insn instanceof org.objectweb.asm.tree.FieldInsnNode f){
                        owner=f.owner;name=f.name;desc=f.desc;field=true;
                        stat=f.getOpcode()==org.objectweb.asm.Opcodes.GETSTATIC;
                    }else continue;
                    for(var ns:namespaces)if(owner.startsWith(ns)){
                        used.add(ns);
                        var signature=owner+"."+name+desc;
                        if(bindings.add(signature) && !provider.resolves(owner,name,desc,field,stat))
                            throw new AssertionError("Missing or incompatible mod API: "+signature);
                    }
                }
            }
        }
        if(!used.containsAll(namespaces))throw new AssertionError("Missing expected providers "+used);
        System.out.println("CHECKED feedback native bindings="+bindings.size());

        // Mapped 47.4.10 runtime: damage and enchant tags trigger a slot update.
        String living="net.minecraft.world.entity.LivingEntity";
        // Check the production APIs actually used by the hand-held survey and both cost lookups.
        provider.sequence("net.minecraft.world.item.SpyglassItem","use","ItemUtils.startUsingInstantly");
        provider.sequence(living,"updateUsingItem","ForgeEventFactory.onItemUseTick","ItemStack.onUseTick");
        provider.sequence("net.minecraftforge.event.ForgeEventFactory","onItemUseTick","LivingEntityUseItemEvent$Tick.<init>","post","getDuration");
        String mill="com.simibubi.create.content.kinetics.millstone.MillstoneBlockEntity";
        provider.sequence(mill,"tick","AllRecipeTypes.find","MillingRecipe.getProcessingDuration");
        provider.sequence(mill,"process","ItemStack.m_41774_","MillingRecipe.rollResults");
        provider.sequence("blusunrize.immersiveengineering.common.crafting.serializers.CrusherRecipeSerializer",
                "readFromJson","readOutput","Ingredient.m_43917_","CrusherRecipe.<init>");
        provider.sequence("blusunrize.immersiveengineering.api.crafting.CrusherRecipe","findRecipe","Ingredient.test");
        provider.sequence("com.simibubi.create.content.equipment.armor.DivingHelmetItem","breatheUnderwater",
                "getWornItem","BacktankUtil.getAllWithAir","BacktankUtil.getAir","BacktankUtil.consumeAir");
        provider.sequence("com.simibubi.create.content.equipment.armor.BacktankUtil","getAir","ItemStack.m_41784_","maxAir","Math.min");
        System.out.println("CHECKED native helmet, worn supply, tank tag access and consumption order");
        System.out.println("CHECKED spyglass tick, millstone input, crusher recipe and lookup");
        // Finish carries a copy, including when the last package was eaten.
        provider.sequence(living,"completeUsingItem","ItemStack.copy","ItemStack.finishUsingItem","ForgeEventFactory.onItemUseFinish");
        provider.sequence(living,"eat","addEatEffect","ItemStack.shrink");
        provider.sequence(living,"addEatEffect","ItemStack.getFoodProperties","FoodProperties.getEffects","addEffect");
        provider.sequence("net.minecraftforge.event.ForgeEventFactory","onItemUseFinish","LivingEntityUseItemEvent$Finish.<init>","post");
        System.out.println("CHECKED native meal, consumption, effect and finish order");
        provider.sequence(living,"equipmentHasChanged","ItemStack.matches");
        provider.sequence(living,"collectEquipmentChanges","getItemBySlot","equipmentHasChanged","LivingEquipmentChangeEvent.<init>","post");
        provider.sequence("net.minecraft.server.players.PlayerList","reloadResources","OnDatapackSyncEvent.<init>","post");
        provider.sequence(living,"causeFallDamage","ForgeHooks.onLivingFall","calculateFallDamage");
        provider.sequence("net.minecraft.world.entity.player.Player","actuallyHurt","ForgeHooks.onLivingHurt","getDamageAfterArmorAbsorb");
        provider.sequence("net.minecraft.world.entity.ai.attributes.AttributeInstance","addTransientModifier","addModifier");
        provider.industrialTrades();
        provider.logistics();
        String root="net.minecraft.world.";
        provider.sequence(root+"inventory.AnvilMenu","createResult","getBaseRepairCost","getBaseRepairCost","ForgeHooks.onAnvilChange");
        provider.sequence("net.minecraftforge.common.ForgeHooks","onAnvilChange","AnvilUpdateEvent.getOutput",
                "AnvilUpdateEvent.getOutput","setItem","AnvilUpdateEvent.getCost","setMaximumCost","AnvilUpdateEvent.getMaterialCost");
        provider.sequence(root+"inventory.AnvilMenu","createResult","ForgeHooks.onAnvilChange","isValidRepairItem",
                "getDamageValue","getMaxDamage","setDamageValue","calculateIncreasedRepairCost");
        provider.verifyAnvilReceipt();
        provider.sequence(root+"inventory.AnvilMenu","onTake","giveExperienceLevels","ForgeHooks.onAnvilRepair","setItem","shrink");
        provider.sequence(root+"inventory.ResultSlot","checkTakeAchievements","ForgeEventFactory.firePlayerCraftingEvent");
        provider.sequence(root+"inventory.ResultSlot","onTake","checkTakeAchievements","getRemainingItemsFor","removeItem");
        provider.sequence(root+"inventory.ResultSlot","onQuickCraft","checkTakeAchievements");
        provider.sequence(root+"inventory.FurnaceResultSlot","onTake","checkTakeAchievements");
        provider.sequence(root+"inventory.FurnaceResultSlot","onQuickCraft","checkTakeAchievements");
        provider.sequence(root+"inventory.FurnaceResultSlot","checkTakeAchievements","onCraftedBy","ForgeEventFactory.firePlayerSmeltedEvent");
        provider.sequence("net.minecraft.server.PlayerAdvancements","award","AdvancementProgress.grantProgress","ForgeEventFactory.onAdvancementProgressedEvent");
        provider.sequence("net.minecraft.server.PlayerAdvancements","revoke","AdvancementProgress.revokeProgress","ForgeEventFactory.onAdvancementProgressedEvent");
        provider.sequence(root+"inventory.MerchantResultSlot","onTake","take","notifyTrade");
        provider.sequence(root+"item.trading.MerchantOffer","take","satisfiedBy","getCostA","shrink","getCostB","shrink");
        provider.sequence(root+"entity.npc.AbstractVillager","notifyTrade","increaseUses","TradeWithVillagerEvent.<init>","post");
        provider.sequence("net.minecraft.server.level.ServerPlayer","doCloseContainer","removed","PlayerContainerEvent$Close.<init>","post");
        provider.sequence(root+"item.ItemStack","getAttributeModifiers","ForgeHooks.getAttributeModifiers");
        String salvage="dev.shadowsoffire.apotheosis.adventure.affix.salvaging.SalvagingMenu";
        provider.sequence(salvage,"getSalvageCount","getSalvageCounts","m_216339_");
        provider.sequence(salvage,"salvageItem","findMatch","getOutputs","getSalvageCount");
        provider.sequence("dev.shadowsoffire.apotheosis.mixin.AnvilMenuMixin","apoth_chargeOptimalLevels",
                "getTotalExperienceForLevel","chargeExperience");
        String ie="blusunrize.immersiveengineering.common.";
        String logic=ie+"blocks.multiblocks.logic.";
        String process=ie+"blocks.multiblocks.process.";
        provider.sequence(process+"MultiblockProcessInMachine","processFinish","MultiblockProcess.processFinish","getInventory","getRecipeItemInputs","m_41774_");
        provider.sequence(process+"MultiblockProcess","processFinish","getRecipeItemOutputs","outputItem","onProcessFinish");
        provider.sequence(process+"MultiblockProcessor","tickServer","canProcess","doProcessTick","remove");
        provider.sequence(process+"MultiblockProcessor","toNBT","getRecipeId","writeExtraDataToNBT");
        provider.sequence(logic+"arcfurnace.ArcFurnaceProcess","writeExtraDataToNBT","MultiblockProcessInMachine.writeExtraDataToNBT","m_128356_");
        provider.constant(logic+"mixer.MixerLogic$State","<init>",16000,1);
        provider.constant(logic+"mixer.MixerLogic$State","<init>",8000,1);
        provider.sequence(logic+"mixer.MixerLogic","enqueueNewRecipes","findRecipe","getUsedSlots","MixingProcess.<init>");
        provider.sequence(logic+"mixer.MixingProcess","doProcessTick","doProcessTick","drain","getFluidOutput","fill");
        provider.sequence(logic+"mixer.MixerLogic$State","writeSaveNBT","writeToNBT","serializeNBT","toNBT");
        provider.sequence(logic+"mixer.MixerLogic$State","readSaveNBT","readFromNBT","deserializeNBT","fromNBT");
        provider.sequence(logic+"arcfurnace.ArcFurnaceLogic$State","writeSaveNBT","serializeNBT","serializeNBT","toNBT");
        provider.sequence(logic+"arcfurnace.ArcFurnaceLogic$State","readSaveNBT","deserializeNBT","deserializeNBT","fromNBT");
        provider.constant(logic+"SqueezerLogic$State","<init>",24000,1);
        provider.constant(logic+"FermenterLogic$State","<init>",24000,1);
        provider.constant(logic+"CokeOvenLogic$State","<init>",12000,1);
        provider.constant(logic+"arcfurnace.ArcFurnaceLogic$State","<init>",12,3);
        provider.sequence(logic+"sawmill.SawmillLogic","tickServer","isProcessFinished","insertOrDrop","m_220157_");
        provider.sequence(logic+"arcfurnace.ArcFurnaceLogic","enqueueProcesses","findRecipe","addProcessToQueue","getConsumedAdditives","setInputAmounts");
        provider.sequence(logic+"RefineryLogic","tryEnqueueProcess","findRecipe","MultiblockProcessInMachine.<init>","setInputTanks","addProcessToQueue");
        provider.sequence(ie+"blocks.multiblocks.logic.FurnaceHandler","tickServer",
                "getProcessSpeed","doRecipeIO","getRecipe","getBurnTimeOf");
        provider.sequence(ie+"blocks.multiblocks.logic.sawmill.SawmillProcess","getRecipeDependentData",
                "getTotalProcessTime","getTotalProcessEnergy","getTotalProcessTime");
        provider.sequence(ie+"blocks.multiblocks.logic.sawmill.SawmillProcess","processStep",
                "extractEnergy","extractEnergy","getRelativeProcessStep");
        provider.sequence(ie+"crafting.serializers.SawmillRecipeSerializer","readFromJson",
                "getAsJsonArray","addToSecondaryStripping","addToSecondaryOutput");
        provider.sequence("blusunrize.immersiveengineering.api.crafting.CrusherRecipe","getActualItemOutputs",
                "StackWithChance.stack","nextFloat","StackWithChance.chance","add");
        provider.sequence(ie+"crafting.ArcRecyclingRecipe","matches","test");
        provider.sequence(ie+"blocks.multiblocks.logic.arcfurnace.ArcFurnaceLogic","enqueueProcesses",
                "addProcessToQueue","getConsumedAdditives","getCount");
        String serializer=ie+"crafting.serializers.ArcFurnaceRecipeSerializer";
        provider.sequence(serializer,"toNetwork","IngredientWithSize.write","getOutputs","writeDouble");
        provider.sequence(serializer,"fromNetwork","IngredientWithSize.read","readDouble","ArcRecyclingRecipe.<init>");
        provider.sequence(root+"entity.npc.Villager","startTrading","updateSpecialPrices","setTradingPlayer","openTradingScreen");
        provider.sequence(root+"item.trading.Merchant","openTradingScreen","openMenu","getOffers","sendMerchantOffers");
        provider.sequence("net.minecraft.server.level.ServerPlayer","openMenu","initMenu","PlayerContainerEvent$Open.<init>","post");
        provider.sequence(root+"entity.npc.Villager","stopTrading","resetSpecialPrices");
        provider.sequence(root+"entity.npc.Villager","shouldRestock","resetNumberOfRestocks","allowedToRestock","needsToRestock");
        provider.sequence(root+"entity.npc.Villager","resetNumberOfRestocks","catchUpDemand");
        provider.sequence(root+"entity.npc.Villager","catchUpDemand","resetUses","updateDemand");
        provider.sequence(root+"entity.npc.Villager","restock","updateDemand","resetUses","resendOffersToTradingPlayer");
        provider.sequence(root+"item.trading.MerchantOffer","getCostA","floor","max","clamp","copyWithCount");
        String merchant="net.minecraft.world.item.trading.MerchantOffer";
        provider.sequence(merchant,"satisfiedBy","isRequiredItem","ItemStack.getCount","isRequiredItem","ItemStack.getCount");
        provider.sequence(merchant,"isRequiredItem","ItemStack.isSameItem","ItemStack.hasTag","NbtUtils.compareNbt");
        provider.sequence(merchant,"take","satisfiedBy","ItemStack.shrink","getCostB","ItemStack.shrink");
        provider.sequence(merchant,"createTag","ItemStack.save","ItemStack.save","ItemStack.save");
        String silent="net.silentchaos512.gear.";
        for(var type:java.util.List.of("Pickaxe","Hoe","Shovel"))
            provider.sequence(silent+"item.gear.Gear"+type+"Item","m_6813_","GearHelper.onBlockDestroyed");
        provider.sequence(silent+"util.GearHelper","onBlockDestroyed","isBroken","getDamageOnBlockBreak","attemptDamage");
        provider.sequence(silent+"util.GearData","getConstructionParts","getData","PartData.read","PartDataList.add");
        provider.sequence(silent+"gear.part.PartData","read","getIdWithDefaultNamespace","PartManager.get","ItemStack.m_41712_","of");
        provider.sequence(silent+"gear.part.PartData","fromMaterialSubstitute","getPartSubstitute","getCompoundPartItem","CompoundPartItem.create","from");
        provider.sequence(silent+"gear.part.CompoundPart","getMaterials","getItem","CompoundPartItem.getMaterials");
        provider.sequence(silent+"item.CompoundPartItem","getMaterials","MaterialList.deserializeNbt");
        provider.sequence(silent+"api.material.MaterialList","deserializeNbt","MaterialInstance.read","List.add");
        provider.sequence(silent+"crafting.recipe.ShapelessCompoundPartRecipe","getMaterials","MaterialInstance.from","MaterialList.add");
        provider.sequence(silent+"gear.material.MaterialInstance","of","MaterialGrade.fromStack");
        provider.sequence(silent+"api.part.MaterialGrade","fromStack","fromNbt");
        provider.sequence(silent+"item.CompoundPartItem","create","MaterialList.serializeNbt");
        provider.sequence(silent+"crafting.recipe.GearPartSwapRecipe","matches","uniqueOfType","PartData.from","supportsPart","getMaxPerItem");
        provider.sequence(silent+"crafting.recipe.GearPartSwapRecipe","getRemainingItems","uniqueMatch","GearData.getConstructionParts","PartData.from","getPartsOfType","getMaxPerItem","onRemoveFromGear","PartData.getItem");
        provider.sequence(silent+"crafting.recipe.GearPartSwapRecipe","assemble","PartData.from","PartDataList.remove","PartDataList.add","GearData.writeConstructionParts","GearData.recalculateStats");
        provider.sequence(silent+"gear.material.MaterialInstance","canRepair","IMaterial.allowedInPart","GearData.getTier","getTier");
        provider.sequence(silent+"gear.material.MaterialInstance","getRepairValue","canRepair","GearHelper.getDurabilityStat","getStat","getStat","GearHelper.getRepairModifier","getBonusEfficiency","Math.round");
        provider.sequence(silent+"crafting.recipe.QuickRepairRecipe","assemble","repairWithLooseMaterials","RepairKitItem.getDamageToRepair","GearData.incrementRepairCount","GearData.recalculateStats");
        provider.sequence("blusunrize.immersiveengineering.common.crafting.serializers.BlueprintCraftingRecipeSerializer","readFromJson","readOutput","IngredientWithSize.deserialize");
        provider.sequence("blusunrize.immersiveengineering.common.crafting.IngredientWithSizeSerializer","parse","Ingredient.m_43917_");
        provider.sequence(silent+"event.RepairHandler","handleGearRepair","MaterialInstance.getRepairValue","GearData.getStat","Math.round","AnvilUpdateEvent.setCost","AnvilUpdateEvent.setMaterialCost");
        provider.sequence(silent+"crafting.recipe.QuickRepairRecipe","repairWithLooseMaterials","getRepairValueFromMaterials","getKitEfficiency","GearData.getStat","Math.round");
        provider.sequence(silent+"crafting.recipe.QuickRepairRecipe","getRepairValueFromMaterials","MaterialInstance.from","MaterialInstance.getRepairValue","GearData.getStat");
        provider.sequence(silent+"item.RepairKitItem","getMaterialsToRepair","getStoredMaterials","GearData.getStat","getRepairEfficiency","MaterialInstance.getRepairValue","Math.round","Math.min");
        provider.sequence("com.simibubi.create.content.processing.recipe.ProcessingOutput","deserialize","TagParser.m_129359_","ItemStack.m_41751_");
        provider.sequence("blusunrize.immersiveengineering.api.crafting.IERecipeSerializer","lambda$readOutput$0","ShapedRecipe.m_151274_");
        provider.sequence("net.minecraftforge.common.crafting.StrictNBTIngredient","test","ItemStack.areShareTagsEqual");
        provider.sequence("com.simibubi.create.content.processing.recipe.ProcessingRecipeSerializer","readFromJson","Ingredient.m_43917_","ProcessingOutput.deserialize");
        provider.sequence("com.simibubi.create.content.processing.basin.BasinRecipe","apply","Ingredient.test","rollResults");
        for(String action:java.util.List.of("getMaxCrafted","consumeInputs"))
            provider.sequence("blusunrize.immersiveengineering.api.crafting.BlueprintCraftingRecipe",action,"IngredientWithSize.testIgnoringSize");
        provider.sequence("blusunrize.immersiveengineering.api.crafting.IngredientWithSize","testIgnoringSize","Ingredient.test");
        provider.sequence(silent+"gear.material.MaterialInstance","read","MaterialManager.get","readOrGetDefaultItem","of");
        provider.sequence(silent+"gear.material.MaterialInstance","write","ItemStack.m_41739_");
        provider.sequence("net.minecraft.world.item.crafting.ShapedRecipe","itemStackFromJson","CraftingHelper.getItemStack");
        provider.sequence(ie.replace("common.","api.")+"crafting.MetalPressRecipe","findRecipe","getRecipesByMold","matches","getActualRecipe");
        System.out.println("CHECKED trade, anvil, industrial and attribute call order="+provider.sequences);
        // Invoke only Placebo's pure cost helper from the locked jar, not a menu or a running world.
        var xp=Class.forName("dev.shadowsoffire.placebo.util.EnchantmentUtils")
                .getMethod("getTotalExperienceForLevel",int.class);
        int total=0;
        for(int n=1;n<=39;n++){
            total+=n<=15?7+2*(n-1):n<=30?37+5*(n-16):112+9*(n-31);
            if(!Integer.valueOf(total).equals(xp.invoke(null,n)))throw new AssertionError("Unexpected XP at "+n);
        }
        System.out.println("CHECKED native experience costs=39");
    }

    // Check the game's own trade table without instantiating villagers or booting registries.
    private void industrialTrades() throws Exception {
        String root="net.minecraft.world.entity.npc.VillagerTrades";
        var expected=new java.util.HashMap<>(java.util.Map.ofEntries(
            java.util.Map.entry("ARMORER/IRON_INGOT","4,12,10"),
            java.util.Map.entry("TOOLSMITH/IRON_INGOT","4,12,10"),
            java.util.Map.entry("WEAPONSMITH/IRON_INGOT","4,12,10"),
            java.util.Map.entry("ARMORER/IRON_LEGGINGS","7,1,12,1,0.2"),
            java.util.Map.entry("ARMORER/IRON_HELMET","5,1,12,1,0.2"),
            java.util.Map.entry("ARMORER/IRON_CHESTPLATE","9,1,12,1,0.2"),
            java.util.Map.entry("ARMORER/IRON_BOOTS","4,1,12,1,0.2"),
            java.util.Map.entry("WEAPONSMITH/IRON_AXE","3,1,12,1,0.2"),
            java.util.Map.entry("TOOLSMITH/IRON_AXE","1,3,10,0.2"),
            java.util.Map.entry("TOOLSMITH/IRON_PICKAXE","3,3,10,0.2"),
            java.util.Map.entry("FISHERMAN/COD_BUCKET","3,1,16,1")));
        int checked=expected.size();
        for(var m:getClassNode(root).methods)if(m.name.equals("lambda$static$0") && m.desc.equals("(Ljava/util/HashMap;)V")){
            String profession="";
            for(var insn:m.instructions)if(insn instanceof org.objectweb.asm.tree.FieldInsnNode f){
                if(f.owner.endsWith("/VillagerProfession"))profession=f.name;
                if(!f.owner.endsWith("/Items"))continue;
                String key=profession+"/"+f.name;
                if(!expected.containsKey(key))continue;
                var constants=new java.util.ArrayList<String>();
                for(var v=f.getNext();v!=null;v=v.getNext()){
                    if(v instanceof MethodInsnNode call && call.owner.contains("VillagerTrades$"))break;
                    if(v instanceof org.objectweb.asm.tree.LdcInsnNode c)constants.add(c.cst.toString());
                    if(v instanceof org.objectweb.asm.tree.IntInsnNode n)constants.add(""+n.operand);
                    if(v.getOpcode()>=3 && v.getOpcode()<=8)constants.add(""+(v.getOpcode()-3));
                }
                if(!String.join(",",constants).equals(expected.remove(key)))throw new AssertionError(key+" "+constants);
            }
        }
        if(!expected.isEmpty())throw new AssertionError("Unknown vanilla trade table "+expected);
        for(String type:new String[]{"EmeraldForItems","ItemsForEmeralds"}){
            boolean verified=false;
            for(var m:getClassNode(root+"$"+type).methods)if(m.name.equals("<init>"))
                for(var i:m.instructions)if(i instanceof org.objectweb.asm.tree.LdcInsnNode c
                        && Float.valueOf(.05f).equals(c.cst))verified=true;
            if(!verified)throw new AssertionError("Missing price multiplier for "+type);
        }
        System.out.println("CHECKED vanilla industrial trades="+checked);
    }

    private boolean resolves(String owner,String name,String desc,boolean field,boolean stat) throws Exception {
        if("java/lang/Enum".equals(owner) && !field)
            return java.util.Arrays.stream(Enum.class.getDeclaredMethods()).anyMatch(m->m.getName().equals(name)
                && org.objectweb.asm.Type.getMethodDescriptor(m).equals(desc) && visible(m.getModifiers(),stat));
        if(owner==null || owner.startsWith("java/"))return false;
        var cls=getClassNode(owner);
        for(var member:field?cls.fields:cls.methods){
            if(member instanceof org.objectweb.asm.tree.FieldNode f && f.name.equals(name) && f.desc.equals(desc))
                return visible(f.access,stat);
            if(member instanceof org.objectweb.asm.tree.MethodNode m && m.name.equals(name) && m.desc.equals(desc))
                return visible(m.access,stat);
        }
        for(String parent:cls.interfaces)if(resolves(parent,name,desc,field,stat))return true;
        return resolves(cls.superName,name,desc,field,stat);
    }
    private static boolean visible(int flags,boolean stat){
        return java.lang.reflect.Modifier.isPublic(flags) && java.lang.reflect.Modifier.isStatic(flags)==stat;
    }
    // Check the exact skipped branch, not just whether the injector linked.
    private static void wearBranch(org.objectweb.asm.tree.ClassNode target) {
        var tick=target.methods.stream().filter(m->m.name.equals("tickServer")).findFirst().orElseThrow();
        var events=new java.util.ArrayList<String>();
        var slots=new java.util.ArrayList<Integer>();
        for(var insn:tick.instructions) {
            if(insn instanceof MethodInsnNode c) {
                if(c.name.contains("exchange$emptyBuffer"))events.add("correct");
                else if(java.util.Set.of("tickServer","getEnergyStored","setStackInSlot","m_220157_").contains(c.name))
                    events.add(c.name);
            }
            if(insn instanceof org.objectweb.asm.tree.FieldInsnNode f && f.name.equals("active")
                    && f.getOpcode()==org.objectweb.asm.Opcodes.PUTFIELD)events.add("sync");
            if(insn instanceof org.objectweb.asm.tree.IntInsnNode n && (n.operand==23||n.operand==26))slots.add(n.operand);
            if(insn.getOpcode()==org.objectweb.asm.Opcodes.RETURN)events.add("exit");
        }
        if(!events.equals(java.util.List.of("tickServer","sync","getEnergyStored","correct","exit",
                "m_220157_","setStackInSlot","exit")) || !slots.equals(java.util.List.of(23,26)))
            throw new AssertionError("Changed arc wear or return path "+events+" "+slots);
    }

    private void constant(String owner, String method, int value, int expected) throws Exception {
        int count=0;
        for(var m:getClassNode(owner).methods)if(m.name.equals(method))
            for(var insn:m.instructions)if(insn instanceof org.objectweb.asm.tree.IntInsnNode c && c.operand==value)count++;
        if(count!=expected)throw new AssertionError("Changed capacity "+owner+" "+value+" x "+count);
    }


    // This evidence is only valid for a take with the original left and right
    // slots and the result in this order. Guard the Forge argument reordering.
    private static void verifyShift(ExchangeWeave provider,org.spongepowered.asm.mixin.transformer.IMixinTransformer tx,
                                    boolean srg)throws Exception{
        String name="net.minecraft.world.inventory.ItemCombinerMenu";
        String method=srg?"m_7648_":"quickMoveStack";
        var cls=provider.getClassNode(name);
        if(!tx.transformClass(MixinEnvironment.getCurrentEnvironment(),name,cls))
            throw new AssertionError("No shift-click observer");
        int starts=0,ends=0,returns=0;
        for(var m:cls.methods)if(m.name.equals(method)){
            new Analyzer<BasicValue>(new BasicVerifier()).analyze(cls.name,m);
            for(var op:m.instructions){
                if(op instanceof MethodInsnNode call && call.owner.equals(cls.name)){
                    if(call.name.contains("exchange$startShift"))starts++;
                    if(call.name.contains("exchange$finishShift"))ends++;
                }
                if(op.getOpcode()==org.objectweb.asm.Opcodes.ARETURN)returns++;
            }
        }
        if(starts!=1 || returns<2 || ends!=returns)throw new AssertionError(method+" shift hooks "+starts+"/"+ends+"/"+returns);
        if(!srg)provider.sequence(name,method,"Slot.getItem","ItemStack.copy","moveItemStackTo","Slot.onQuickCraft","Slot.onTake");
        System.out.println("CHECKED anvil shift "+method+" returns="+returns);
    }

    private void verifyAnvilReceipt() throws Exception {
        var event="net.minecraftforge.event.entity.player.AnvilRepairEvent";
        var owner=event.replace('.','/');
        var hooks=getClassNode("net.minecraftforge.common.ForgeHooks");
        int verified=0;
        for(var method:hooks.methods)if(method.name.equals("onAnvilRepair")){
            for(var insn:method.instructions)if(insn instanceof MethodInsnNode call &&
                    call.owner.equals(owner) && call.name.equals("<init>")){
                var cursor=insn.getPrevious();
                // Walk backwards: result, right, left, player.
                for(int expected:new int[]{1,3,2,0}){
                    while(cursor!=null && cursor.getOpcode()<0)cursor=cursor.getPrevious();
                    if(!(cursor instanceof org.objectweb.asm.tree.VarInsnNode arg) ||
                            cursor.getOpcode()!=org.objectweb.asm.Opcodes.ALOAD || arg.var!=expected)
                        throw new AssertionError("Forge changed its anvil event argument order");
                    cursor=cursor.getPrevious();
                }
                verified++;
            }
        }
        if(verified!=1)throw new AssertionError("Expected one Forge anvil event");
        var type=getClassNode(event);
        for(var key:java.util.List.of("left","right","output")){
            int slot=switch(key){case "left"->2;case "right"->3;default->4;};
            int fields=0;
            for(var method:type.methods)for(var insn:method.instructions)
                if(insn instanceof org.objectweb.asm.tree.FieldInsnNode field &&
                    field.owner.equals(owner) && field.name.equals(key)){
                    if(method.name.equals("<init>") && field.getOpcode()==org.objectweb.asm.Opcodes.PUTFIELD &&
                        insn.getPrevious() instanceof org.objectweb.asm.tree.VarInsnNode input && input.var==slot)fields|=1;
                    if(method.name.equalsIgnoreCase("get"+key) && field.getOpcode()==org.objectweb.asm.Opcodes.GETFIELD)fields|=2;
                }
            if(fields!=3)throw new AssertionError("Unexpected anvil event "+key);
        }
        sequence("net.minecraftforge.common.ForgeHooks","onAnvilRepair","AnvilRepairEvent.<init>","post","getBreakChance");
        // Placebo 8.6.3 uses a cumulative cost twice for its affordability
        // test. Debiting instead calls Player.giveExperiencePoints (m_6756_).
        String utility="dev.shadowsoffire.placebo.util.EnchantmentUtils";
        sequence(utility,"getExperience","getTotalExperienceForLevel","getTotalExperienceForLevel");
        sequence(utility,"chargeExperience","getExperience","m_6756_","getExperience");
        sequence("net.minecraft.world.entity.player.Player","giveExperiencePoints","getAmount","getXpNeededForNextLevel");
        System.out.println("CHECKED anvil receipt inputs, output and experience source");
    }

    private int sequences;
    private void sequence(String owner,String name,String... calls) throws Exception {
        var cls=getClassNode(owner);
        for(var m:cls.methods)if(m.name.equals(name)){
            int index=0;
            for(var insn:m.instructions)if(insn instanceof MethodInsnNode call){
                String signature=call.owner+"."+call.name;
                if((call.name.equals(calls[index]) || signature.endsWith("/"+calls[index])) && ++index==calls.length){ sequences++; return; }
            }
        }
        throw new AssertionError(owner+"."+name+" missing "+String.join(", ",calls));
    }
}
