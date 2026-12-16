package verify;

import java.util.*;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.transformer.IMixinTransformer;
import org.spongepowered.asm.service.IClassBytecodeProvider;
import static verify.P3Weave.requireOrder;

/** Exercise both real BiC head classes, including dead-field reobfuscation and the native award tail. */
final class PumpkinFinaleWeave {
    static void verify(IClassBytecodeProvider provider,IMixinTransformer tx,MixinEnvironment env,
                       String bic,boolean named)throws Exception {
        String die=named?"die":"m_6667_";
        String dead=named?"dead":"f_20890_";
        var living=provider.getClassNode("net.minecraft.world.entity.LivingEntity",false);
        if(living.fields.stream().noneMatch(f->f.name.equals(dead) && f.desc.equals("Z")))
            throw new AssertionError("Missing LivingEntity."+dead);
        var base=living.methods.stream().filter(m->m.name.equals(die)).findFirst().orElseThrow();
        boolean forge=false,returned=false,writes=false;
        for(var ins:base.instructions) {
            if(ins instanceof MethodInsnNode c && c.name.equals("onLivingDeath"))forge=true;
            if(forge && ins.getOpcode()==Opcodes.RETURN)returned=true;
            if(ins instanceof FieldInsnNode f && f.name.equals(dead) && f.getOpcode()==Opcodes.PUTFIELD) {
                if(!returned)throw new AssertionError("Dead flag set before Forge veto");
                writes=true;
            }
        }
        if(!writes)throw new AssertionError("Missing superclass death acceptance");
        for(var entity:List.of("PumpkinheadEntity","LordPumpkinheadHeadEntity")) {
            var name=bic+"entity."+entity;
            var cls=provider.getClassNode(name,false);
            var method=cls.methods.stream().filter(m->m.name.equals("m_6667_")).findFirst().orElseThrow();
            var procedure=entity.startsWith("Lord")?"LordPumpkinheadDedProcedure":"PumpkinheadKoghdaSushchnostUmiraietProcedure";
            boolean tail=false;
            for(var ins:method.instructions)if(ins instanceof MethodInsnNode c) {
                if(c.name.equals("execute") && c.owner.endsWith("/"+procedure))tail=true;
                if(named && c.name.equals("m_6667_"))c.name=die;
            }
            if(!tail)throw new AssertionError("Missing BiC award tail "+name);
            method.name=die;
            var tick=cls.methods.stream().filter(m->m.name.equals("m_6153_")).findFirst().orElseThrow();
            boolean twenty=false,killed=false,removed=false;
            for(var ins:tick.instructions) {
                if(ins instanceof IntInsnNode n && n.operand==20)twenty=true;
                if(ins instanceof FieldInsnNode f && f.name.equals("KILLED"))killed=twenty;
                if(ins instanceof MethodInsnNode c && c.name.equals("m_142687_"))removed=killed;
            }
            if(!removed || !tx.transformClass(env,name,cls))throw new AssertionError("Unverified head "+name);
            requireOrder(cls,die,"expedition$pumpkinBeginDeath",die,"expedition$pumpkinAcceptDeath","m_7639_","execute");
            requireOrder(cls,"expedition$pumpkinBeginDeath","beforeDeath","cancel");
            requireOrder(cls,"expedition$pumpkinAcceptDeath","afterDeath","cancel");
            int flags=0;
            for(var m:cls.methods)if(m==method || m.name.contains("expedition$pumpkin")) {
                new Analyzer<BasicValue>(new BasicVerifier()).analyze(cls.name,m);
                if(m!=method)for(var ins:m.instructions)
                    if(ins instanceof FieldInsnNode f && f.getOpcode()==Opcodes.GETFIELD && f.name.equals(dead))flags++;
            }
            if(flags!=2)throw new AssertionError("Wrong field mapping for "+name+" / "+dead);
        }
        System.out.println("Pumpkin finale "+(named?"named control":"SRG")+" verified both heads, cancellation and KILLED tails");
    }
}
