package dev.expedition.bridge.city;

import dev.expedition.bridge.domain.ExteriorStructure.Footprint;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import static dev.expedition.bridge.city.CityPlan.*;

/** Optional 7.5.7 adapter. Read only on the server thread for loaded city columns.
 * The public API does not distinguish parks or the two highway heights.
 * Restrict the concrete hints to the reviewed BuildingInfo representation. */
public final class CityMetadata {
    private CityMetadata() {}
    private static final String LC="mcjty.lostcities.";
    // LC is optional. Resolve only methods actually used by the concrete loaded class.
    // Cache public accessors alone. World ownership and live values are checked on each read.
    private static final ClassValue<java.util.concurrent.ConcurrentMap<String,java.lang.reflect.Method>> ACCESSORS=new ClassValue<>(){
        @Override protected java.util.concurrent.ConcurrentMap<String,java.lang.reflect.Method> computeValue(Class<?> type){
            return new java.util.concurrent.ConcurrentHashMap<>();
        }
    };
    private static java.lang.reflect.Method accessor(Class<?> type,String name,Class<?>... signature)throws NoSuchMethodException{
        // All names at these private call sites have exactly one signature.
        var map=ACCESSORS.get(type);
        var cached=map.get(name);
        if(cached!=null)return cached;
        var method=type.getMethod(name,signature);
        map.putIfAbsent(name,method);
        return method;
    }
    private static Object read(Object obj,String name) throws ReflectiveOperationException {
        return accessor(obj.getClass(),name).invoke(obj);
    }
    private static int number(Object obj,String name) throws ReflectiveOperationException {
        return (int)read(obj,name);
    }
    static Ground surface(String type,boolean road) {
        if("PARK".equals(type))return Ground.PARK;
        if(!"NORMAL".equals(type)&&!"FULL".equals(type))return Ground.UNKNOWN;
        return road?Ground.STREET:Ground.OPEN;
    }
    static Integer transit(int ground,int cityLevel,int level,boolean highway){
        if(highway&&level<0)return null;
        return Math.toIntExact(ground+6L*((long)level-cityLevel));
    }
    static Footprint footprint(Object id,int x,int z,Object multi) throws ReflectiveOperationException {
        return multi==null?Footprint.city(id.toString(),x,z,0,0,1,1):
                Footprint.city(read(multi,"buildingType").toString(),x,z,number(multi,"offsetX"),
                        number(multi,"offsetZ"),number(multi,"w"),number(multi,"h"));
    }
    static Sample decode(Object chunk,int x,int z) throws ReflectiveOperationException {
        if(chunk==null||!chunk.getClass().getName().equals(LC+"worldgen.lost.BuildingInfo"))
            return Sample.miss(Status.INCOMPATIBLE);
        if(!(boolean)read(chunk,"isCity"))
            return new Sample(Status.OK,new Column(x,z,false,0,0,0,null,null,Ground.UNKNOWN,null,null,null,null,null));
        int local=number(chunk,"getCityLevel");
        // Outside profiles can have another ground level. Use this exact column.
        int ground=number(chunk,"getCityGroundLevel");
        var id=read(chunk,"getBuildingId");
        Footprint part=null;
        Ground surface=Ground.UNKNOWN;
        int floors=0,cellars=0;
        Integer ruin=null;
        if(id!=null) {
            floors=number(chunk,"getNumFloors");
            cellars=number(chunk,"getNumCellars");
            int ruined=number(chunk,"getRuinLevel");
            if(ruined!=-1)ruin=ruined;
            var multi=read(chunk,"getMultiBuildingInfo");
            part=footprint(id,x,z,multi);
        } else {
            var type=(Enum<?>)chunk.getClass().getField("streetType").get(chunk);
            // Do not ask elevated parks to inspect their neighbours. The enum alone
            // already excludes them from the street watch band.
            String name=type==null?null:type.name();
            boolean possible="NORMAL".equals(name)||"FULL".equals(name);
            surface=surface(name,possible&&(boolean)read(chunk,"doesRoadExtendTo"));
        }
        String rail=((Enum<?>)read(chunk,"getRailType")).name();
        if("NONE".equals(rail))rail=null;
        Integer railY=rail==null?null:transit(ground,local,number(chunk,"getRailLevel"),false);
        return new Sample(Status.OK,new Column(x,z,true,ground,floors,cellars,id==null?null:id.toString(),part,surface,
                ruin,rail,railY,transit(ground,local,number(chunk,"getHighwayXLevel"),true),
                transit(ground,local,number(chunk,"getHighwayZLevel"),true)));
    }

    public static Sample sample(Object api,ServerLevel level,int x,int z) {
        if(!accepts(level.dimension().location().toString()))return Sample.miss(Status.EXCLUDED);
        if(!level.getServer().isSameThread())throw new IllegalStateException("Off-thread city probe");
        if(api==null)return Sample.miss(Status.NO_API);
        if(level.getChunkSource().getChunkNow(x,z)==null)return Sample.miss(Status.UNLOADED);
        try {
            var info=accessor(Class.forName(LC+"api.ILostCities"),"getLostInfo",Level.class).invoke(api,level);
            if(info==null)return Sample.miss(Status.NO_PROFILE);
            // LostCitiesImp caches by dimension. Never borrow another save's metadata.
            var source=read(info,"dimensionInfo");
            if(!level.dimension().equals(read(source,"getType"))||level.getSeed()!=(long)read(source,"getSeed")
                    ||!(read(source,"getWorld") instanceof WorldGenLevel world)||world.getLevel()!=level)
                return Sample.miss(Status.INCOMPATIBLE);
            var chunk=accessor(info.getClass(),"getChunkInfo",int.class,int.class).invoke(info,x,z);
            return decode(chunk,x,z);
        } catch(ReflectiveOperationException|RuntimeException|LinkageError incompatible) {
            return Sample.miss(Status.INCOMPATIBLE);
        }
    }
}
