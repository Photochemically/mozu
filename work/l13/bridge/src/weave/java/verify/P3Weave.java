package verify;
import java.io.*;
import java.net.URL;
import java.util.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;
import org.spongepowered.asm.launch.MixinBootstrap;
import org.spongepowered.asm.launch.platform.container.*;
import org.spongepowered.asm.service.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.transformer.*;

/** Launches only Sponge's transformer on class nodes. No Minecraft server or game bootstrap. */
@SuppressWarnings({"unchecked","deprecation"})
public class P3Weave extends MixinServiceAbstract implements IClassBytecodeProvider,IClassProvider {
    public static class Store implements IGlobalPropertyService {
        private record Key(String id) implements IPropertyKey{}
        private static final Map<IPropertyKey,Object> values=new HashMap<>();
        public IPropertyKey resolveKey(String s){return new Key(s);}
        public <T>T getProperty(IPropertyKey k){return (T)values.get(k);}
        public void setProperty(IPropertyKey k,Object v){values.put(k,v);}
        public <T>T getProperty(IPropertyKey k,T d){return (T)values.getOrDefault(k,d);}
        public String getPropertyString(IPropertyKey k,String d){return (String)values.getOrDefault(k,d);}
    }
    public String getName(){return "OfflineASM";}
    protected org.spongepowered.asm.logging.ILogger createLogger(String n){return new org.spongepowered.asm.logging.LoggerAdapterConsole(n);}
    public boolean isValid(){return true;}
    public IClassProvider getClassProvider(){return this;}
    public IClassBytecodeProvider getBytecodeProvider(){return this;}
    public ITransformerProvider getTransformerProvider(){return null;}
    public IClassTracker getClassTracker(){return null;}
    public IMixinAuditTrail getAuditTrail(){return null;}
    public Collection<String> getPlatformAgents(){return List.of();}
    public IContainerHandle getPrimaryContainer(){return new ContainerHandleVirtual("OfflineASM");}
    public InputStream getResourceAsStream(String n){return getClass().getClassLoader().getResourceAsStream(n);}
    public URL[] getClassPath(){return new URL[0];}
    public Class<?> findClass(String n)throws ClassNotFoundException{return findClass(n,false);}
    public Class<?> findClass(String n,boolean init)throws ClassNotFoundException{return Class.forName(n,init,getClass().getClassLoader());}
    public Class<?> findAgentClass(String n,boolean init)throws ClassNotFoundException{return findClass(n,init);}
    public ClassNode getClassNode(String n)throws ClassNotFoundException,IOException{return getClassNode(n,false);}
    public ClassNode getClassNode(String n,boolean transformer)throws ClassNotFoundException,IOException{
        try(var in=getResourceAsStream(n.replace('.','/')+".class")){
            if(in==null)throw new ClassNotFoundException(n);
            ClassNode c=new ClassNode();
            new ClassReader(in).accept(c,ClassReader.EXPAND_FRAMES);
            return c;
        }
    }
    public static void main(String[] args)throws Exception{
        MixinBootstrap.init();
        // The bootstrapper may pick either weave harness as the MixinService; both expose the
        // same bytecode-provider surface. getInternal stays protected on the abstract base, so
        // the transformer factory is fetched through the declared method once.
        var svc=MixinService.getService();
        var provider=(IClassBytecodeProvider)svc;
        var transition=MixinEnvironment.class.getDeclaredMethod("gotoPhase",MixinEnvironment.Phase.class);
        transition.setAccessible(true);
        transition.invoke(null,MixinEnvironment.Phase.DEFAULT);
        var env=MixinEnvironment.getCurrentEnvironment();
        boolean jei=args.length==1 && args[0].startsWith("jei-");
        boolean rifts=args.length==1&&args[0].startsWith("rift-");
        env.setSide((rifts&&args[0].equals("rift-client")) || jei && !args[0].equals("jei-server") ? MixinEnvironment.Side.CLIENT : MixinEnvironment.Side.SERVER);
        var getInternal=MixinServiceAbstract.class.getDeclaredMethod("getInternal",Class.class);
        getInternal.setAccessible(true);
        var tx=((IMixinTransformerFactory)getInternal.invoke(svc,IMixinTransformerFactory.class)).createTransformer();
        Mixins.addConfiguration("expedition_bridge.mixins.json");
        if(args.length==1 && ("routing-named".equals(args[0]) || "routing-srg".equals(args[0]))) {
            TowerRoutingWeave.verify(provider,tx,env,args[0].equals("routing-named"));
            return;
        }
        if(args.length==1&&"city-srg".equals(args[0])) {
            SkylineWeave.verify(provider,tx,env);
            return;
        }
        if(rifts){
            RiftWeave.verify(provider,tx,env,args[0].equals("rift-client"));
            return;
        }
        if(jei){
            JeiWeave.verify(provider,tx,env,args[0]);
            return;
        }
        if(args.length==1 && (args[0].equals("tech-srg") || args[0].equals("tech-named"))) {
            TechSupplyWeave.verify(provider,tx,env,args[0].equals("tech-named"));
            return;
        }
        if(args.length==1 && (args[0].equals("cages-srg") || args[0].equals("cages-named"))) {
            CageWeave.verify(provider,tx,env,args[0].equals("cages-named"));
            return;
        }
        String bic="net.mcreator.borninchaosv.";
        String mm="fuzs.mutantmonsters.world.entity.mutant.";
        var checks=new LinkedHashMap<String,Map<String,String>>();
        checks.put(bic+"procedures.FirelightDeathTimeIsReachedProcedure",Map.of("execute","deathFire"));
        checks.put(mm+"MutantCreeper",Map.of("m_6667_","remember","m_6153_","terminal"));
        checks.put("fuzs.mutantmonsters.world.entity.CreeperMinionEgg",Map.of("<init>","reward","hatch","hatch"));
        checks.put("net.minecraft.world.entity.LightningBolt",Map.of(
                "m_8119_","blockCopper","m_20870_","blockFire","m_147161_","blockRod"));
        checks.put(mm+"MutantCreeper$SpawnMinionsGoal",Map.of("<init>","owner","m_8056_","admit"));
        checks.put(mm+"MutantCreeper$ChargeAttackGoal",Map.of("<init>","owner","m_8041_","keepLightning"));
        boolean named=args.length==1 && "named-lightning".equals(args[0]);
        if(named) {
            checks.clear();
            checks.put(bic+"procedures.FirelightDeathTimeIsReachedProcedure",Map.of("execute","deathFireDev"));
            checks.put("net.minecraft.world.entity.LightningBolt",Map.of(
                    "tick","blockCopperDev","spawnFire","blockFire","powerLightningRod","blockRod"));
        } else {
            checks.put(bic+"block.InfernalEvilPumpkinSBlock",Map.of("onDestroyedByPlayer","pumpkinBreak"));
            checks.put(bic+"procedures.TransmutingElixirPriShchielchkiePKMPoBlokuProcedure",Map.of("execute","pumpkinElixir"));
            provider.getClassNode("software.bernie.geckolib.animatable.GeoEntity");
            for(String variant:List.of("FirelightEntity","FirelightNotDespawnEntity")) {
                var entity=provider.getClassNode(bic+"entity."+variant);
                var tick=entity.methods.stream().filter(h->h.name.equals("m_6153_")).findFirst().orElseThrow();
                if(Arrays.stream(tick.instructions.toArray()).noneMatch(i->i instanceof MethodInsnNode c
                        && c.owner.endsWith("/FirelightDeathTimeIsReachedProcedure") && c.name.equals("execute")))
                    throw new AssertionError("Missing native death procedure on "+variant);
            }
            var explosion=provider.getClassNode("fuzs.mutantmonsters.world.level.MutatedExplosion");
            requireOrder(explosion,"m_46061_","m_46081_","onExplosionDetonate");
        }
        verifyChillingImpact(provider,tx,env,bic,named);
        var isolation=verifyIsolation(provider,tx,env,bic,named);
        PumpkinPropertyWeave.verify(provider,tx,env,bic,named,isolation);
        PumpkinHazardWeave.verify(provider,tx,env,bic,named,isolation);
        PumpkinFinaleWeave.verify(provider,tx,env,bic,named);
        verifyPumpkins(isolation,bic,named);
        verifyFollowers(provider,tx,env,bic,named,isolation);
        int total=0;
        checks.put(bic+"procedures.StimulatingsurgePriNalozhieniiEffiektaProcedure",Map.of("execute","caravanSurge"));
        checks.put(bic+"item.TransmutingElixirItem",Map.of(named?"useOn":"m_6225_","pumpkinItem"));
        for(var item:checks.entrySet()){
            var cls=provider.getClassNode(item.getKey(),false);
            if(named && item.getKey().endsWith(".TransmutingElixirItem"))
                for(var m:cls.methods)if(m.name.equals("m_6225_"))m.name="useOn";
            // Rename just the target on a fresh copy of the pinned mod class for the named control.
            if(named && item.getKey().endsWith(".FirelightDeathTimeIsReachedProcedure")) {
                int writes=0;
                for(var m:cls.methods)if(m.name.equals("execute"))for(var i:m.instructions)
                    if(i instanceof MethodInsnNode call && call.owner.equals("net/minecraft/world/level/LevelAccessor")
                            && call.name.equals("m_7731_")) {
                        call.name="setBlock";
                        writes++;
                    }
                if(writes!=1)throw new AssertionError("Unexpected BiC death fire writes: "+writes);
            }
            if(!tx.transformClass(env,item.getKey(),cls))throw new AssertionError("No transformation "+item.getKey());
            var pending=new HashSet<String>();
            item.getValue().forEach((method,hook)->pending.add(method+"#"+hook));
            if(item.getKey().endsWith(".CreeperMinionEgg"))pending.add("hatch#retry");
            int expected=pending.size();
            for(MethodNode m:cls.methods){
                if(m.name.contains("expedition$") || item.getValue().containsKey(m.name))
                    new Analyzer<BasicValue>(new BasicVerifier()).analyze(cls.name,m);
                if(!item.getValue().containsKey(m.name))continue;
                for(var i:m.instructions){
                    if(!(i instanceof MethodInsnNode call) || !call.name.contains("expedition$"))continue;
                    String hook=call.name.substring(call.name.lastIndexOf("expedition$")+"expedition$".length());
                    if(!pending.remove(m.name+"#"+hook) || !call.owner.equals(cls.name))
                        throw new AssertionError("Unexpected hook in "+item.getKey()+"."+m.name+" "+call.name);
                    if(cls.methods.stream().noneMatch(h->h.name.equals(call.name) && h.desc.equals(call.desc)))
                        throw new AssertionError("Missing handler "+call.name);
                    total++;
                }
            }
            if(item.getKey().endsWith(".LightningBolt")) {
                var copper=named?"clearCopperOnLightningStrike":"m_147150_";
                var hook=named?"expedition$blockCopperDev":"expedition$blockCopper";
                requireOrder(cls,named?"tick":"m_8119_",hook,named?"thunderHit":"m_8038_");
                requireOrder(cls,hook,"expedition$managed",copper);
                if(cls.methods.stream().noneMatch(h->h.name.equals(copper)))
                    throw new AssertionError("Unresolved lightning shadow "+copper);
                requireOrder(cls,"expedition$blockFire","expedition$managed","cancel");
                requireOrder(cls,"expedition$blockRod","expedition$managed","cancel");
            } else if(item.getKey().endsWith(".StimulatingsurgePriNalozhieniiEffiektaProcedure")) {
                requireOrder(cls,"execute","expedition$caravanSurge","m_7292_");
                requireOrder(cls,"expedition$caravanSurge","intercept","cancel");
            } else if(item.getKey().endsWith(".TransmutingElixirItem")) {
                requireOrder(cls,named?"useOn":"m_6225_","expedition$pumpkinItem","execute");
                requireOrder(cls,"expedition$pumpkinItem","useElixir","setReturnValue");
            } else if(item.getKey().endsWith(".InfernalEvilPumpkinSBlock")) {
                requireOrder(cls,"onDestroyedByPlayer","expedition$pumpkinBreak","onDestroyedByPlayer","execute");
                requireOrder(cls,"expedition$pumpkinBreak","managed","fire","setReturnValue");
                boolean parent=cls.methods.stream().filter(m->m.name.contains("lambda$"))
                        .anyMatch(m->Arrays.stream(m.instructions.toArray()).anyMatch(i->i instanceof MethodInsnNode call
                                && call.getOpcode()==org.objectweb.asm.Opcodes.INVOKESPECIAL
                                && call.owner.equals("net/minecraft/world/level/block/Block") && call.name.equals("onDestroyedByPlayer")));
                if(!parent)throw new AssertionError("Missing non-recursive pumpkin removal callback");
            } else if(item.getKey().endsWith(".TransmutingElixirPriShchielchkiePKMPoBlokuProcedure")) {
                requireOrder(cls,"execute","expedition$pumpkinElixir","m_41774_","m_7731_","m_262496_");
                requireOrder(cls,"expedition$pumpkinElixir","managed","cancel","elixir");
            } else if(item.getKey().endsWith(".MutantCreeper")) {
                requireOrder(cls,"m_8038_","setCharged");
                requireOrder(cls,"m_6153_","create","m_6667_","expedition$terminal","m_146870_");
            } else if(item.getKey().endsWith(".CreeperMinionEgg")) {
                requireOrder(cls,"hatch","onAnimalTame","m_21828_","expedition$hatch","expedition$retry","m_146870_");
            } else if(item.getKey().endsWith("$SpawnMinionsGoal")) {
                requireOrder(cls,"m_8056_","m_21816_","expedition$admit");
            } else if(item.getKey().endsWith("$ChargeAttackGoal")) {
                requireOrder(cls,"m_8056_","isCharged");
                requireOrder(cls,"m_8041_","m_45527_","expedition$keepLightning");
            } else if(item.getKey().endsWith(".FirelightDeathTimeIsReachedProcedure")) {
                var hook=named?"expedition$deathFireDev":"expedition$deathFire";
                requireOrder(cls,"execute","m_8767_","m_60815_",hook);
                requireOrder(cls,hook,"firelightWrite");
                for(var m:cls.methods)if(m.name.equals("execute"))for(var i:m.instructions)
                    if(i instanceof MethodInsnNode call && (call.name.equals("m_7731_") || call.name.equals("setBlock")))
                        throw new AssertionError("Unredirected fire write "+call.name);
            }
            if(!pending.isEmpty())throw new AssertionError("Missing hooks "+item.getKey()+" "+pending);
            System.out.println("WOVEN "+item.getKey()+" calls="+expected);
        }
        System.out.println((named?"P3 named lightning + firelight verified ":"P3 verified ")+checks.size()+" targets, "+total+" calls");
    }

