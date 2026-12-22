package dev.expedition.bridge.city;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.level.*;

/** Exact creation sites only. No broad hook on all addFreshEntity calls. */
public final class CityDirect {
    static final String MINION="mutantmonsters:creeper_minion";
    private CityDirect(){}
    public static boolean natural(LevelAccessor access,Mob mob){
        return !(access instanceof ServerLevel level)||CitySpawnGuard.direct(level,mob,"APOTH_NATURAL",null);
    }
    public static boolean support(ServerLevelAccessor access,Entity entity,Mob parent){
        if(access instanceof ServerLevel level&&entity instanceof Mob mob&&parent.level()==level)
            CitySpawnGuard.direct(level,mob,"APOTH_SUPPORT",parent);
        return access.addFreshEntity(entity);
    }
    public static boolean infestation(ServerLevel level,Entity entity){
        if(entity instanceof net.minecraft.world.entity.monster.Silverfish child)
            CitySpawnGuard.direct(level,child,"INFESTED_BLOCK",null);
        return level.addFreshEntity(entity);
    }
    public static boolean split(Level world,Entity entity){
        if(world instanceof ServerLevel level&&entity instanceof Slime slime)
            CitySpawnGuard.direct(level,slime,"SLIME_SPLIT",null);
        return world.addFreshEntity(entity);
    }
    public static boolean minion(Level world,Mob root,Entity entity){
        if(world instanceof ServerLevel level&&entity instanceof TamableAnimal child&&!child.isTame()
                &&root!=null&&root.level()==level&&MINION.equals(CitySpawnGuard.id(child))
                &&"mutantmonsters:mutant_creeper".equals(CitySpawnGuard.id(root)))
            CitySpawnGuard.direct(level,child,"MUTANT_MINION",root);
        return world.addFreshEntity(entity);
    }
}
