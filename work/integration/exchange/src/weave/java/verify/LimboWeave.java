package verify;

import java.lang.invoke.MethodHandles;
import java.util.Map;
import java.util.function.Predicate;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.objectweb.asm.*;
import org.objectweb.asm.commons.MethodRemapper;
import org.objectweb.asm.commons.Remapper;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.transformer.IMixinTransformer;

/** Offline checks of the pinned DD goal and Forge's own blocking branch. No game bootstrap. */
public final class LimboWeave {
    private static MethodNode find(ClassNode c,String name,String desc){
        return c.methods.stream().filter(m->m.name.equals(name)&&m.desc.equals(desc)).findFirst()
            .orElseThrow(()->new AssertionError(c.name+" missing "+name+desc));
    }
    private static int call(MethodNode m,String owner,String fragment){
        int at=-1;
        for(var i:m.instructions)if(i instanceof MethodInsnNode c && c.owner.equals(owner)&&c.name.contains(fragment)){
            if(at>=0)throw new AssertionError("multiple "+fragment);
            at=m.instructions.indexOf(c);
        }
        if(at<0)throw new AssertionError(m.name+" missing "+fragment);
        return at;
    }
    static void monolith(ExchangeWeave source,IMixinTransformer tx,MixinEnvironment env,boolean dev)throws Exception{
        String name="org.dimdev.dimdoors.entity.ai.MonolithAggroGoal";
        var goal=source.getClassNode(name);
        String predicate="net/minecraft/world/entity/ai/targeting/TargetingConditions";
        String trial="dev/expedition/exchange/LimboTrial";
        var init=find(goal,"<init>","(Lorg/dimdev/dimdoors/entity/MonolithEntity;F)V");
        var refresh=find(goal,"getTarget","()Lnet/minecraft/world/entity/player/Player;");
        var tick=find(goal,"m_8037_","()V");
        var stop=find(goal,"m_8041_","()V");
        call(stop,"org/dimdev/dimdoors/entity/MonolithEntity","setAggro");
        // DD ships SRG bytecode. Exercise the two ForgeGradle name aliases on a separate class node.
        if(dev){
            tick.name="tick";
            ((MethodInsnNode)init.instructions.get(call(init,predicate,"m_26888_"))).name="selector";
        }
        call(tick,"org/dimdev/dimdoors/api/util/TeleportUtil","teleport");
        call(refresh,"net/minecraft/world/level/Level","m_45949_");
        if(!tx.transformClass(env,name,goal))throw new AssertionError("DD goal not transformed");
        if(call(init,goal.name,dev?"exchange$gazeDev":"exchange$gazeSrg")>=call(init,predicate,dev?"selector":"m_26888_")
            || call(refresh,goal.name,"exchange$refreshGaze")>=call(refresh,"net/minecraft/world/level/Level","m_45949_")
            || call(tick,goal.name,"exchange$endGaze")>=call(tick,"org/dimdev/dimdoors/entity/MonolithEntity","facePlayer"))
            throw new AssertionError("gaze interception too late");
        // Both aliases have handler bodies. Count call sites on the actual constructor.
        var installed=(MethodInsnNode)init.instructions.get(call(init,goal.name,"exchange$gaze"));
        int checks=0,filters=0;
        for(var m:goal.methods){
            new Analyzer<BasicValue>(new BasicVerifier()).analyze(goal.name,m);
            if(m.name.equals(installed.name)){call(m,trial,"gazeTargets");filters++;}
            if(m.name.contains("exchange$endGaze") || m.name.contains("exchange$refreshGaze")){
                if(call(m,trial,"guardedFromGaze")>=call(m,"net/minecraft/world/entity/ai/goal/Goal","m_8041_"))
                    throw new AssertionError("unconditional reset");
                if(m.name.contains("endGaze"))call(m,"org/spongepowered/asm/mixin/injection/callback/CallbackInfo","cancel");
                checks++;
            }
        }
        if(checks!=2 || filters!=1)throw new AssertionError("gaze checks="+checks+" filters="+filters);
        retarget(goal,source.getClassNode(trial.replace('/','.')),stop,installed.name);
        System.out.println("WOVEN monolith "+(dev?"alias":"SRG")+" candidate=1 refresh=1 tick=1");
    }

    /** Stand-ins for players and the goal's mob. Seat eligibility itself is tested in LimboCooperationTest. */
    public static class Gaze {
        public Gaze target,mob=this;
        public boolean sheltered;
        public int aggro;
        public void setAggro(int amount){aggro=amount;}
        public static boolean guardedFromGaze(Gaze player){return player!=null && player.sheltered;}
    }