    private record Path(String procedure,int moves,int probes,String... entities) {
        boolean hit(){return moves==4 || procedure.equals("LordTheHeadlessPriRanieniiSushchnosti")
                || procedure.equals("LordsFelsteedPriRanieniiSushchnosti");}
        boolean regen(){return procedure.startsWith("MrsPumpkin");}
    }
    private static final List<Path> PATHS=List.of(
            new Path("SerPumpkinheadPi",4,7,"SirPumpkinhead"),
            new Path("SerPumpkinheadG",2,0,"SirPumpkinhead"),
            new Path("SerPumpkinheadWTel",4,14,"SirPumpkinheadWithoutHorse"),
            new Path("WithoutHorseP",2,0,"SirPumpkinheadWithoutHorse"),
            new Path("HeadlesP",2,0,"LordTheHeadless","SirTheHeadless"),
            new Path("PumpkinheadTel",4,3,"Pumpkinhead"),
            new Path("PumpkinheadPriObnovlieniiTaktaSushchnosti",2,0,"Pumpkinhead"),
            new Path("FelsteedPar",2,0,"LordsFelsteed","Felsteed"),
            new Path("LordPumpkinheadPriRanieniiSushchnosti",4,13,"LordPumpkinhead"),
            new Path("LordPumpkinheadPriObnovlieniiTikaSushchnosti",2,0,"LordPumpkinhead"),
            new Path("LordPumpkinheadhit",4,11,"LordPumpkinheadWithoutaHorse"),
            new Path("LordPumpkinheadTic",2,0,"LordPumpkinheadWithoutaHorse"),
            new Path("LordPumpkinheadHeadhit",4,9,"LordPumpkinheadHead"),
            new Path("LordPumpkinheadHeadPriObnovlieniiTikaSushchnosti",1,0,"LordPumpkinheadHead"),
            new Path("LordTheHeadlessPriRanieniiSushchnosti",0,0,"LordTheHeadless"),
            new Path("LordsFelsteedPriRanieniiSushchnosti",0,0,"LordsFelsteed"),
            new Path("PumpkinBombPriObnovlieniiTikaSushchnosti",0,0,"PumpkinBomb"),
            new Path("MrsPumpkinPriObnovlieniiTikaSushchnosti",0,0,"MrsPumpkin"));
    private static final String EXEC="(Lnet/minecraft/world/level/LevelAccessor;DDDLnet/minecraft/world/entity/Entity;)V";

