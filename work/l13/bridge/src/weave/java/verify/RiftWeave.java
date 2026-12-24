package verify;

import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.transformer.IMixinTransformer;
import org.spongepowered.asm.service.IClassBytecodeProvider;

final class RiftWeave {
    static void verify(IClassBytecodeProvider provider,IMixinTransformer tx,MixinEnvironment env,boolean client)throws Exception{
        String name="org.dimdev.dimdoors.client.EntranceRiftBlockEntityRenderer";
        var node=provider.getClassNode(name,false);
        tx.transformClass(env,name,node);
        int hook=0,draw=0,cancel=0,original=0;
        for(var method:node.methods){
            boolean handler=method.name.endsWith("expedition$riftFace");
            for(var op:method.instructions)if(op instanceof MethodInsnNode call){
                if(call.name.endsWith("expedition$riftFace")){
                    if(!method.name.equals("render")||original!=0)throw new AssertionError("Wrong rift injection point");
                    hook++;
                }
                if(handler&&call.owner.endsWith("/RiftFaceRenderer")&&call.name.equals("draw"))draw++;
                if(handler&&call.name.equals("cancel"))cancel++;
                if(call.name.equals("renderDimensionalPortal"))original++;
            }
            if(handler||method.name.equals("render"))
                new Analyzer<BasicValue>(new BasicVerifier()).analyze(node.name,method);
        }
        int count=client?1:0;
        if(hook!=count||draw!=count||cancel!=count||original!=1)
            throw new AssertionError("Rift side/handler/fallback drift "+hook+"/"+draw+"/"+cancel+"/"+original);
        System.out.println("Verified DD entrance renderer, client="+client+", native fallback retained");
    }
}
