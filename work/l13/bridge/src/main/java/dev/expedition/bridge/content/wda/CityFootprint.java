package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.ExteriorStructure.Footprint;
import java.util.function.Function;
import net.minecraft.world.level.Level;
import net.minecraftforge.fml.InterModComms;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.event.lifecycle.InterModEnqueueEvent;

/** Optional Lost Cities 7.5.7 public API. No generator access during worldgen or first fill. */
public final class CityFootprint {
    private CityFootprint() {}
    private static volatile Object api;
    public static void connect(InterModEnqueueEvent event) {
        if(ModList.get().isLoaded("lostcities"))
            InterModComms.sendTo("lostcities","getLostCities",()->(Function<Object,Void>)value->{api=value;return null;});
    }
    /** Optional connection shared with the read-only urban survey. */
    public static dev.expedition.bridge.city.CityPlan.Sample survey(net.minecraft.server.level.ServerLevel level,int x,int z) {
        return dev.expedition.bridge.city.CityMetadata.sample(api,level,x,z);
    }
    private static Class<?> type(String name) throws ClassNotFoundException {
        return Class.forName("mcjty.lostcities.api."+name);
    }
    public static dev.expedition.bridge.city.CityTiming.Sample timing(net.minecraft.server.level.ServerLevel level) {
        return dev.expedition.bridge.city.CityTiming.inspect(api,level);
    }
    private static Object call(Object target,String type,String method) throws ReflectiveOperationException {
        return type(type).getMethod(method).invoke(target);
    }
    private static int offset(Object part,String key) throws ReflectiveOperationException {
        return (int)call(part,"ILostChunkInfo$MultiBuildingInfo",key);
    }
    record Area(Footprint footprint,int ground,int floors,int cellars) {
        int floor(int y){return Math.floorDiv(y-ground,6);}
        boolean accepts(int y){return y>=ground-6*cellars && y<ground+6*(floors+1);}
    }
    static Area read(Level level,int x,int z,boolean rail) throws ReflectiveOperationException {
        if(api==null)throw new IllegalStateException("失落城市接口不可用，不按距离猜测楼体");
        var info=type("ILostCities").getMethod("getLostInfo",Level.class).invoke(api,level);
        if(info==null)throw new IllegalStateException("当前世界没有失落城市生成资料");
        var chunk=type("ILostCityInformation").getMethod("getChunkInfo",int.class,int.class).invoke(info,x,z);
        int local=(int)call(chunk,"ILostChunkInfo","getCityLevel");
        int ground=(int)type("ILostCityInformation").getMethod("getRealHeight",int.class).invoke(info,local);
        if(rail)return new Area(Footprint.city("lostcities:rail",x,z,0,0,1,1),ground,0,0);
        var id=call(chunk,"ILostChunkInfo","getBuildingId");
        if(!(boolean)call(chunk,"ILostChunkInfo","isCity") || id==null)
            throw new IllegalStateException("本区块未确认楼体，保留单箱方式");
        var part=call(chunk,"ILostChunkInfo","getMultiBuildingInfo");
        var footprint=part==null?Footprint.city(id.toString(),x,z,0,0,1,1):
            Footprint.city(java.util.Objects.requireNonNull(call(part,"ILostChunkInfo$MultiBuildingInfo","buildingType")).toString(),
                x,z,offset(part,"offsetX"),offset(part,"offsetZ"),offset(part,"w"),offset(part,"h"));
        return new Area(footprint,ground,(int)call(chunk,"ILostChunkInfo","getNumFloors"),
                (int)call(chunk,"ILostChunkInfo","getNumCellars"));
    }
}