    /** Transform each shared split/hit node once. The existing split and summon audits inspect that same output. */
    private static Map<String,ClassNode> verifyIsolation(IClassBytecodeProvider provider,IMixinTransformer tx,
            MixinEnvironment env,String bic,boolean named)throws Exception {
        var result=new HashMap<String,ClassNode>();
        int movement=0,probes=0,regen=0,links=0;
        for(var path:PATHS) {
            String name=bic+"procedures."+path.procedure+"Procedure";
            ClassNode cls=provider.getClassNode(name,false);
            for(var entity:path.entities) {
                var parent=provider.getClassNode(bic+"entity."+entity+"Entity",false);
                var tick=parent.methods.stream().filter(m->m.name.equals(path.hit()?"m_6469_":"m_6075_")).findFirst().orElseThrow();
                int linked=0;
                for(var ins:tick.instructions)if(ins instanceof MethodInsnNode c && c.owner.equals(cls.name)
                        && c.name.equals("execute") && c.desc.equals(EXEC)) {
                    if(!(c.getPrevious() instanceof VarInsnNode load) || load.getOpcode()!=Opcodes.ALOAD || load.var!=0)
                        throw new AssertionError("Unexpected caller entity "+entity);
                    linked++;
                }
                if(linked!=1)throw new AssertionError("Missing pumpkin callback "+entity+" "+name);
                links++;
            }
            if(path.regen())requireOrder(cls,"execute","m_82400_","m_6443_","m_7292_","m_8767_","m_8767_");
            var execute=cls.methods.stream().filter(m->m.name.equals("execute") && m.desc.equals(EXEC)).findFirst().orElseThrow();
            if(path.moves!=4 && path.moves!=0 && Arrays.stream(execute.instructions.toArray())
                    .anyMatch(i->i instanceof MethodInsnNode c && c.name.equals("m_146870_")))
                requireOrder(cls,"execute","m_21223_","m_146870_","m_262496_","m_262496_");
            if(!path.regen())PumpkinPropertyWeave.prepare(execute,named);
            if(!path.regen())PumpkinHazardWeave.prepare(execute,named);
            int moves=0,reads=0,heals=0;
            for(var ins:execute.instructions)if(ins instanceof MethodInsnNode c) {
                if(c.name.equals("m_6021_")) {moves++;if(named)c.name="teleportTo";}
                if(path.probes>0 && c.name.equals("m_8055_")) {reads++;if(named)c.name="getBlockState";}
                if(path.regen() && c.name.equals("m_7292_")) {heals++;if(named)c.name="addEffect";}
                if(c.name.equals("m_262496_")) {
                    if(!(c.getPrevious() instanceof FieldInsnNode f) || !f.name.equals("MOB_SUMMONED"))
                        throw new AssertionError("Unexpected summon reason "+name);
                    if(named)c.name="spawn";
                }
                if(named && c.name.equals("m_146870_"))c.name="discard";
            }
            if(moves!=path.moves || reads!=path.probes || heals!=(path.regen()?1:0)
                    || !tx.transformClass(env,name,cls) || result.put(name,cls)!=null)
                throw new AssertionError("Unexpected pumpkin isolation targets "+name);
            String suffix=named?"Dev":"";
            int leftMoves=moves,leftReads=reads,leftHeals=heals;
            for(var m:cls.methods) {
                if(m.name.contains("expedition$") || m.name.equals("execute"))
                    new Analyzer<BasicValue>(new BasicVerifier()).analyze(cls.name,m);
                if(!m.name.equals("execute"))continue;
                for(var i:m.instructions)if(i instanceof MethodInsnNode c) {
                    if(c.name.equals("m_6021_") || c.name.equals("teleportTo")
                            || reads>0 && (c.name.equals("m_8055_") || c.name.equals("getBlockState"))
                            || heals>0 && (c.name.equals("m_7292_") || c.name.equals("addEffect")))
                        throw new AssertionError("Unredirected instruction "+name+" "+c.name);
                    if(c.name.endsWith("expedition$pumpkinMove"+suffix))leftMoves--;
                    else if(c.name.endsWith("expedition$pumpkinProbe"+suffix))leftReads--;
                    else if(c.name.endsWith("expedition$pumpkinRegen"+suffix))leftHeals--;
                    else continue;
                    if(!c.owner.equals(cls.name) || cls.methods.stream().noneMatch(h->h.name.equals(c.name) && h.desc.equals(c.desc)))
                        throw new AssertionError("Missing isolation handler "+name);
                }
            }
            if(leftMoves!=0 || leftReads!=0 || leftHeals!=0)throw new AssertionError("Incomplete isolation "+name);
            if(moves>0)requireOrder(cls,"expedition$pumpkinMove"+suffix,"move");
            if(reads>0)requireOrder(cls,"expedition$pumpkinProbe"+suffix,"probe");
            if(heals>0) {
                requireOrder(cls,"expedition$pumpkinRegen"+suffix,"regenerate");
                requireOrder(cls,"execute","m_6443_","expedition$pumpkinRegen"+suffix,"m_8767_","m_8767_");
            }
            movement+=moves;probes+=reads;regen+=heals;
        }
        System.out.println("Pumpkin isolation "+(named?"named control":"SRG")+" verified "+links+" callbacks, "
                +result.size()+" targets, "+movement+" moves, "+probes+" probes, "+regen+" regeneration");
        return result;
    }

