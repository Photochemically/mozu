package verify;

import java.util.*;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.transformer.IMixinTransformer;
import org.spongepowered.asm.service.IClassBytecodeProvider;
import static verify.P3Weave.requireOrder;

/** Inspect the very same transformed hit and tick methods as the phase, movement and follower tests. */
final class PumpkinPropertyWeave {
    private static final String ENTITY="net/minecraft/world/entity/";
    private static final String WORLD="net/minecraft/world/level/LevelAccessor";
    private static final String DECAY="FelSoilDestructibleObnovlieniieTikaProcedure";
    private static final Map<String,Integer> BOATS=Map.of(
            "SerPumpkinheadPi",2,"LordPumpkinheadPriRanieniiSushchnosti",2,
            "LordPumpkinheadhit",2,"LordPumpkinheadHeadhit",3,
            "LordTheHeadlessPriRanieniiSushchnosti",0,"LordsFelsteedPriRanieniiSushchnosti",0);
    private static final Set<String> TEMP=Set.of("FelsteedPar","PumpkinheadPriObnovlieniiTaktaSushchnosti",
            "SerPumpkinheadG","WithoutHorseP");
    private static final String BOMB="PumpkinBombPriObnovlieniiTikaSushchnosti";
    private static final Set<String> PERMANENT=Set.of("HeadlesP","LordPumpkinheadHeadPriObnovlieniiTikaSushchnosti",
            "LordPumpkinheadPriObnovlieniiTikaSushchnosti","LordPumpkinheadTic",BOMB);

    static void prepare(MethodNode method,boolean named) {
        if(!named)return;
        for(var ins:method.instructions)if(ins instanceof MethodInsnNode c) {
            if(c.owner.equals(WORLD) && c.name.equals("m_7731_"))c.name="setBlock";
            if(c.owner.equals(ENTITY+"LivingEntity") && c.name.equals("m_7292_"))c.name="addEffect";
        }
    }

    private static MethodNode method(ClassNode cls,String name) {
        return cls.methods.stream().filter(m->m.name.equals(name)).findFirst().orElseThrow();
    }

    private static void expect(boolean ok,String details) {
        if(!ok)throw new AssertionError("Pumpkin protection: "+details);
    }

    static void verify(IClassBytecodeProvider provider,IMixinTransformer tx,MixinEnvironment env,
                       String bic,boolean named,Map<String,ClassNode> transformed)throws Exception {
        String suffix=named?"Dev":"",add=named?"addEffect":"m_7292_",discard=named?"discard":"m_146870_";
        String boat="expedition$pumpkinBoat"+suffix,curse="expedition$pumpkinCurse"+suffix;
        String soil="expedition$pumpkinSoil"+suffix;
        for(var entry:BOATS.entrySet()) {
            String proc=entry.getKey();
            var cls=transformed.get(bic+"procedures."+proc+"Procedure");
            boolean lord=proc.startsWith("Lord");
            requireOrder(cls,"execute","m_20159_","m_8127_","m_6443_",boat);
            requireOrder(cls,boat,"discardBoat");
            if(lord) {
                requireOrder(cls,"execute",boat,"m_6443_",curse);
                requireOrder(cls,curse,"curse");
            }
            int arms=0,drops=0,effects=0,curses=0;
            boolean normal=false,chest=false,curseField=false;
            for(var i:method(cls,"execute").instructions) {
                if(i instanceof TypeInsnNode t && t.getOpcode()==Opcodes.INSTANCEOF) {
                    normal|=t.desc.equals(ENTITY+"vehicle/Boat");
                    chest|=t.desc.equals(ENTITY+"vehicle/ChestBoat");
                }
                if(i instanceof FieldInsnNode f && f.name.equals("CURSEOFTHE_BOAT"))curseField=true;
                if(!(i instanceof MethodInsnNode c))continue;
                if(c.name.equals("m_8127_")) {
                    expect(c.getPrevious() instanceof VarInsnNode v && v.getOpcode()==Opcodes.ALOAD && v.var==7,
                            proc+" dismount must be on the attacker");
                    arms++;
                }
                expect(!c.name.equals(discard) && !c.name.equals("m_146870_"),proc+" raw discard");
                if(c.name.endsWith(boat)) {
                    expect(normal && chest && c.owner.equals(cls.name),proc+" boat types");
                    drops++;
                }
                if(c.name.endsWith(curse)) {
                    expect(curseField && c.owner.equals(cls.name),proc+" unrelated effect intercepted");
                    curses++;
                }
                if(c.name.equals(add)) {
                    expect(!curseField,proc+" raw curse");
                    effects++;
                }
            }
            expect(arms==1 && drops==1 && curses==(lord?1:0) && effects==entry.getValue(),proc+" hit counts");
        }

        for(var group:List.of(TEMP,PERMANENT))for(String proc:group) {
            var cls=transformed.get(bic+"procedures."+proc+"Procedure");
            String field=group==TEMP?"FEL_SOIL_DESTRUCTIBLE":"FEL_SOIL";
            int writes=0,fields=0;
            for(var i:method(cls,"execute").instructions) {
                if(i instanceof FieldInsnNode f && f.name.equals(field))fields++;
                if(!(i instanceof MethodInsnNode c))continue;
                expect(!c.name.equals("m_7731_") && !c.name.equals("setBlock"),proc+" raw write");
                if(c.name.endsWith(soil)) {
                    expect(fields==1 && c.owner.equals(cls.name) && c.getNext().getOpcode()==Opcodes.POP,
                            proc+" must not branch on write result");
                    writes++;
                }
            }
            expect(writes==1,proc+" protected writes");
            requireOrder(cls,soil,"soil");
            if(proc.equals(BOMB))requireOrder(cls,"execute",discard,"m_6443_","expedition$pumpkinBombFlame"+suffix,soil);
        }

        String name=bic+"block.FelSoilDestructibleBlock";
        var block=provider.getClassNode(name,false);
        var tick=method(block,"m_213897_");
        if(named)tick.name="tick";
        expect(tx.transformClass(env,name,block),"no decay transformation");
        for(var m:block.methods)if(m.name.equals(tick.name) || m.name.contains("expedition$"))
            new Analyzer<BasicValue>(new BasicVerifier()).analyze(block.name,m);
        requireOrder(block,tick.name,"expedition$pumpkinDecay","isCancelled","execute","m_186460_");
        requireOrder(block,"expedition$pumpkinDecay","stopDecay","cancel");
        var decay=provider.getClassNode(bic+"procedures."+DECAY,false);
        requireOrder(decay,"execute","m_7702_","m_8055_","m_128347_","m_46961_");
        expect(Arrays.stream(method(block,tick.name).instructions.toArray()).anyMatch(i->i instanceof MethodInsnNode c
                && c.owner.equals(decay.name) && c.name.equals("execute")),"decay callback changed");
        // These three unrelated BiC mobs have nearly identical passenger tails.
        for(String other:List.of("Krampus","LifestealerTrueForm","NightmareStalker")) {
            String proc=bic+"procedures."+other+"PriRanieniiSushchnostiProcedure";
            var cls=provider.getClassNode(proc,false);
            tx.transformClass(env,proc,cls);
            requireOrder(cls,"execute","m_8127_","m_146870_","m_7292_");
            expect(cls.methods.stream().noneMatch(m->m.name.contains("expedition$pumpkin")),proc);
        }
        System.out.println("Pumpkin property "+(named?"named control":"SRG")
                +" verified 6 boat guards, 5 curses, 9 soil writes, 1 decay guard, 3 controls");
    }
}
