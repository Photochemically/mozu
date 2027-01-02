package dev.expedition.exchange;

import java.util.Set;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.fml.InterModComms;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.event.lifecycle.InterModEnqueueEvent;

/** No generator queries for unloaded columns, container reads, block writes or structure searches. */
final class LightSite {
    private static volatile Object cities;
    static void connect(InterModEnqueueEvent e){
        if(ModList.get().isLoaded("lostcities"))
            InterModComms.sendTo("lostcities","getLostCities",()->(Function<Object,Void>)api->{cities=api;return null;});
    }
    private static Object read(Object o,String name)throws ReflectiveOperationException{
        return o.getClass().getMethod(name).invoke(o);
    }
    static boolean transit(int ground,int cityLevel,int level,int y){
        return level>=0 && Math.abs(ground+6L*(level-(long)cityLevel)-y)<=4;
    }
    // Same version-pinned column contract as CityMetadata, without requiring a bridge install.
    private static boolean street(ServerLevel level,int x,int z,int y){
        Object api=cities;
        if(api==null)return false;
        try{
            var info=Class.forName("mcjty.lostcities.api.ILostCities").getMethod("getLostInfo",Level.class).invoke(api,level);
            if(info==null)return false;
            var dimension=read(info,"dimensionInfo");
            if(!level.dimension().equals(read(dimension,"getType")) || (long)read(dimension,"getSeed")!=level.getSeed()
                    || !(read(dimension,"getWorld") instanceof WorldGenLevel world) || world.getLevel()!=level)return false;
            var col=info.getClass().getMethod("getChunkInfo",int.class,int.class).invoke(info,x,z);
            if(col==null || !col.getClass().getName().equals("mcjty.lostcities.worldgen.lost.BuildingInfo")
                    || !(boolean)read(col,"isCity") || read(col,"getBuildingId")!=null)return false;
            int ground=(int)read(col,"getCityGroundLevel"),base=(int)read(col,"getCityLevel");
            if(Math.abs(y-ground)>2 || transit(ground,base,(int)read(col,"getHighwayXLevel"),y)
                    || transit(ground,base,(int)read(col,"getHighwayZLevel"),y))return false;
            return "NONE".equals(((Enum<?>)read(col,"getRailType")).name()) ||
                Math.abs(ground+6L*((int)read(col,"getRailLevel")-base)-y)>4;
        }catch(ReflectiveOperationException|LinkageError|RuntimeException bad){return false;}
    }
    private static final Set<String> RUINS=Set.of("desert_pyramid","jungle_pyramid","trail_ruins","ruined_portal",
        "ruined_portal_desert","ruined_portal_mountain","ruined_portal_swamp","ruined_portal_jungle");
    static boolean ruin(String ns,String key){return "minecraft".equals(ns) && RUINS.contains(key);}
    private static boolean place(ServerLevel level,BlockPos p){
        int cx=p.getX()>>4,cz=p.getZ()>>4;
        var registry=level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        boolean near=false;
        for(int x=cx-1;x<=cx+1;x++)for(int z=cz-1;z<=cz+1;z++){
            var chunk=level.getChunkSource().getChunkNow(x,z);
            if(chunk==null)continue;
            for(var structure:chunk.getAllReferences().keySet()){
                var key=registry.getKey(structure);
                if(key!=null && key.getNamespace().equals("minecraft") && key.getPath().startsWith("village_"))return false;
            }
            for(var entry:chunk.getAllStarts().entrySet()){
                var id=registry.getKey(entry.getKey());
                if(id==null || !ruin(id.getNamespace(),id.getPath()) || !entry.getValue().isValid())continue;
                var b=entry.getValue().getBoundingBox();
                if(p.getX()>=b.minX()-20 && p.getX()<=b.maxX()+20 && p.getZ()>=b.minZ()-20 && p.getZ()<=b.maxZ()+20
                        && p.getY()>=b.minY()-5 && p.getY()<=b.maxY()+12)near=true;
            }
        }
        return near || street(level,cx,cz,p.getY());
    }
    static LevelChunk loaded(ServerLevel l,BlockPos p){
        if(l.isOutsideBuildHeight(p) || !l.getWorldBorder().isWithinBounds(p))return null;
        return l.getChunkSource().getChunkNow(p.getX()>>4,p.getZ()>>4);
    }
    private static boolean functional(BlockState s){
        return s.hasBlockEntity() || s.is(BlockTags.BEDS) || s.is(BlockTags.DOORS) || s.is(Blocks.CRAFTING_TABLE)
            || s.is(Blocks.COMPOSTER) || s.is(Blocks.SMITHING_TABLE) || s.is(Blocks.CARTOGRAPHY_TABLE)
            || s.is(Blocks.LOOM) || s.is(Blocks.FLETCHING_TABLE) || s.is(Blocks.GRINDSTONE)
            || s.is(Blocks.STONECUTTER) || s.is(Blocks.CAULDRON) || s.is(BlockTags.ANVIL)
            || s.is(Blocks.FARMLAND) || s.is(BlockTags.RAILS) || s.is(Blocks.RESPAWN_ANCHOR);
    }
    static boolean floor(BlockState s){
        return !functional(s) && s.getFluidState().isEmpty() && !s.is(Blocks.MAGMA_BLOCK)
            && !s.is(Blocks.CACTUS) && !s.is(Blocks.POWDER_SNOW) && !s.is(Blocks.HONEY_BLOCK)
            && !s.is(BlockTags.LEAVES) && !s.is(Blocks.SLIME_BLOCK)
            && s.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE,BlockPos.ZERO);
    }
    private static boolean clear(BlockState s){
        return s.isAir() || s.is(Blocks.GRASS) || s.is(Blocks.FERN) || s.is(Blocks.TALL_GRASS);
    }
    static boolean stands(LevelChunk chunk,BlockPos p,boolean tall){
        return chunk!=null && clear(chunk.getBlockState(p)) && clear(chunk.getBlockState(p.above()))
            && (!tall || clear(chunk.getBlockState(p.above(2)))) && floor(chunk.getBlockState(p.below()));
    }
    interface View {boolean clear(int x,int z);boolean protectedAt(int x,int z);}
    /** Both ends of an axis must stay open. Recheck before displaying a route. */
    static int exit(View v){
        boolean east=true,north=true;
        for(int n:new int[]{-5,-4,4,5}){
            east&=v.clear(n,0);
            north&=v.clear(0,n);
        }
        return east?1:north?2:0;
    }
    static boolean space(View v,boolean survey){
        for(int x=-3;x<=3;x++)for(int z=-3;z<=3;z++)if(!v.clear(x,z))return false;
        if(exit(v)==0)return false;
        if(survey)for(int x=-6;x<=6;x++)for(int z=-6;z<=6;z++)if(v.protectedAt(x,z))return false;
        return true;
    }
    static boolean safe(ServerLevel level,BlockPos p,boolean survey){
        if(!level.getServer().isSameThread() || p.getY()<level.getMinBuildHeight()+2 || p.getY()>level.getMaxBuildHeight()-5
                || !level.getWorldBorder().isWithinBounds(p.offset(-6,0,-6)) || !level.getWorldBorder().isWithinBounds(p.offset(6,0,6)))return false;
        return space(view(level,p),survey);
    }
    static View view(ServerLevel level,BlockPos p){
        var cache=new LevelChunk[4];
        return new View(){
            LevelChunk at(BlockPos q){
                int x=q.getX()>>4,z=q.getZ()>>4,i=(x&1)*2+(z&1);
                if(cache[i]==null)cache[i]=level.getChunkSource().getChunkNow(x,z);
                return cache[i];
            }
            public boolean clear(int x,int z){
                var q=p.offset(x,0,z);
                return stands(at(q),q,true);
            }
            public boolean protectedAt(int x,int z){
                var q=p.offset(x,0,z);
                var chunk=at(q);
                if(chunk==null)return true;
                for(int h=-1;h<=2;h++)if(functional(chunk.getBlockState(q.above(h))))return true;
                return false;
            }
        };
    }
    static BlockPos candidate(ServerLevel level,BlockPos feet,int index){
        // Rotate 3x3 chunk columns and centre/quarter points. Keep the whole fight inside the surveyed column.
        int slot=Math.floorMod(index,45),col=slot%9;
        int cx=(feet.getX()>>4)+col%3-1,cz=(feet.getZ()>>4)+col/3-1;
        var chunk=level.getChunkSource().getChunkNow(cx,cz);
        if(chunk==null)return null;
        int i=slot/9;
        int x=(cx<<4)+(i==0?8:(i%2==1?5:10)),z=(cz<<4)+(i==0?8:(i<3?5:10));
        int y=chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,x&15,z&15)+1;
        var p=new BlockPos(x,y,z);
        if(!feet.closerThan(p,24) || Math.abs(feet.getY()-y)>4 || !stands(chunk,p,true)
                || !place(level,p) || !safe(level,p,true))return null;
        return p;
    }
}
