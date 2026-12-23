package dev.expedition.bridge.portal;

import dev.expedition.bridge.domain.*;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.registries.ForgeRegistries;
import java.util.*;

/** The original native hurt check still triggers the surge. Bind to the paid opening team only. */
public final class CaravanSurge {
    private CaravanSurge(){}
    static final String KEY="expedition_bridge:caravan_v1";
    public static final String CLOWN="born_in_chaos_v1:zombie_clown_not_despawn";

    public static void bind(Mob mob,PortalRecord portal,boolean leader,int slots){
        var spec=portal.selection().content();
        if(!ExternalSiteBatch.candidate(spec)||!ExternalLoot.caravan(spec.target()))return;
        var state=new CompoundTag();
        state.putUUID("Owner",portal.id());
        state.putUUID("Unit",mob.getUUID());
        state.putBoolean("Leader",leader);
        state.putInt("Slots",slots);
        mob.getPersistentData().put(KEY,state);
    }
    static boolean member(CompoundTag state,UUID portal,UUID unit,boolean leader){
        return state.hasUUID("Owner")&&state.getUUID("Owner").equals(portal)
                &&state.hasUUID("Unit")&&state.getUUID("Unit").equals(unit)
                &&state.contains("Leader",1)&&state.getBoolean("Leader")==leader
                &&state.contains("Slots",3)&&state.getInt("Slots")>=0&&state.getInt("Slots")<2;
    }
    static int allies(int tier,int paid){
        return Math.max(0,Math.min(tier-2,paid-2));
    }
    static boolean available(CompoundTag mechanics,UUID portal,UUID unit){
        if(mechanics.isEmpty())return true;
        return mechanics.hasUUID("Portal")&&mechanics.getUUID("Portal").equals(portal)
                &&mechanics.hasUUID("Unit")&&mechanics.getUUID("Unit").equals(unit)
                &&MechanicState.slots(mechanics)+(mechanics.hasUUID("Guardian")?1:0)<2;
    }
    static void describe(Mob mob,PortalRecord portal,com.google.gson.JsonObject out){
        var state=mob.getPersistentData().getCompound(KEY);
        if(!member(state,portal.id(),mob.getUUID(),true))return;
        out.addProperty("leaderLoaded",true);
        out.addProperty("pulses",state.getInt("Pulses"));
        out.addProperty("lastAllies",state.getInt("LastAllies"));
        out.addProperty("cooldownTicks",Math.max(0,state.getLong("Next")-mob.level().getGameTime()));
    }
    public static boolean intercept(Entity source){
        if(!(source instanceof Mob leader)||!leader.getPersistentData().contains(KEY))return false;
        if(!CLOWN.equals(Objects.toString(ForgeRegistries.ENTITY_TYPES.getKey(leader.getType()),"")))return false;
        // Bound actors that were moved, copied, or lost their pocket never fall through to an unscoped pulse.
        if(!(leader.level() instanceof ServerLevel level)||!leader.isAlive()
                || !TechSupplies.DIMENSION.equals(level.dimension().location().toString()))return true;
        var owner=InstanceSpawnGuard.ownerAt(level,leader.blockPosition());
        var state=leader.getPersistentData().getCompound(KEY);
        if(owner==null||owner.phase()!=PortalRecord.Phase.READY||owner.selection()==null
                ||!member(state,owner.id(),leader.getUUID(),true))return true;
        var spec=owner.selection().content();
        int tier=owner.effectiveTier();
        if(!ExternalSiteBatch.candidate(spec)||!ExternalLoot.caravan(spec.target())||tier<3)return true;
        var cfg=EncounterBudget.configFor(spec,tier);
        int limit=cfg==null?0:allies(tier,cfg.retainedCost());
        var effect=ForgeRegistries.MOB_EFFECTS.getValue(ResourceLocation.parse("born_in_chaos_v1:stimulation"));
        long now=level.getGameTime();
        if(effect==null||limit==0||state.getLong("Next")>now||leader.hasEffect(effect))return true;
        int ticks=100*(tier-2);
        state.putLong("Next",now+400);
        leader.addEffect(new MobEffectInstance(effect,ticks,0,false,true),leader);
        var team=level.getEntitiesOfClass(Monster.class,new AABB(leader.position(),leader.position()).inflate(3.5),
                m->m!=leader&&m.isAlive()&&!m.hasEffect(effect)
                        &&member(m.getPersistentData().getCompound(KEY),owner.id(),m.getUUID(),false)
                        &&available(m.getPersistentData().getCompound(MechanicState.KEY),owner.id(),m.getUUID())
                        &&InstanceSpawnGuard.ownerAt(level,m.blockPosition())==owner);
        team.sort(Comparator.comparingDouble((Monster m)->leader.distanceToSqr(m)).thenComparing(Entity::getUUID));
        int before=limit;
        for(var ally:team) {
            if(ally.addEffect(new MobEffectInstance(effect,ticks,0,false,true),leader)&&--limit==0)break;
        }
        state.putInt("Pulses",state.getInt("Pulses")+1);
        state.putInt("LastAllies",before-limit);
        level.sendParticles(ParticleTypes.HAPPY_VILLAGER,leader.getX(),leader.getEyeY(),leader.getZ(),10,.65,.4,.65,0);
        return true;
    }
}
