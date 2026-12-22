package verify;

import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;
import org.spongepowered.asm.service.IClassBytecodeProvider;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.transformer.IMixinTransformer;

/** Run the real optional targets with the release bridge and verify which add survived. */
final class CityWeave {
    private static final String DIRECT="dev/expedition/bridge/city/CityDirect";
    private static final String BOSS="dev.shadowsoffire.apotheosis.adventure.boss.";
    private static ClassNode apply(IClassBytecodeProvider provider,IMixinTransformer tx,MixinEnvironment env,
                                   String name)throws Exception{
        var node=provider.getClassNode(name,false);
        if(!tx.transformClass(env,name,node))throw new AssertionError("No city injection on "+name);
        return node;
    }
    private static void expect(ClassNode node,String method,String handler,String delegate,int sites,String residual)
            throws Exception {
        int calls=0,delegates=0,base=0;
        for(var m:node.methods){
            boolean original=m.name.equals(method);
            boolean helper=m.name.endsWith(handler);
            if(!original&&!helper)continue;
            new Analyzer<BasicValue>(new BasicVerifier()).analyze(node.name,m);
            for(var ins:m.instructions)if(ins instanceof MethodInsnNode c){
                if(original&&c.owner.equals(node.name)&&c.name.endsWith(handler))calls++;
                if(helper&&c.owner.equals(DIRECT)&&c.name.equals(delegate))delegates++;
                if(original&&c.name.equals(residual)){
                    if(calls!=0)throw new AssertionError("Support redirected before vehicle");
                    base++;
                }
            }
        }
        if(calls!=sites||delegates!=1||base!=(residual==null?0:1))
            throw new AssertionError(node.name+"."+method+" city sites="+calls+" delegates="+delegates+" untouched="+base);
    }
    static void verify(IClassBytecodeProvider provider,IMixinTransformer tx,MixinEnvironment env,boolean named)
            throws Exception {
        var slime=apply(provider,tx,env,"net.minecraft.world.entity.monster.Slime");
        expect(slime,named?"remove":"m_142687_",named?"expedition$citySlimeDev":"expedition$citySlime","split",1,null);
        var block=apply(provider,tx,env,"net.minecraft.world.level.block.InfestedBlock");
        expect(block,named?"spawnInfestation":"m_54180_",named?"expedition$infestationDev":"expedition$infestation",
                "infestation",1,null);
        if(named){
            try{
                provider.getClassNode(BOSS+"BossEvents",false);
                throw new AssertionError("Expected no Apotheosis in named fixture");
            }catch(ClassNotFoundException expected){}
        }else{
            var boss=apply(provider,tx,env,BOSS+"BossEvents");
            expect(boss,"canSpawn","expedition$cityBoss","natural",2,null);
            var support=apply(provider,tx,env,BOSS+"ApothMiniboss");
            expect(support,"transformMiniboss","expedition$citySupport","support",1,"m_7967_");
        }
        System.out.println("Verified city admissions: "+(named?"named slime and infestation, no Apotheosis":"SRG slime and infestation, boss exits, support after vehicle"));
    }
}
