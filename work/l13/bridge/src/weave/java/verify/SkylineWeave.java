package verify;

import java.util.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;
import org.spongepowered.asm.service.IClassBytecodeProvider;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.transformer.IMixinTransformer;

/** Run the actual Sponge transformer and LC profile copy, without starting the game. */
final class SkylineWeave {
    static void verify(IClassBytecodeProvider provider,IMixinTransformer tx,MixinEnvironment env) throws Exception {
        check(provider,tx,env,"lost.BuildingInfo","getMaxfloors","height","maxFloors",2);
        check(provider,tx,env,"LostCityTerrainFeature","generateBuilding","roof","generated",1);
        check(provider,tx,env,"lost.StructureAvoidance","hasAvoidedStructure","reserve","reserve",1);
        check(provider,tx,env,"LostCityFeature","m_142674_","preserve","preserve",1);
        var setup=Class.forName("mcjty.lostcities.config.ProfileSetup");
        var defaults=setup.getDeclaredMethod("initStandardProfiles");
        defaults.setAccessible(true);defaults.invoke(null);
        var map=(Map<?,?>)setup.getField("STANDARD_PROFILES").get(null);
        var orig=map.get("default");var cls=orig.getClass();
        var json=cls.getMethod("toJson",boolean.class);
        var before=json.invoke(orig,true);
        int count=map.size();
        var register=Class.forName("dev.expedition.bridge.city.CityPreset").getDeclaredMethod("install");
        register.setAccessible(true);
        if(!Boolean.TRUE.equals(register.invoke(null)))throw new AssertionError("Missing public profile");
        var copy=map.get("mozu_survival");
        if(!Boolean.FALSE.equals(register.invoke(null))||map.get("mozu_survival")!=copy)
            throw new AssertionError("Existing profile replaced");
        if(copy==null||map.size()!=count+1||!before.equals(json.invoke(orig,true))||!Boolean.TRUE.equals(cls.getMethod("isPublic").invoke(copy)))
            throw new AssertionError("Unexpected mutation or hidden profile");
        if(cls.getField("BUILDING_MAXFLOORS").getInt(copy)!=8||
                cls.getField("CITY_CHANCE").getDouble(copy)!=0.006||cls.getField("CITY_MINRADIUS").getInt(copy)!=80
                ||cls.getField("CITY_MAXRADIUS").getInt(copy)!=112||cls.getField("BUILDING_MAXFLOORS_CHANCE").getInt(copy)!=8
                ||cls.getField("BUILDING_MINFLOORS_CHANCE").getInt(copy)!=3)throw new AssertionError("Bad survival settings");
        for(var field:List.of("BUILDING_CHANCE","BUILDING_MAXFLOORS","RUIN_CHANCE","BUILDING_MAXCELLARS","GENERATE_SPAWNERS"))
            if(!cls.getField(field).get(copy).equals(cls.getField(field).get(orig)))throw new AssertionError(field);
        Class.forName("dev.expedition.bridge.city.SkylineHooks$Api");
        var stats=Class.forName("mcjty.lostcities.varia.Statistics");
        var ring=stats.getConstructor().newInstance();
        var inspect=Class.forName("dev.expedition.bridge.city.CityTiming").getMethod("window",Object.class);
        var add=stats.getMethod("addTime",long.class);
        for(long n=1;n<=110;n++) {
            add.invoke(ring,n);
            if(n!=3&&n!=110)continue;
            var sample=inspect.invoke(null,ring);
            var result=sample.getClass();
            if(!result.getMethod("status").invoke(sample).equals("OK")||
                    (int)result.getMethod("window").invoke(sample)!=(n==3?3:100)||
                    (long)result.getMethod("p95Millis").invoke(sample)!=(n==3?3:105)||
                    (double)result.getMethod("averageMillis").invoke(sample)!=(n==3?2.0:60.5))
                throw new AssertionError("Invalid generation timing sample "+sample);
        }
        System.out.println("Verified actual Lost Cities statistics, partial and wrapped windows");
        System.out.println("Verified public mozu_survival profile and optional API bindings");
    }
    private static void check(IClassBytecodeProvider provider,IMixinTransformer tx,MixinEnvironment env,String suffix,
                              String method,String hook,String delegate,int expected) throws Exception {
        String name="mcjty.lostcities.worldgen."+suffix;
        var cls=provider.getClassNode(name,false);
        if(!tx.transformClass(env,name,cls))throw new AssertionError("No weave "+name);
        int sites=0,links=0;
        for(var m:cls.methods) {
            boolean injector=m.name.endsWith("expedition$"+hook);
            if(m.name.equals(method)||injector)new Analyzer<BasicValue>(new BasicVerifier()).analyze(cls.name,m);
            for(var insn:m.instructions)if(insn instanceof MethodInsnNode call){
                if(call.owner.equals(cls.name)&&call.name.endsWith("expedition$"+hook)){
                    if(!m.name.equals(method))throw new AssertionError("Wrong LC path "+m.name);
                    sites++;
                }
                if(injector&&call.owner.equals("dev/expedition/bridge/city/SkylineHooks")&&call.name.equals(delegate))links++;
            }
        }
        if(sites!=expected||links!=1)throw new AssertionError(name+" call sites "+sites+" links "+links);
        System.out.println("Verified "+name+"."+method+" x "+sites);
    }
}