    private static void verifyPumpkins(Map<String,ClassNode> isolation,String bic,boolean named)throws Exception {
        String discard=named?"discard":"m_146870_",spawn=named?"spawn":"m_262496_";
        String child=named?"expedition$splitChildDev":"expedition$splitChild";
        for(String procedure:List.of("SerPumpkinheadG","WithoutHorseP",
                "LordPumpkinheadPriObnovlieniiTikaSushchnosti","LordPumpkinheadTic")) {
            String name=bic+"procedures."+procedure+"Procedure";
            var cls=Objects.requireNonNull(isolation.get(name),name);
            requireOrder(cls,"execute","m_21223_","expedition$prepareSplit",discard,child,child);
            requireOrder(cls,"expedition$prepareSplit","allowDiscard","cancel");
            requireOrder(cls,child,"nativeResult");
            int gates=0,children=0;
            for(var m:cls.methods) {
                if(m.name.contains("expedition$") || m.name.equals("execute"))
                    new Analyzer<BasicValue>(new BasicVerifier()).analyze(cls.name,m);
                if(!m.name.equals("execute"))continue;
                for(var i:m.instructions)if(i instanceof MethodInsnNode c) {
                    if(c.name.equals(spawn))throw new AssertionError("Unmanaged pumpkin spawn "+name);
                    if(!c.name.contains("expedition$"))continue;
                    if(!c.owner.equals(cls.name) || cls.methods.stream().noneMatch(h->h.name.equals(c.name) && h.desc.equals(c.desc)))
                        throw new AssertionError("Missing handler "+c.name);
                    if(c.name.endsWith("expedition$prepareSplit"))gates++;
                    else if(c.name.endsWith(child))children++;
                    else if(!c.name.contains("expedition$pumpkinMove") && !c.name.contains("expedition$pumpkinSoil")
                            && !c.name.endsWith("expedition$pumpkinBolt"+(named?"Dev":""))
                            && !c.name.endsWith("expedition$pumpkinWeather"+(named?"Dev":"")))
                        throw new AssertionError("Unexpected hook "+c.name);
                }
            }
            if(gates!=1 || children!=2)throw new AssertionError("Incomplete pumpkin hooks "+name);
        }
        System.out.println("Pumpkin splits "+(named?"named control":"SRG")+" verified 4 targets, 12 calls");
    }

