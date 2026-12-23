package dev.expedition.bridge.portal;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.eventbus.api.EventPriority;

/** Persist the actual guards, sleeping only their AI until approached. No new entities on chunk load. */
public final class FieldWatch {
    private static final String WAITING="expedition_field_waiting_v1";
    public static void stage(Mob mob){
        if(!mob.isNoAi() && mob.addTag(WAITING))mob.setNoAi(true);
    }
    private static void awaken(Mob mob){
        if(mob.removeTag(WAITING))mob.setNoAi(false);
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public void near(LivingEvent.LivingTickEvent event){
        if(event.getEntity() instanceof Mob mob && mob.level() instanceof ServerLevel world
                && mob.getTags().contains(WAITING) && (mob.tickCount+mob.getId())%5==0
                && world.players().stream().anyMatch(p->p.isAlive()&&!p.isSpectator()&&p.distanceToSqr(mob)<=28*28))
            awaken(mob);
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public void hit(LivingHurtEvent event){
        if(event.getEntity() instanceof Mob mob && mob.level() instanceof ServerLevel && mob.getTags().contains(WAITING))
            awaken(mob);
    }
}