    // Execute the merged handlers, DD's stop() and the component's predicate against three travellers.
    // Only the player lookup is stubbed. The callback and the branches are the real ones.
    @SuppressWarnings("unchecked")
    private static void retarget(ClassNode goal,ClassNode trial,MethodNode stop,String installed)throws Exception{
        String probe="verify/MonolithProbe",input=Type.getInternalName(Gaze.class);
        var remap=new Remapper(){
            @Override public String map(String owner){
                if(owner.equals(goal.name)||owner.equals(trial.name)||owner.equals("net/minecraft/world/entity/ai/goal/Goal"))return probe;
                return owner.startsWith("net/minecraft/")||owner.endsWith("/MonolithEntity")?input:owner;
            }
        };
        var cw=new ClassWriter(ClassWriter.COMPUTE_FRAMES|ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17,Opcodes.ACC_PUBLIC,probe,null,input,null);
        var init=cw.visitMethod(Opcodes.ACC_PUBLIC,"<init>","()V",null,null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD,0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL,input,"<init>","()V",false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0,0);
        init.visitEnd();
        var methods=new java.util.ArrayList<MethodNode>();
        methods.add(stop);
        for(var m:goal.methods)if(m.name.equals(installed)||m.name.contains("exchange$endGaze")||m.name.contains("exchange$refreshGaze"))methods.add(m);
        for(var m:trial.methods)if(m.name.equals("gazeTargets")||m.name.startsWith("lambda$gazeTargets$"))methods.add(m);
        for(var m:methods){
            String name=m.name.contains("exchange$endGaze")?"beforeTick":m.name.contains("exchange$refreshGaze")?"beforeRefresh":m.name;
            var out=cw.visitMethod(Opcodes.ACC_PUBLIC|(m.access&Opcodes.ACC_STATIC),name,remap.mapMethodDesc(m.desc),null,null);
            m.accept(new MethodRemapper(out,remap));
        }
        cw.visitEnd();
        var type=MethodHandles.lookup().defineClass(cw.toByteArray());
        var ai=(Gaze)type.getConstructor().newInstance();
        var near=new Gaze();var next=new Gaze();var excluded=new Gaze();
        var filter=(Predicate<Gaze>)type.getMethod(installed,Predicate.class).invoke(ai,(Predicate<Gaze>)p->p!=excluded);
        var refresh=type.getMethod("beforeRefresh",CallbackInfoReturnable.class);
        var tick=type.getMethod("beforeTick",CallbackInfo.class);
        for(boolean enrolled:new boolean[]{false,true,false}){
            near.sheltered=enrolled;
            if(filter.test(excluded)||filter.test(near)==enrolled||!filter.test(next))throw new AssertionError("lost DD target filter");
            ai.target=near;ai.aggro=249;
            refresh.invoke(ai,new CallbackInfoReturnable<>("refresh",false));
            if(ai.target!=(enrolled?null:near)||ai.aggro!=(enrolled?0:249))throw new AssertionError("charge transferred");
            ai.target=near;ai.aggro=249;
            var callback=new CallbackInfo("tick",true);
            tick.invoke(ai,callback);
            if(callback.isCancelled()!=enrolled||ai.target!=(enrolled?null:near)||ai.aggro!=(enrolled?0:249))
                throw new AssertionError("incorrect tick interruption");
            ai.target=next;ai.aggro=1;
            callback=new CallbackInfo("tick",true);
            tick.invoke(ai,callback);
            if(callback.isCancelled()||ai.target!=next||ai.aggro!=1)throw new AssertionError("bystander blocked");
        }
        System.out.println("CHECKED gaze handlers filter, charge reset, cancellation and release");
    }

    // The same stand-in supplies the entity, held stack and item; only their input values are simulated.
    public static final class Input {
        public static final Input SHIELD_BLOCK=new Input();
        public Input useItem=this;
        public int useItemRemaining;
        boolean using,empty,shield;
        public boolean isUsingItem(){return using;}
        public boolean isEmpty(){return empty;}
        public Input getItem(){return this;}
        public boolean canPerformAction(Input action){return shield && action==SHIELD_BLOCK;}
        public int getUseDuration(Input stack){if(stack!=this)throw new AssertionError();return 72000;}
    }
    static void shield(ExchangeWeave source,boolean dev)throws Exception{
        var entity=source.getClassNode("net.minecraft.world.entity.LivingEntity");
        var method=find(entity,dev?"isBlocking":"m_21254_","()Z");
        String input=Type.getInternalName(Input.class);
        var names=Map.of("m_6117_","isUsingItem","m_41619_","isEmpty","m_41720_","getItem",
            "m_8105_","getUseDuration","f_20935_","useItem","f_20936_","useItemRemaining");
        // Copy the complete native conditional, including its delay, into a disposable static method.
        var cw=new ClassWriter(ClassWriter.COMPUTE_FRAMES|ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17,Opcodes.ACC_PUBLIC,"verify/ShieldProbe",null,"java/lang/Object",null);
        var output=cw.visitMethod(Opcodes.ACC_PUBLIC|Opcodes.ACC_STATIC,"probe","(L"+input+";)Z",null,null);
        method.accept(new MethodRemapper(output,new Remapper(){
            @Override public String map(String owner){return owner.startsWith("net/")?input:owner;}
            @Override public String mapFieldName(String o,String n,String d){return names.getOrDefault(n,n);}
            @Override public String mapMethodName(String o,String n,String d){return names.getOrDefault(n,n);}
        }));
        cw.visitEnd();
        var probe=MethodHandles.lookup().defineHiddenClass(cw.toByteArray(),false).lookupClass().getMethod("probe",Input.class);
        var p=new Input();
        int runs=0;
        for(int bits=0;bits<8;bits++)for(int ticks:new int[]{0,1,4,5,6,40}){
            p.using=(bits&1)!=0;p.empty=(bits&2)!=0;p.shield=(bits&4)!=0;p.useItemRemaining=72000-ticks;
            boolean expected=p.using && !p.empty && p.shield && ticks>=5;
            if((boolean)probe.invoke(null,p)!=expected)throw new AssertionError("Forge shield flags="+bits+" ticks="+ticks);
            runs++;
        }
        System.out.println("CHECKED Forge "+method.name+" cases="+runs);
    }
}
