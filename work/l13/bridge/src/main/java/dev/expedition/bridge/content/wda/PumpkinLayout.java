package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.*;
import java.util.List;
import java.util.function.BooleanSupplier;

/** Keep the tiny shrine intact. Reserve fighting room around it before allocating any chunks. */
record PumpkinLayout(BlockPos origin,Rotation rotation) implements BicLayout {
    static PumpkinLayout inspect(List<WdaTemplatePiece> pieces,WdaStructurePlanner.Environment env) {
        var root=BicLayout.root(BicPilot.PUMPKIN,pieces,env);
        root.requireFrame(root.origin(),root.rotation(),5,3,5);
        return new PumpkinLayout(root.origin(),root.rotation());
    }
    @Override public PumpkinLayout move(int x,int y,int z){return new PumpkinLayout(origin.offset(x,y,z),rotation);}
    @Override public boolean matchesEntities(List<Spawn> actual){return actual.isEmpty();}
    BlockPos altar(){return block(2,1,2);}
    // Global axes: the exit remains due east through every template rotation.
    List<LargeEncounterSites.Sector> guards(){
        var c=altar();
        return List.of(-1,1).stream().map(side->new LargeEncounterSites.Sector(List.of(
                c.offset(-9,0,side*7),c.offset(-4,0,side*11),
                c.offset(2,0,side*12),c.offset(-13,0,side*11)))).toList();
    }
    BlockBounds arena(){
        var p=altar();
        int r=PumpkinTrigger.ARENA_RADIUS;
        return new BlockBounds(-r,-1,-r,r,12,r).move(p.getX(),p.getY(),p.getZ());
    }

    record Candle(int x,int z,int count){}
    static final List<Candle> CANDLES=List.of(new Candle(0,0,3),new Candle(0,3,2),new Candle(1,1,1),
            new Candle(1,4,1),new Candle(3,0,1),new Candle(3,3,4),new Candle(4,1,3),new Candle(4,4,1));

    DryPerimeterRoute route(IslandPlan island,int exits,InteriorSiteSearch.Probe world) {
        return new DryPerimeterRoute(island,exits,world,List.of(at(-1,1,2),at(5,1,2)),List.of(at(2,1,-1),at(2,1,5)));
    }

    @Override public BooleanSupplier survey(ServerLevel level,IslandPlan island,int exits) {
        var p=altar();
        if(!PumpkinTrigger.BLOCK.equals(BuiltInRegistries.BLOCK.getKey(level.getBlockState(p).getBlock()).toString())
                || !level.getBlockState(p.below()).is(Blocks.GRASS_BLOCK) || !level.getBlockState(p.above()).isAir()
                || !level.getBlockState(p.above(2)).isAir())
            throw new IllegalStateException("Missing original infernal pumpkin");
        for(var candle:CANDLES) {
            var state=level.getBlockState(block(candle.x,1,candle.z));
            if(!state.is(Blocks.CANDLE) || !state.getValue(CandleBlock.LIT) || state.getValue(CandleBlock.CANDLES)!=candle.count)
                throw new IllegalStateException("Original pumpkin candle arrangement changed");
        }
        return route(island,exits,new InteriorBlockProbe(level))::step;
    }

    void bind(PortalRecord portal) {
        var p=altar();
        var d=portal.destination();
        portal.bindPumpkin(new PumpkinTrigger(new PortalRecord.Site(d.dimension(),p.getX(),p.getY(),p.getZ()),
                d.nativePocketId(),PumpkinTrigger.State.ARMED,null));
    }
}
