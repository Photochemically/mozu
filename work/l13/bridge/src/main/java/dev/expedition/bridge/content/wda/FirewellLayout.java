package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import java.util.*;
import java.util.function.BooleanSupplier;

/** The hidden chest is embedded in the lava wall. Only the outside rim should be walkable. */
record FirewellLayout(BlockPos origin,Rotation rotation) implements BicLayout {
    static final String RESIDENT="born_in_chaos_v1:firelight_not_despawn";

    static FirewellLayout inspect(List<WdaTemplatePiece> pieces,WdaStructurePlanner.Environment env) {
        var root=BicLayout.root(BicPilot.FIREWELL,pieces,env);
        root.requireFrame(root.origin(),root.rotation(),10,8,10);
        return new FirewellLayout(root.origin(),root.rotation());
    }

    @Override public FirewellLayout move(int x,int y,int z){return new FirewellLayout(origin.offset(x,y,z),rotation);}

    @Override public boolean matchesEntities(List<Spawn> actual) {
        return matches(actual,3);
    }

    static int residents(DungeonSpec spec,int tier){
        return ExternalSiteBatch.candidate(spec)&&BicPilot.FIREWELL.target.equals(spec.target())?Math.min(3,tier-1):3;
    }
    private List<Spawn> original(){
        return List.of(new Spawn(block(4,2,5),RESIDENT),new Spawn(block(5,2,5),RESIDENT),new Spawn(block(7,3,5),RESIDENT));
    }
    boolean keep(BlockPos feet,int count){
        int rank=original().indexOf(new Spawn(feet,RESIDENT));
        if(rank<0)throw new IllegalStateException("Firewell resident moved");
        return rank<count;
    }
    boolean matches(List<Spawn> actual,int count) {
        return actual.size()==count && new HashSet<>(original().subList(0,count)).equals(new HashSet<>(actual));
    }

    DryPerimeterRoute route(IslandPlan island,int exits,InteriorSiteSearch.Probe world) {
        return new DryPerimeterRoute(island,exits,world,List.of(at(-1,1,5),at(10,1,5)),
                List.of(at(5,1,-1),at(5,1,10)));
    }

    @Override public BooleanSupplier survey(ServerLevel level,IslandPlan island,int exits) {
        for(int x=4;x<=5;x++)for(int z=4;z<=5;z++)for(int y=1;y<=2;y++) {
            var state=level.getBlockState(block(x,y,z));
            if(!state.is(Blocks.LAVA) || !state.getFluidState().isSource())
                throw new IllegalStateException("Original firewell source changed");
        }
        var pos=block(6,1,5);
        if(!(level.getBlockEntity(pos) instanceof ChestBlockEntity chest)
                || !"minecraft:chests/firewell_d".equals(chest.saveWithoutMetadata().getString("LootTable"))
                || !"born_in_chaos_v1:chipped_black_argillite_brick".equals(net.minecraft.core.registries.BuiltInRegistries.BLOCK
                        .getKey(level.getBlockState(pos.above()).getBlock()).toString()))
            throw new IllegalStateException("Original concealed firewell chest changed");
        return route(island,exits,new InteriorBlockProbe(level))::step;
    }
}
