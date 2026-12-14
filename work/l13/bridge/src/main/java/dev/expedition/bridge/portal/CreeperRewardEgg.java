package dev.expedition.bridge.portal;

import dev.expedition.bridge.domain.SpecialMobCompat;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.Level;

import java.util.UUID;

/** A reward may leave its pocket with its player. Never treat an untamed hatch as a free pet. */
public final class CreeperRewardEgg {
    private static final String KEY="expedition_bridge:creeper_reward";
    private CreeperRewardEgg() {}

    public static void mark(Entity egg,Entity parent,Entity player) {
        if(!(player instanceof ServerPlayer) || !(parent instanceof Mob root) || !SpecialMobFamily.isRoot(root))return;
        var state=SpecialMobFamily.state(root);
        if(!SpecialMobCompat.MUTANT_CREEPER.equals(state.getString("Root")))return;
        var reward=new CompoundTag();
        reward.putUUID("Owner",player.getUUID());
        reward.putUUID("Family",root.getUUID());
        if(state.hasUUID("Portal"))reward.putUUID("Portal",state.getUUID("Portal"));
        egg.getPersistentData().put(KEY,reward);
    }

    public static boolean marked(Entity egg) {
        return egg.getPersistentData().contains(KEY);
    }

    static boolean matches(CompoundTag reward,boolean tame,UUID owner) {
        return tame && reward.hasUUID("Family") && reward.hasUUID("Portal")
                && reward.hasUUID("Owner") && reward.getUUID("Owner").equals(owner);
    }

    public static boolean admit(Level level,Entity egg,Entity child) {
        if(!(level instanceof ServerLevel server) || egg.level()!=server || egg.isRemoved()
                || !(child instanceof TamableAnimal pet) || child.level()!=server
                || !SpecialMobCompat.CREEPER_MINION.equals(BuiltInRegistries.ENTITY_TYPE.getKey(child.getType()).toString()))
            return false;
        var reward=egg.getPersistentData().getCompound(KEY);
        if(!matches(reward,pet.isTame(),pet.getOwnerUUID()) || !server.addFreshEntity(pet))return false;
        if(!SpecialMobEvents.present(server,pet) || !matches(reward,pet.isTame(),pet.getOwnerUUID())) {
            if(!pet.isRemoved())pet.discard();
            return false;
        }
        return true;
    }
}