    private static void verifyFollowers(IClassBytecodeProvider provider,IMixinTransformer tx,MixinEnvironment env,
                                        String bic,boolean named,Map<String,ClassNode> isolation)throws Exception {
        record Source(String entity,String procedure,int count) {}
        var sources=List.of(new Source("SirPumpkinhead","SerPumpkinheadPi",2),
                new Source("SirPumpkinheadWithoutHorse","SerPumpkinheadWTel",1),
                new Source("LordPumpkinhead","LordPumpkinheadPriRanieniiSushchnosti",7),
                new Source("LordPumpkinheadWithoutaHorse","LordPumpkinheadhit",5),
                new Source("LordPumpkinheadHead","LordPumpkinheadHeadhit",1),
                new Source("PumpkinBruiser","PumpkinBruiserDeathTimeIsReached",1));
        int total=0;
        String handler=named?"expedition$summonFollowerDev":"expedition$summonFollower";
        for(var source:sources) {
            String name=bic+"procedures."+source.procedure()+"Procedure";
            var caller=provider.getClassNode(bic+"entity."+source.entity()+"Entity",false);
            boolean death=source.entity().equals("PumpkinBruiser");
            var cb=caller.methods.stream().filter(m->m.name.equals(death?"m_6153_":"m_6469_")).findFirst().orElseThrow();
            boolean killed=false,removed=false,called=false;
            for(var ins:cb.instructions) {
                if(ins instanceof FieldInsnNode f && f.name.equals("KILLED"))killed=true;
                if(ins instanceof MethodInsnNode c) {
                    if(c.name.equals("m_142687_"))removed=killed;
                    if(c.owner.equals(name.replace('.','/')) && c.name.equals("execute")) {
                        if(!(c.getPrevious() instanceof VarInsnNode load) || load.getOpcode()!=Opcodes.ALOAD || load.var!=0)
                            throw new AssertionError("Summon source must be the actual caller "+name);
                        if(death && !removed)throw new AssertionError("Bruiser removal order changed");
                        called=true;
                    }
                }
            }
            if(!called)throw new AssertionError("Missing parent procedure "+name);
            var cls=provider.getClassNode(name,false);
            var method=cls.methods.stream().filter(m->m.name.equals("execute")).findFirst().orElseThrow();
            int nativeCalls=0;
            for(var ins:method.instructions)if(ins instanceof MethodInsnNode c && c.name.equals("m_262496_")) {
                if(!(c.getPrevious() instanceof FieldInsnNode f) || !f.name.equals("MOB_SUMMONED"))
                    throw new AssertionError("Unexpected summon reason "+name);
                nativeCalls++;
                if(named)c.name="spawn";
            }
            if(nativeCalls!=source.count())throw new AssertionError("Missing native summon targets "+name);
            if(death) {
                if(!tx.transformClass(env,name,cls))throw new AssertionError("No transformation "+name);
            } else cls=Objects.requireNonNull(isolation.get(name),name);
            requireOrder(cls,handler,"spawn");
            int redirected=0;
            for(var m:cls.methods) {
                if(m.name.contains("expedition$") || m.name.equals("execute"))
                    new Analyzer<BasicValue>(new BasicVerifier()).analyze(cls.name,m);
                if(!m.name.equals("execute"))continue;
                for(var ins:m.instructions)if(ins instanceof MethodInsnNode c) {
                    if(c.owner.endsWith("/EntityType") && (c.name.equals("spawn") || c.name.equals("m_262496_")))
                        throw new AssertionError("Unmanaged minion spawn "+name);
                    if(c.name.endsWith(handler)) {
                        if(!c.owner.equals(cls.name) || cls.methods.stream().noneMatch(h->h.name.equals(c.name) && h.desc.equals(c.desc)))
                            throw new AssertionError("Missing minion handler "+name);
                        redirected++;
                    }
                }
            }
            if(redirected!=source.count())throw new AssertionError("Incomplete minion hooks "+name);
            total+=redirected;
        }
        for(var procedure:List.of("MrPumpkinP","PumpkinStaffPro")) {
            String name=bic+"procedures."+procedure+"Procedure";
            var cls=provider.getClassNode(name,false);
            tx.transformClass(env,name,cls);
            if(cls.methods.stream().anyMatch(m->m.name.contains("expedition$summonFollower")))
                throw new AssertionError("Player-controlled pumpkin redirected "+name);
            requireOrder(cls,"execute","m_262496_");
        }
        System.out.println("Pumpkin followers "+(named?"named control":"SRG")+" verified "+sources.size()
                +" targets, "+total+" calls, 2 controls");
    }

