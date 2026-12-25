package verify;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;
import org.spongepowered.asm.service.IClassBytecodeProvider;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.transformer.IMixinTransformer;

/** Exercise actual Forge classes with Sponge. A head cancellation cannot tell invalid terrain from a valid tower. */
final class TowerRoutingWeave {
    private static final String BASE="net.minecraft.world.level.";
    static void verify(IClassBytecodeProvider provider,IMixinTransformer tx,MixinEnvironment env,boolean named) throws Exception {
        var resident=transform(provider,tx,env,"net.minecraft.world.entity.npc.Villager");
        if(!resident.interfaces.contains("dev/expedition/bridge/content/wda/FieldOffers"))
            throw new AssertionError("Missing villager observer");
        int reads=0;
        for(var m:resident.methods)if(m.name.equals("expedition$existingOffers")){
            for(var i:m.instructions){
                if(i instanceof MethodInsnNode)throw new AssertionError("Offer observation must not initialize offers");
                if(i instanceof FieldInsnNode f&&f.getOpcode()==Opcodes.GETFIELD&&f.name.equals(named?"offers":"f_35261_"))reads++;
            }
        }
        if(reads!=1)throw new AssertionError("Missing original offer field "+reads);
        int before=0,after=0,resets=0;
        for(var m:resident.methods)if(m.name.equals(named?"restock":"m_35510_")&&m.desc.equals("()V")){
            new Analyzer<BasicValue>(new BasicVerifier()).analyze(resident.name,m);
            for(var i:m.instructions)if(i instanceof MethodInsnNode call){
                if(call.name.endsWith("expedition$beforeRestock"))before++;
                if(call.owner.endsWith("/MerchantOffer")&&call.desc.equals("()V")&&before==1&&after==0)resets++;
                if(call.name.endsWith("expedition$afterRestock"))after++;
            }
        }
        if(before!=1||after!=1||resets!=1)throw new AssertionError("Missing original restock hooks "+before+"/"+resets+"/"+after);
        System.out.println("Verified "+(named?"named":"SRG")+" offer read and villager restock");
        var manager=transform(provider,tx,env,BASE+"StructureManager");
        if(!manager.interfaces.contains("dev/expedition/bridge/worldgen/StructureLevelAccess"))
            throw new AssertionError("No structure level bridge");
        int captures=0;
        for(var m:manager.methods)for(var i:m.instructions)
            if(i instanceof MethodInsnNode call && call.name.endsWith("expedition$captureLevel")) {
                if(!m.name.equals("<init>"))throw new AssertionError("Level capture outside constructor");
                captures++;
            }
        if(captures!=1)throw new AssertionError("Level capture count "+captures);
        var generator=transform(provider,tx,env,BASE+"chunk.ChunkGenerator");
        var single=transform(provider,tx,env,BASE+"levelgen.structure.pools.SinglePoolElement");
        if(!single.interfaces.contains("dev/expedition/bridge/worldgen/CareerPiece"))
            throw new AssertionError("Missing IE template capture");
        int pieces=0;
        for(var m:single.methods)if(m.name.equals("<init>"))for(var i:m.instructions)
            if(i instanceof MethodInsnNode call && call.name.contains("expedition$"))pieces++;
        if(pieces!=1)throw new AssertionError("IE key capture count "+pieces);
        farms(provider,tx,env,named,resident,single);
        var placer=transform(provider,tx,env,BASE+"levelgen.structure.pools.JigsawPlacement$Placer");
        int intercepted=0;
        for(var m:placer.methods)if(m.name.equals(named?"tryPlacingChildren":"m_227264_")){
            new Analyzer<BasicValue>(new BasicVerifier()).analyze(placer.name,m);
            for(var i:m.instructions)if(i instanceof MethodInsnNode call &&
                    call.name.endsWith(named?"expedition$shuffleNamed":"expedition$shuffleSrg"))intercepted++;
        }
        if(intercepted!=2)throw new AssertionError("Expected primary and fallback village draws, got "+intercepted);
        var target=named?"tryGenerateStructure":"m_223104_";
        int links=0,sites=0,delayed=0,consumed=0,shift=0,fit=0,passes=0,records=0;
        for(var m:generator.methods) {
            boolean hook=m.name.endsWith("expedition$routeTower");
            if(m.name.equals(target)||hook)new Analyzer<BasicValue>(new BasicVerifier()).analyze(generator.name,m);
            int head=-1,generate=-1,valid=-1,route=-1,store=-1,cancel=-1,adjust=-1;
            for(int p=0;p<m.instructions.size();p++) {
                var i=m.instructions.get(p);
                if(i.getOpcode()==Opcodes.IRETURN && route>=0 && store<0)cancel=p;
                if(!(i instanceof MethodInsnNode call))continue;
                if(call.name.endsWith("expedition$structurePass")){
                    if(!m.name.equals(named?"createStructures":"m_255037_"))throw new AssertionError("Wrong structure capture");
                    passes++;
                }
                if(m.name.endsWith("expedition$structurePass")&&call.owner.endsWith("/TowerRouting")
                        &&call.name.equals("structurePass"))records++;
                if(call.name.endsWith("expedition$siteFarm")){shift++;adjust=p;}
                if(m.name.endsWith("expedition$siteFarm")&&call.owner.endsWith("/FarmSeparation")&&call.name.equals("fit"))fit++;
                if(call.name.endsWith("expedition$routeTower")) {
                    if(!m.name.equals(target))throw new AssertionError("Wrong routing site "+m.name);
                    sites++;route=p;
                }
                if(call.owner.equals("dev/expedition/bridge/worldgen/TowerRouting") && call.name.equals("beforeWrite")) {
                    if(!hook)throw new AssertionError("Wrong policy caller");
                    links++;
                }
                if(call.owner.equals("dev/expedition/bridge/domain/NaturalGenerationRules")) {
                    if(call.name.equals("deferred") && m.name.endsWith("expedition$replaceNaturalStarts"))delayed++;
                    if(call.name.equals("consumeValidDraw") && hook) {
                        var next=call.getNext();
                        while(next!=null && !(next instanceof MethodInsnNode))next=next.getNext();
                        if(!(next instanceof MethodInsnNode box) || !box.owner.equals("java/lang/Boolean")
                                || !box.name.equals("valueOf") || next.getPrevious().getOpcode()!=Opcodes.ICONST_1)
                            throw new AssertionError("WDA draw must succeed without a retry");
                        consumed++;
                    }
                }
                if(call.name.endsWith("expedition$replaceNaturalStarts"))head=p;
                if(call.name.equals(named?"generate":"m_226596_"))generate=p;
                if(call.name.equals(named?"isValid":"m_73603_"))valid=p;
                if(call.name.equals(named?"setStartForStructure":"m_220516_"))store=p;
            }
            if(m.name.equals(target) && !(0<=head && head<generate && generate<adjust && adjust<valid && valid<route && route<cancel && cancel<store))
                throw new AssertionError("Missing cancellable hook after validity and before storing start");
        }
        if(passes!=1||records!=1)throw new AssertionError("Missing structure pass evidence");
        if(shift!=1||fit!=1)throw new AssertionError("C1 relocation not anchored to generated start");
        System.out.println("Verified "+(named?"named":"SRG")+" C1 relocation between generation and validation");
        if(delayed!=1 || consumed!=1)throw new AssertionError("WDA routing order or valid draw changed");
        if(sites!=1 || links!=1)throw new AssertionError("Unexpected tower injection counts "+sites+"/"+links);
        System.out.println("Verified "+(named?"named":"SRG")+" level capture, original WDA/DD filter and valid tower interception before write");
    }

