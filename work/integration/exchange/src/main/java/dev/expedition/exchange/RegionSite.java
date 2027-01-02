package dev.expedition.exchange;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import static dev.expedition.exchange.RegionPaths.*;

/** Validate a short natural crossing entirely inside one loaded chunk, including both shoulders. */
final class RegionSite {
    interface View {boolean safe(BlockPos p);}
    static boolean corridor(Route route,View view){
        if(!route.valid())return false;
        for(int i=0;i<=8;i++)for(int j=-1;j<=1;j++)if(!view.safe(route.at(i,j)))return false;
        return true;
    }
    static boolean structure(Kind kind,String namespace,String name){
        if(!namespace.equals("minecraft"))return false;
        return kind==Kind.SEA?name.equals("monument") || name.equals("ocean_ruin_warm") || name.equals("ocean_ruin_cold"):
            name.equals("fortress") || name.equals("bastion_remnant");
    }
    private static boolean landmark(ServerLevel level,LevelChunk chunk,Kind kind){
        var registry=level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        for(var structure:chunk.getAllReferences().keySet()){
            var key=registry.getKey(structure);
            if(key!=null && structure(kind,key.getNamespace(),key.getPath()))return true;
        }
        return false;
    }
    static boolean eligible(Kind kind,boolean landmark,boolean matchingBiome,int depth,int ceiling){
        return (landmark || matchingBiome) && (kind==Kind.SEA?depth>=8:ceiling>=5);
    }
    static boolean clear(ServerLevel level,Route route){
        if(route.kind()==Kind.SEA?level.dimension()!=Level.OVERWORLD:level.dimension()!=Level.NETHER)return false;
        var chunk=LightSite.loaded(level,route.start());
        if(chunk==null || !route.valid())return false;
        var origin=route.start();
        var biome=chunk.getNoiseBiome(origin.getX()>>2,origin.getY()>>2,origin.getZ()>>2);
        boolean ocean=route.kind()==Kind.SEA;
        boolean natural=ocean?biome.is(BiomeTags.IS_DEEP_OCEAN):
            biome.is(Biomes.SOUL_SAND_VALLEY) || biome.is(Biomes.BASALT_DELTAS);
        if(!eligible(route.kind(),!natural && landmark(level,chunk,route.kind()),natural,level.getSeaLevel()-origin.getY(),
                level.getMinBuildHeight()+level.dimensionType().logicalHeight()-origin.getY()))return false;
        return corridor(route,p->{
            if(!level.getWorldBorder().isWithinBounds(p) || level.isOutsideBuildHeight(p.below()) ||
                    level.isOutsideBuildHeight(p.above(2)))return false;
            if(ocean){
                for(int h=-1;h<=2;h++){
                    var state=chunk.getBlockState(p.above(h));
                    if(!state.is(Blocks.WATER) || !state.getFluidState().isSource())return false;
                }
                return true;
            }
            var floor=chunk.getBlockState(p.below());
            return (floor.is(Blocks.SOUL_SAND) || LightSite.floor(floor)) && chunk.getBlockState(p).isAir()
                && chunk.getBlockState(p.above()).isAir() && chunk.getBlockState(p.above(2)).isAir();
        });
    }
    static Route candidate(Kind kind,BlockPos feet,int seaLevel,int trial){
        int direction=trial%4;
        int x=feet.getX()&~15,z=feet.getZ()&~15;
        int y=kind==Kind.SEA?seaLevel-12:feet.getY()+switch(trial/12){case 0->0;case 1->1;default->-1;};
        int lane=switch(trial/4%3){case 0->8;case 1->4;default->11;};
        int line=direction<2?3:11;
        return new Route(kind,new BlockPos(x+(direction%2==0?line:lane),y,z+(direction%2==0?lane:line)),direction);
    }
    // In open biomes nominate one of four ocean chunks, two of four Nether chunks.
    // A nearby registered landmark may independently qualify its chunk.
    static boolean chosen(Kind kind,int x,int z,long seed){
        long h=seed^((long)(x>>1)*341873128712L)^((long)(z>>1)*132897987541L);
        int tile=(x&1)|((z&1)<<1);
        int select=(int)(h^(h>>>29))&3;
        return tile==select || kind==Kind.ASH && tile==(select^3);
    }
    static Route find(ServerLevel level,BlockPos feet,Kind kind,RegionPaths book,int trial){
        if(!book.valid())return null;
        var own=Area.of(kind,feet);
        for(int x=-1;x<=1;x++)for(int z=-1;z<=1;z++){
            var old=book.known(new Area(kind,own.x()+x,own.z()+z));
            if(old!=null && old.point(1).closerThan(feet,21) && clear(level,old))return old;
        }
        if(book.known(own)!=null)return null;
        if(!chosen(kind,feet.getX()>>4,feet.getZ()>>4,level.getSeed())){
            var chunk=LightSite.loaded(level,feet);
            if(chunk==null || !landmark(level,chunk,kind))return null;
        }
        int count=kind==Kind.SEA?12:36;
        // Probe a bounded number of lanes per visit. Use the same orientation at a site each restart.
        int salt=Math.floorMod(level.getSeed()+31L*(feet.getX()>>4)+(feet.getZ()>>4),4);
        for(int i=0;i<3;i++){
            var r=candidate(kind,feet,level.getSeaLevel(),Math.floorMod(salt+3*trial+i,count));
            if(r.point(1).closerThan(feet,16) && clear(level,r))return r;
        }
        return null;
    }
}
