package dev.expedition.bridge.city;

import dev.expedition.bridge.domain.ExteriorStructure.Footprint;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import java.lang.reflect.*;

/** Optional adapter for the pinned generation path. No optional class in any
 * descriptor, no chunk lookup, and no off-thread state change in the world. */
public final class SkylineHooks {
    private SkylineHooks() {}
    private static final class Api {
        static final Field PROFILE,COORD,PROVIDER,HAS_BUILDING;
        static final Method NAME,DIM,X,Z,SEED,WORLD,FLOORS,GROUND,MULTI,BUILDING,IS_CITY,RUIN,SELECTED;
        static {
            try {
                var b=Class.forName("mcjty.lostcities.worldgen.lost.BuildingInfo");
                PROFILE=b.getField("profile");COORD=b.getField("coord");PROVIDER=b.getField("provider");
                HAS_BUILDING=b.getField("hasBuilding");
                NAME=PROFILE.getType().getMethod("getName");
                DIM=COORD.getType().getMethod("dimension");
                X=COORD.getType().getMethod("chunkX");Z=COORD.getType().getMethod("chunkZ");
                SEED=PROVIDER.getType().getMethod("getSeed");WORLD=PROVIDER.getType().getMethod("getWorld");
                FLOORS=b.getMethod("getNumFloors");GROUND=b.getMethod("getCityGroundLevel");
                MULTI=b.getMethod("getMultiBuildingInfo");BUILDING=b.getMethod("getBuildingId");
                IS_CITY=b.getMethod("isCity");RUIN=b.getMethod("getRuinLevel");
                SELECTED=Class.forName("mcjty.lostcities.setup.Config").getMethod("getProfileForDimension",DIM.getReturnType());
            } catch(ReflectiveOperationException ex) {throw new ExceptionInInitializerError(ex);}
        }
    }
    static String selected(ServerLevel level) {
        if(!CityPreset.registered()||level.dimension()!=Level.OVERWORLD)return "";
        try{return java.util.Objects.toString(Api.SELECTED.invoke(null,level.dimension()),"");}
        catch(ReflectiveOperationException e){throw new IllegalStateException(e);}
    }
    public static boolean active(ServerLevel level){return Skyline.NAME.equals(selected(level));}
    private static boolean matches(Object b) throws ReflectiveOperationException {
        return Skyline.NAME.equals(Api.NAME.invoke(Api.PROFILE.get(b)))
                && Level.OVERWORLD.equals(Api.DIM.invoke(Api.COORD.get(b)));
    }
    public static boolean reserve(net.minecraft.server.level.WorldGenRegion region,ChunkAccess chunk){
        return dev.expedition.bridge.worldgen.SettlementReserve.buffer(region,chunk);
    }
    public static boolean preserve(net.minecraft.server.level.WorldGenRegion region){
        return dev.expedition.bridge.worldgen.SettlementReserve.direct(region);
    }
    public static int maxFloors(Object b,int original) {
        try {
            if(!matches(b)||!Api.HAS_BUILDING.getBoolean(b)||!(boolean)Api.IS_CITY.invoke(b))return original;
            var coord=Api.COORD.get(b);
            return Skyline.limit((long)Api.SEED.invoke(Api.PROVIDER.get(b)),(int)Api.X.invoke(coord),(int)Api.Z.invoke(coord),original);
        } catch(ReflectiveOperationException e){throw new IllegalStateException(e);}
    }
    public static void generated(Object b,ChunkAccess chunk) {
        try {
            int floors=(int)Api.FLOORS.invoke(b);
            if(floors!=Skyline.MAX_FLOORS||!matches(b)||!(boolean)Api.IS_CITY.invoke(b))return;
            int ruin=(int)Api.RUIN.invoke(b);
            if(!Skyline.rooftop(floors,ruin))return;
            var source=Api.PROVIDER.get(b);
            if(!(Api.WORLD.invoke(source) instanceof WorldGenLevel world))return; // GUI/preview
            var level=world.getLevel();
            var pos=chunk.getPos();
            var coord=Api.COORD.get(b);
            if(level.dimension()!=Level.OVERWORLD||level.getSeed()!=(long)Api.SEED.invoke(source)
                    ||pos.x!=(int)Api.X.invoke(coord)||pos.z!=(int)Api.Z.invoke(coord))return;
            var building=Api.BUILDING.invoke(b);
            if(building==null)return;
            Footprint root=CityMetadata.footprint(building,pos.x,pos.z,Api.MULTI.invoke(b));
            var section=new RoofBook.Section(root,pos.x,pos.z,(int)Api.GROUND.invoke(b),floors,ruin);
            // The chunk may still be a ProtoChunk. Record only immutable geometry.
            CityRoofs.offer(level,section);
        } catch(ReflectiveOperationException e){throw new IllegalStateException(e);}
    }
}