    private static void farms(IClassBytecodeProvider provider,IMixinTransformer tx,MixinEnvironment env,
                              boolean named,ClassNode resident,ClassNode single)throws Exception{
        int hooks=0,xp=0,trades=0,callbacks=0;
        String reward=named?"rewardTradeXp":"m_8058_";
        var base=provider.getClassNode("net.minecraft.world.entity.npc.AbstractVillager",false);
        for(var m:base.methods){
            boolean increased=false;
            for(var i:m.instructions)if(i instanceof MethodInsnNode call){
                if(call.name.equals(named?"increaseUses":"m_45374_"))increased=true;
                if(call.name.equals(reward)&&increased)xp++;
            }
        }
        for(var m:resident.methods)if(m.name.equals(reward))for(var i:m.instructions)
            if(i instanceof MethodInsnNode c&&c.name.endsWith("expedition$onTrade"))trades++;
        for(var m:single.methods)if(m.name.equals(named?"getSettings":"m_207169_"))for(var i:m.instructions)
            if(i instanceof MethodInsnNode c&&c.name.endsWith("expedition$farmSettings"))hooks++;
        var template=provider.getClassNode(BASE+"levelgen.structure.templatesystem.StructureTemplate",false);
        for(var m:template.methods)if(m.name.equals("processEntityInfos"))for(var i:m.instructions)
            if(i instanceof MethodInsnNode c&&c.name.equals("processEntity"))callbacks++;
        if(hooks!=1||xp!=1||trades!=1||callbacks!=1)
            throw new AssertionError("Farm settings, use, trade and processor: "+hooks+"/"+xp+"/"+trades+"/"+callbacks);
        var worker=transform(provider,tx,env,"net.minecraft.world.entity.ai.behavior.HarvestFarmland");
        int before=0,after=0,exits=0,reads=0,actions=0;
        for(var m:worker.methods){
            if(m.name.endsWith("expedition$workStart"))for(var i:m.instructions)
                if(i instanceof FieldInsnNode f&&f.getOpcode()==Opcodes.GETFIELD&&f.name.equals(named?"aboveFarmlandPos":"f_23159_"))reads++;
            if(!m.name.equals(named?"tick":"m_6725_")||!m.desc.contains("npc/Villager;"))continue;
            new Analyzer<BasicValue>(new BasicVerifier()).analyze(worker.name,m);
            for(var i:m.instructions){
                if(i.getOpcode()==Opcodes.RETURN)exits++;
                if(i instanceof MethodInsnNode c){
                    if(c.name.endsWith("expedition$workStart"))before++;
                    if(c.name.endsWith("expedition$workEnd"))after++;
                    if(c.owner.endsWith("/ServerLevel")&&c.desc.endsWith(")Z")&&before==1)actions++;
                }
            }
        }
        if(before!=1||after!=exits||exits<1||reads<1||actions!=3)throw new AssertionError(
            "Harvest observation: "+before+"/"+after+"/"+exits+"/"+reads+"/"+actions);
        System.out.println("Verified "+(named?"named":"SRG")+" C1 placement, trade and field work");
    }

    private static ClassNode transform(IClassBytecodeProvider provider,IMixinTransformer tx,MixinEnvironment env,String name)
            throws Exception {
        var type=provider.getClassNode(name,false);
        if(!tx.transformClass(env,name,type))throw new AssertionError("Missing mixin "+name);
        return type;
    }
}