    private static void verifyChillingImpact(IClassBytecodeProvider provider,IMixinTransformer tx,
            MixinEnvironment env,String bic,boolean named)throws Exception{
        var name=bic+"procedures.ChillingHorrorMobAttacksProcedure";
        var cls=provider.getClassNode(name,false);
        var targets=Map.of("m_6021_","teleportTo","m_9774_","teleport");
        int sites=0;
        for(var m:cls.methods)if(m.name.equals("execute"))for(var i:m.instructions)
            if(i instanceof MethodInsnNode call&&targets.containsKey(call.name)){
                sites++;
                if(named)call.name=targets.get(call.name);
            }
        if(sites!=2||!tx.transformClass(env,name,cls))throw new AssertionError("BiC impact sites "+sites);
        String tag=named?"Dev":"";
        requireOrder(cls,"execute","expedition$impactMove"+tag,"expedition$impactSync"+tag,"m_7292_");
        requireOrder(cls,"expedition$impactMove"+tag,"prevent",named?"teleportTo":"m_6021_");
        requireOrder(cls,"expedition$impactSync"+tag,"prevent",named?"teleport":"m_9774_");
        for(var m:cls.methods)if(m.name.contains("expedition$")||m.name.equals("execute")){
            new Analyzer<BasicValue>(new BasicVerifier()).analyze(cls.name,m);
            if(m.name.equals("execute"))for(var i:m.instructions)
                if(i instanceof MethodInsnNode c&&(targets.containsKey(c.name)||targets.containsValue(c.name)))
                    throw new AssertionError("Unguarded impact "+c.name);
        }
        System.out.println("WOVEN BiC chilling impact move + sync then stun, named="+named);
    }

    static void requireOrder(ClassNode cls,String method,String... calls) {
        for(var m:cls.methods)if(m.name.endsWith(method)) {
            int index=0;
            for(var i:m.instructions)if(i instanceof MethodInsnNode c && c.name.endsWith(calls[index])) {
                if(++index==calls.length)return;
            }
        }
        throw new AssertionError("Missing or reordered calls: "+cls.name+"."+method+" "+Arrays.toString(calls));
    }
}
