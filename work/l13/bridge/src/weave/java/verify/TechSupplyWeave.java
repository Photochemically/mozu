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
        var name="net.minecraft.world.level.storage.loot.LootTable";
        var node=provider.getClassNode(name,false);
        var fill=named?"fill":"m_287188_";
        if(!tx.transformClass(env,name,node))throw new AssertionError("No LootTable transformation");
        int calls=0,exits=0,handlers=0;
        for(var method:node.methods) {
            boolean entry=method.name.equals(fill);
            boolean hook=method.name.endsWith("expedition$techSupply");
            if(!entry && !hook)continue;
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
                    if(entry && c.name.endsWith("expedition$techSupply"))calls++;
                    if(hook && c.owner.equals("dev/expedition/bridge/content/wda/TechSupplyPilot")
                            && c.name.equals("afterFill"))handlers++;
                }
            }
        }
        if(calls!=2 || exits!=2 || handlers!=1)throw new AssertionError("Wrong supply hook count: "+calls+"/"+exits+"/"+handlers);
        var box=provider.getClassNode("net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity",false);
        var unpack=box.methods.stream().filter(m->m.name.equals(named?"unpackLootTable":"m_59640_")).findFirst().orElseThrow();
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
        System.out.println("Verified tech supplies "+(named?"named":"SRG")+": clear before fill, normal and overflow hooks");
    }
}
