package verify;

import java.util.*;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.transformer.IMixinTransformer;
import org.spongepowered.asm.service.IClassBytecodeProvider;
import static verify.P3Weave.requireOrder;

/** Run the same transformer on both overloaded attack callbacks and the exact transition/fuse code. */
final class PumpkinHazardWeave {
    private static final String BOMB="PumpkinBombPriObnovlieniiTikaSushchnosti";
    private static final String FUSE="LivingBombKazhdyiTikVoVriemiaEffiekta";
    private static final Map<String,String> NAMES=Map.of(
            "m_7967_","addFreshEntity","m_5565_","setRaining","m_254849_","explode",
            "m_7292_","addEffect","m_6128_","ignoreExplosion");

    static void prepare(MethodNode method,boolean named) {
        if(!named)return;
        for(var i:method.instructions)if(i instanceof MethodInsnNode c)c.name=NAMES.getOrDefault(c.name,c.name);
    }

    private static void check(boolean ok,String why) {
        if(!ok)throw new AssertionError("Pumpkin hazards: "+why);
    }

    private static MethodNode method(ClassNode cls,boolean attack) {
        var methods=cls.methods.stream().filter(m->m.name.equals("execute") &&
                m.desc.startsWith(attack?"(Lnet/minecraftforge/eventbus/api/Event;":"(Lnet/minecraft/world/level/LevelAccessor;")).toList();
        check(methods.size()==1,cls.name);
        return methods.get(0);
    }

    private static ClassNode transform(IClassBytecodeProvider provider,IMixinTransformer tx,MixinEnvironment env,
            String name,boolean named,boolean attack)throws Exception {
        var cls=provider.getClassNode(name,false);
        var method=method(cls,attack);
        if(attack)verifyThreshold(method,name.contains("LordPumpkinheadatack"));
        prepare(method,named);
        if(named)for(var i:method.instructions)if(i instanceof MethodInsnNode c && c.name.equals("m_21223_"))c.name="getHealth";
        check(tx.transformClass(env,name,cls),name);
        for(var m:cls.methods)if(m.name.equals("execute") || m.name.contains("expedition$"))
            new Analyzer<BasicValue>(new BasicVerifier()).analyze(cls.name,m);
        return cls;
    }

    /** SRG locals 8 and 9 are the attacked entity and causing entity respectively. The max-health
     * operand is the victim's for BOTH comparisons. Do not assume that it belongs to the boss. */
    private static void verifyThreshold(MethodNode method,boolean mounted) {
        var aliases=new HashMap<Integer,Integer>();
        var reads=new ArrayList<String>();
        int halves=0,offsets=0;
        for(var i:method.instructions) {
            if(i instanceof VarInsnNode store && store.getOpcode()==Opcodes.ASTORE
                    && store.getPrevious() instanceof TypeInsnNode cast && cast.getOpcode()==Opcodes.CHECKCAST
                    && cast.getPrevious() instanceof VarInsnNode in && in.getOpcode()==Opcodes.ALOAD)
                aliases.put(store.var,in.var);
            if(i instanceof MethodInsnNode call && (call.name.equals("m_21223_") || call.name.equals("m_21233_"))) {
                var ref=(VarInsnNode)call.getPrevious();
                reads.add(call.name+aliases.get(ref.var));
            }
            if(i.getOpcode()==Opcodes.FDIV && i.getPrevious().getOpcode()==Opcodes.FCONST_2)halves++;
            if(i.getOpcode()==Opcodes.FSUB && i.getPrevious() instanceof LdcInsnNode constant
                    && Float.valueOf(50).equals(constant.cst))offsets++;
        }
        check(reads.equals(List.of("m_21223_9","m_21233_8","m_21223_9","m_21233_8"))
                && halves==2 && offsets==(mounted?2:0),"attacker HP vs victim max HP");
    }

    private static int count(MethodNode method,String suffix) {
        int hits=0;
        for(var i:method.instructions)if(i instanceof MethodInsnNode c && c.name.endsWith(suffix))hits++;
        return hits;
    }

    private static void redirected(ClassNode cls,boolean named,String hook,String raw,int n,String handler) {
        var method=method(cls,false);
        check(count(method,raw)==0 && count(method,NAMES.get(raw))==0,cls.name+" bypass "+raw);
        String name="expedition$"+hook+(named?"Dev":"");
        check(count(method,name)==n,cls.name+" "+name);
        for(var i:method.instructions)if(i instanceof MethodInsnNode c && c.name.endsWith(name)) {
            check(c.owner.equals(cls.name) && cls.methods.stream().anyMatch(m->m.name.equals(c.name) && m.desc.equals(c.desc)),
                    cls.name+" unresolved "+name);
            check(c.getNext().getOpcode()==Opcodes.POP,cls.name+" consumes result "+name);
        }
        requireOrder(cls,name,handler);
    }

    private static void weather(ClassNode cls,boolean named) {
        String hook="expedition$pumpkinWeather"+(named?"Dev":"");
        var method=method(cls,false);
        check(count(method,"m_5565_")==0 && count(method,"setRaining")==0 && count(method,hook)==1,cls.name+" weather");
        requireOrder(cls,hook,"weather");
    }

