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
        env.setSide(MixinEnvironment.Side.SERVER);
        var getInternal=MixinServiceAbstract.class.getDeclaredMethod("getInternal",Class.class);
        getInternal.setAccessible(true);
        var tx=((IMixinTransformerFactory)getInternal.invoke(svc,IMixinTransformerFactory.class)).createTransformer();
        Mixins.addConfiguration("expedition_bridge.mixins.json");
        String bic="net.mcreator.borninchaosv.";
        String mm="fuzs.mutantmonsters.world.entity.mutant.";
        var checks=new LinkedHashMap<String,Map<String,String>>();
        checks.put(bic+"entity.FirelightEntity",Map.of("m_6153_","deathFire"));
        checks.put(mm+"MutantCreeper$SpawnMinionsGoal",Map.of("<init>","owner","m_8056_","admit"));
        checks.put(mm+"MutantCreeper$ChargeAttackGoal",Map.of("<init>","owner","m_8041_","keepLightning"));
        int total=0;
        for(var item:checks.entrySet()){
            var cls=provider.getClassNode(item.getKey(),false);
            if(!tx.transformClass(env,item.getKey(),cls))throw new AssertionError("No transformation "+item.getKey());
            var pending=new HashSet<String>();
            item.getValue().forEach((method,hook)->pending.add(method+"#"+hook));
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
            if(!pending.isEmpty())throw new AssertionError("Missing hooks "+item.getKey()+" "+pending);
            System.out.println("WOVEN "+item.getKey()+" calls="+expected);
        }
        System.out.println("P3 verified "+checks.size()+" targets, "+total+" calls");
    }
}
