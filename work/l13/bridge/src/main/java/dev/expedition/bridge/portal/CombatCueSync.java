package dev.expedition.bridge.portal;

import java.util.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Mob;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.dimdev.dimdoors.world.ModDimensions;

/** Only tracked, paid mobs are indexed. No player/world scans, chunk tickets or saved presentation state. */
public final class CombatCueSync {
    public static final CombatCueSync INSTANCE=new CombatCueSync();
    private static final class Watch {
        final Map<ServerPlayer,CombatCue> last=new IdentityHashMap<>();
        int pulses;
        boolean initial,asleep;
    }
    private final Map<Mob,Watch> watches=new IdentityHashMap<>();
    private CombatCueSync() {}

    @SubscribeEvent public void start(PlayerEvent.StartTracking event) {
        if(!(event.getEntity() instanceof ServerPlayer player) || !(event.getTarget() instanceof Mob mob)
                || !mob.level().dimension().equals(ModDimensions.DUNGEON)
                || !(MechanicState.hasAny(mob) || mob.getTags().contains(MechanicState.GUARDED))
                || !MechanicState.owned(mob) || !CombatCueChannel.supported(player))return;
        var watch=watches.computeIfAbsent(mob,key->new Watch());
        watch.last.put(player,CombatCue.EMPTY);
        watch.initial=true;
    }

    @SubscribeEvent public void stop(PlayerEvent.StopTracking event) {
        if(event.getEntity() instanceof ServerPlayer player && event.getTarget() instanceof Mob mob) {
            var watch=watches.get(mob);
            if(watch!=null) {
                var old=watch.last.remove(player);
                if(old!=null && !old.equals(CombatCue.EMPTY) && player.level()==mob.level()
                        && player.connection.connection.isConnected())
                    CombatCueChannel.send(player,new CombatCueChannel.Update(mob.getId(),mob.getUUID(),CombatCue.EMPTY,0));
                if(watch.last.isEmpty())watches.remove(mob);
            }
        }
    }

    @SubscribeEvent public void leave(EntityLeaveLevelEvent event) {
        if(event.getLevel().isClientSide())return;
        if(event.getEntity() instanceof Mob mob)watches.remove(mob);
        if(event.getEntity() instanceof ServerPlayer player)
            watches.values().removeIf(w->{w.last.remove(player);return w.last.isEmpty();});
    }
    @SubscribeEvent public void stopped(ServerStoppedEvent event) { watches.clear(); }

    void pulse(Mob mob,int signal) {
        var watch=watches.get(mob);
        if(watch!=null)watch.pulses|=signal;
    }

    private static CombatCue read(Mob mob) {
        var view=MechanicView.of(mob);
        var speed=mob.getEffect(MobEffects.MOVEMENT_SPEED);
        boolean raging=view.frenzyTriggered() && speed!=null && speed.getAmplifier()>=1
                && mob.hasEffect(MobEffects.DAMAGE_BOOST);
        boolean guardianPresent=view.guarded() && mob.level() instanceof net.minecraft.server.level.ServerLevel level
                && level.getEntity(view.guardian()) instanceof Mob guardian && MechanicState.protects(guardian,mob);
        return CombatCue.from(view,raging,mob.getHealth()<=mob.getMaxHealth()*0.5f,guardianPresent);
    }

    // Sleeping units can still display paid traits. Update their steady state
    // less often, but never delay first contact, a pulse, wake-up or removal.
    static boolean due(long tick,int id,boolean asleep,boolean urgent){
        return urgent||(tick+id)%(asleep?10:2)==0;
    }

    // MechanicEvents settles cancelled/accepted hits at NORMAL before this projection runs.
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public void flush(TickEvent.ServerTickEvent event) {
        if(event.phase!=TickEvent.Phase.END)return;
        var it=watches.entrySet().iterator();
        while(it.hasNext()) {
            var entry=it.next();
            var mob=entry.getKey();
            var watch=entry.getValue();
            if(mob.isRemoved()) { it.remove(); continue; }
            boolean asleep=FieldWatch.sleeping(mob);
            if(!due(mob.level().getGameTime(),mob.getId(),asleep,watch.initial||watch.pulses!=0
                    ||!mob.isAlive()||watch.asleep!=asleep))continue;
            watch.asleep=asleep;
            CombatCue current=null;
            var viewers=watch.last.entrySet().iterator();
            while(viewers.hasNext()) {
                var observer=viewers.next();
                var player=observer.getKey();
                if(player.isRemoved() || player.level()!=mob.level() || !player.connection.connection.isConnected()) {
                    viewers.remove();
                    continue;
                }
                boolean near=mob.isAlive() && player.distanceToSqr(mob)<=CombatCue.RANGE*CombatCue.RANGE
                        && !mob.isInvisibleTo(player);
                if(near && current==null)current=read(mob);
                var next=near?current:CombatCue.EMPTY;
                int pulse=CombatCue.pulses(watch.pulses,observer.getValue(),near);
                if(CombatCue.shouldSend(observer.getValue(),next,pulse)) {
                    CombatCueChannel.send(player,new CombatCueChannel.Update(mob.getId(),mob.getUUID(),next,pulse));
                    observer.setValue(next);
                }
            }
            watch.initial=false;
            watch.pulses=0;
            if(watch.last.isEmpty() || !mob.isAlive())it.remove();
        }
    }
}
