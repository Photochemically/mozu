package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.BicPilot;
import dev.expedition.bridge.domain.DarkSite;
import dev.expedition.bridge.domain.IslandPlan;
import dev.expedition.bridge.domain.BossEncounter;
import dev.expedition.bridge.domain.PocketPopulation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Rotation;
import java.util.*;
import java.util.function.BooleanSupplier;

record DarkTowerLayout(BlockPos origin, Rotation rotation) implements BicLayout {
    static DarkTowerLayout inspect(List<WdaTemplatePiece> pieces,WdaStructurePlanner.Environment environment) {
        var root=BicLayout.root(BicPilot.DARK_TOWER,pieces,environment);
        root.requireFrame(root.origin(),root.rotation(),21,48,21);
        return new DarkTowerLayout(root.origin(),root.rotation());
    }

    @Override public DarkTowerLayout move(int x,int y,int z) {
        return new DarkTowerLayout(origin.offset(x,y,z),rotation);
    }

    static void checkFamily(java.util.function.Predicate<String> registered) {
        for(var id:List.of(BossEncounter.STAGE_TWO,PocketPopulation.IMP,PocketPopulation.BABY))
            if(!registered.test(id))throw new IllegalArgumentException("Missing dark tower family member "+id);
    }

    Spawn boss() { return new Spawn(block(6,28,9),BossEncounter.TOWER_CALLER); }

    List<Spawn> crew(int tier){
        return List.of(
                new Spawn(block(11,11,10),"minecraft:zombie"),
                new Spawn(block(9,33,13),"minecraft:spider"),
                new Spawn(block(12,13,8),"minecraft:spider"),
                new Spawn(block(10,7,8),"minecraft:cave_spider"),
                new Spawn(block(7,22,7),"minecraft:stray"),
                new Spawn(block(14,2,11),"born_in_chaos_v1:skeleton_thrasher_not_despawn"),
                new Spawn(block(8,23,16),"born_in_chaos_v1:bonescaller_not_despawn"),
                new Spawn(block(9,13,10),"minecraft:stray"),
                new Spawn(block(13,12,15),"minecraft:cave_spider"),
                new Spawn(block(10,22,7),"born_in_chaos_v1:bonescaller_not_despawn"),
                boss()).subList(0,DarkSite.residents(tier));
    }
    @Override public boolean matchesEntities(List<Spawn> actual) {
        var expected=Set.copyOf(crew(5));
        return actual.size()==expected.size() && expected.equals(new HashSet<>(actual));
    }

    @Override public BooleanSupplier survey(ServerLevel world,IslandPlan island,int exits) {
        return new DarkTowerRoute(this,island,exits,new DarkTowerProbe(world));
    }
}
