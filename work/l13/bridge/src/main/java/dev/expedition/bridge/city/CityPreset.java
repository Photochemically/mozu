package dev.expedition.bridge.city;

import dev.expedition.bridge.ExpeditionBridge;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import java.util.Map;

/** Lost Cities 7.5.7 reads profiles in its constructor, before getLostCitiesPre
 * is dispatched. Register the copy on the common setup work queue, after both
 * constructors and before the client selector/server level setup. No disk writes. */
public final class CityPreset {
    private CityPreset() {}
    private static volatile boolean registered;
    public static boolean registered(){return registered;}
    public static void setup(FMLCommonSetupEvent event) {
        var mod=ModList.get().getModContainerById("lostcities");
        if(mod.isEmpty())return;
        if(!"1.20-7.5.7".equals(mod.get().getModInfo().getVersion().toString())) {
            ExpeditionBridge.LOGGER.warn("Lost Cities version not verified, skipping {}",Skyline.NAME);
            return;
        }
        event.enqueueWork(()->{
            try {
                registered=install();
                if(!registered)ExpeditionBridge.LOGGER.warn("Existing profile {} kept. No bridge height or roof rules applied.",Skyline.NAME);
            } catch(ReflectiveOperationException e) {
                throw new IllegalStateException("Cannot register Lost Cities survival profile",e);
            }
        });
    }

    static boolean install() throws ReflectiveOperationException {
        var config="mcjty.lostcities.config.";
        var registry=(Map<?,?>)Class.forName(config+"ProfileSetup").getField("STANDARD_PROFILES").get(null);
        if(registry.containsKey(Skyline.NAME))return false;
        var setup=Class.forName(config+"LostCityProfileSetupImp").getConstructor().newInstance();
        var p=setup.getClass().getMethod("createProfile",String.class,String.class).invoke(setup,Skyline.NAME,"default");
        var cls=p.getClass();
        cls.getMethod("setDescription",String.class).invoke(p,"双人生存 · 城市与荒野");
        cls.getMethod("setExtraDescription",String.class).invoke(p,"城市较疏，保留地铁、地窖和废墟。仅完整八层楼有资格生成楼顶门。");
        cls.getField("CITY_CHANCE").setDouble(p,Skyline.CHANCE);
        cls.getField("CITY_MINRADIUS").setInt(p,Skyline.MIN_RADIUS);
        cls.getField("CITY_MAXRADIUS").setInt(p,Skyline.MAX_RADIUS);
        cls.getField("BUILDING_MAXFLOORS").setInt(p,Skyline.MAX_FLOORS);
        cls.getField("BUILDING_MINFLOORS_CHANCE").setInt(p,Skyline.MIN_ROLL);
        cls.getField("BUILDING_MAXFLOORS_CHANCE").setInt(p,Skyline.MAX_ROLL);
        if(registry.get(Skyline.NAME)!=p||registry.get("default")==p||!(boolean)cls.getMethod("isPublic").invoke(p)
                ||!Skyline.NAME.equals(cls.getMethod("getName").invoke(p)))
            throw new IllegalStateException("Lost Cities profile not selectable");
        return true;
    }
}