    private static void blast(ClassNode cls,boolean named,boolean delayed) {
        String stem=delayed?"pumpkinDelayed":"pumpkinBomb";
        redirected(cls,named,stem+"Blast","m_254849_",delayed?4:1,"explode");
        redirected(cls,named,stem+"Flame","m_7292_",1,"flame");
        String suffix=named?"Dev":"";
        var method=method(cls,false);
        int modes=0;
        for(var i:method.instructions)if(i instanceof FieldInsnNode field && field.owner.endsWith("Level$ExplosionInteraction")) {
            check(field.name.equals(delayed?"MOB":"NONE"),cls.name+" unexpected blast type");
            modes++;
        }
        check(modes==(delayed?4:1),cls.name+" blast count");
        if(delayed) {
            String gate="expedition$pumpkinFuse",boom="expedition$"+stem+"Blast"+suffix;
            check(count(method,gate)==2,cls.name+" detonation gate");
            requireOrder(cls,"execute","m_19557_",gate,named?"getHealth":"m_21223_",boom,boom,boom,boom,
                    gate,named?"ignoreExplosion":"m_6128_","m_6469_","m_6443_","expedition$"+stem+"Flame"+suffix,"m_21195_");
            requireOrder(cls,gate,"allowFuse","cancel");
        } else {
            requireOrder(cls,"execute",named?"discard":"m_146870_","expedition$"+stem+"Blast"+suffix,
                    "m_6443_","expedition$"+stem+"Flame"+suffix,"expedition$pumpkinSoil"+suffix);
        }
    }

    private static void attack(ClassNode cls,boolean named,boolean mounted) {
        var method=method(cls,true);
        String gate="expedition$pumpkinAttack",arm="expedition$pumpkinArm"+(named?"Dev":"");
        int arms=0,raw=0;
        boolean guard=false,afterType=false;
        int duration=0;
        String effect="";
        for(var i:method.instructions) {
            if(i instanceof TypeInsnNode t && t.getOpcode()==Opcodes.INSTANCEOF
                    && t.desc.endsWith(mounted?"/LordPumpkinheadEntity":"/LordTheHeadlessEntity"))afterType=true;
            if(i instanceof FieldInsnNode f && f.owner.endsWith("BornInChaosV1ModMobEffects"))effect=f.name;
            if(i instanceof IntInsnNode n && n.getOpcode()==Opcodes.SIPUSH)duration=n.operand;
            if(!(i instanceof MethodInsnNode c))continue;
            if(c.name.endsWith(gate)) {
                check(afterType && !guard,cls.name+" guard must follow type test");
                guard=true;
            }
            if(c.name.endsWith(arm)) {
                check(guard && c.owner.equals(cls.name) && effect.equals("LIVING_BOMB")
                        && duration==(mounted?320:260),cls.name+" wrong effect/duration");
                arms++;
            }
            if(c.name.equals("m_7292_") || c.name.equals("addEffect")) {
                check(!effect.equals("LIVING_BOMB"),cls.name+" raw bomb");
                raw++;
            }
        }
        check(arms==1 && raw==4,cls.name+" effect count");
        requireOrder(cls,"onEntityAttacked","getEntity","getSource","m_7639_","execute");
        requireOrder(cls,gate,"allowAttack","cancel");
        requireOrder(cls,arm,"arm");
    }

    static void verify(IClassBytecodeProvider provider,IMixinTransformer tx,MixinEnvironment env,
            String bic,boolean named,Map<String,ClassNode> transformed)throws Exception {
        String base=bic+"procedures.",suffix=named?"Dev":"";
        for(String root:List.of("SerPumpkinheadG","LordPumpkinheadPriObnovlieniiTikaSushchnosti")) {
            var cls=transformed.get(base+root+"Procedure");
            redirected(cls,named,"pumpkinBolt","m_7967_",root.startsWith("Ser")?1:3,"addBolt");
            requireOrder(cls,"execute",named?"discard":"m_146870_","expedition$splitChild"+suffix,
                    "expedition$splitChild"+suffix,"expedition$pumpkinBolt"+suffix,"expedition$pumpkinWeather"+suffix);
            weather(cls,named);
        }
        for(String death:List.of("PumpkinheadKoghdaSushchnostUmiraiet","LordPumpkinheadDed"))
            weather(transform(provider,tx,env,base+death+"Procedure",named,false),named);
        for(String proc:List.of("LordPumpkinheadatack","LordTheHeadlessAtack"))
            attack(transform(provider,tx,env,base+proc+"Procedure",named,true),named,proc.startsWith("LordPumpkin"));
        blast(transform(provider,tx,env,base+FUSE+"Procedure",named,false),named,true);
        blast(transformed.get(base+BOMB+"Procedure"),named,false);
        // A helmet may cleanse the effect. It must not acquire the new arming hook.
        var hatName=base+"LordPumpkinheadsHatKazhdyiTikDliaShliemaProcedure";
        var hat=provider.getClassNode(hatName,false);
        tx.transformClass(env,hatName,hat);
        requireOrder(hat,"execute","m_21195_");
        check(hat.methods.stream().noneMatch(m->m.name.contains("expedition$pumpkin")),hatName);
        var effect=provider.getClassNode(bic+"potion.LivingBombMobEffect",false);
        requireOrder(effect,"m_6742_","execute");
        if(!named) {
            var explosion=provider.getClassNode("net.minecraft.world.level.Explosion",false);
            requireOrder(explosion,"m_46061_","m_45933_","onExplosionDetonate","m_6469_");
            var bolt=provider.getClassNode("net.minecraft.world.entity.LightningBolt",false);
            requireOrder(bolt,"m_8119_","onEntityStruckByLightning","m_8038_");
        }
        System.out.println("Pumpkin hazards "+(named?"named control":"SRG")
                +" verified 4 bolts, 4 weather calls, 2 attackers, 2 fuse guards, 5 blast sites, 2 flame sites");
    }
}
