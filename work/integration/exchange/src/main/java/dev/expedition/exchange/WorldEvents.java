package dev.expedition.exchange;

import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.event.entity.living.MobSpawnEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import static dev.expedition.exchange.WorldChapter.Mark;

/** World milestones are facts. No payout list, personal counters or forced ordering. */
public final class WorldEvents {
    static WorldChapter get(MinecraftServer server){
        return server.overworld().getDataStorage().computeIfAbsent(WorldChapter::read,WorldChapter::new,WorldChapter.FILE);
    }
    static void victory(MinecraftServer server,Mark mark){
        if(get(server).win(mark)){
            var line=Component.literal(mark.omen).withStyle(ChatFormatting.LIGHT_PURPLE);
            line.append(Exchange.action("世界变化","boss"));
            server.getPlayerList().broadcastSystemMessage(line,false);
        }
    }
    // The fight, not a dying summoned dragon, owns the exit portal and the saved victory.
    private static void dragon(MinecraftServer server,boolean silent){
        var end=server.getLevel(Level.END);
        if(end==null || end.getDragonFight()==null || !end.getDragonFight().hasPreviouslyKilledDragon())return;
        if(silent)get(server).win(Mark.END);
        else if(!get(server).has(Mark.END))victory(server,Mark.END);
    }
    @SubscribeEvent public static void start(ServerStartedEvent event){dragon(event.getServer(),true);}
    @SubscribeEvent public static void tick(TickEvent.ServerTickEvent event){
        if(event.phase==TickEvent.Phase.END && event.getServer().getTickCount()%100==0)dragon(event.getServer(),false);
    }
    @SubscribeEvent public static void login(PlayerEvent.PlayerLoggedInEvent event){
        if(event.getEntity() instanceof ServerPlayer p && !(p instanceof FakePlayer) && LimboTrial.pastVictory(p))
            get(p.server).win(Mark.NAME);
    }
    private static boolean real(Entity killer){
        return killer instanceof ServerPlayer p && !(p instanceof FakePlayer) && !p.isSpectator() && !p.isCreative();
    }
    @SubscribeEvent public static void removed(EntityLeaveLevelEvent event){
        if(!(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof Mob mob)
                || mob.getRemovalReason()!=Entity.RemovalReason.KILLED || !mob.isDeadOrDying())return;
        var type=mob.getType();
        if(type!=EntityType.ELDER_GUARDIAN && type!=EntityType.WITHER)return;
        var dim=level.dimension();
        var mark=WorldRules.boss(type==EntityType.ELDER_GUARDIAN,dim==Level.OVERWORLD,
            dim==Level.NETHER || dim==Level.END,real(mob.getKillCredit()));
        if(mark!=null)victory(level.getServer(),mark);
    }
    static void meal(ServerPlayer p,FieldRation r){
        var bonus=WorldRules.bonus(r,get(p.server));
        if(bonus==null)return;
        MobEffect effect=switch(bonus.mark()){
            case SEA -> MobEffects.NIGHT_VISION;
            case ASH -> MobEffects.DAMAGE_RESISTANCE;
            case NAME -> MobEffects.DIG_SPEED;
            case END -> MobEffects.MOVEMENT_SPEED;
        };
        grant(p,effect,bonus.seconds());
    }
    private static boolean grant(ServerPlayer p,MobEffect type,int seconds){
        var old=p.getEffect(type);
        if(old!=null && !WorldRules.improves(old.getAmplifier(),old.getDuration(),seconds))return false;
        return p.addEffect(new MobEffectInstance(type,seconds*20,0,false,false,true));
    }

    // No on-load rolls, retroactive tagging, persistent named mobs or spawn count increases.
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void spawn(MobSpawnEvent.FinalizeSpawn event){
        if(event.getSpawnType()!=MobSpawnType.NATURAL || !(event.getEntity() instanceof EnderMan mob)
                || mob.getType()!=EntityType.ENDERMAN || mob.isSpawnCancelled() || mob.hasCustomName()
                || event.getSpawner()!=null || !(event.getLevel() instanceof ServerLevel level)
                || level.dimension()!=Level.END || !level.getServer().isSameThread())return;
        var state=get(level.getServer());
        if(!state.has(Mark.END) || !state.outer(mob.getX(),mob.getZ(),mob.getRandom().nextInt(24))
                || !WorldRules.mark(mob.getPersistentData()))return;
        mob.setCustomName(Component.literal("残照").withStyle(ChatFormatting.LIGHT_PURPLE));
        mob.setCustomNameVisible(true);
    }
    private static boolean echo(Entity entity){
        return entity.getType()==EntityType.ENDERMAN && entity.level() instanceof ServerLevel level
            && level.dimension()==Level.END && WorldRules.shade(entity.getPersistentData()) && get(level.getServer()).has(Mark.END);
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void vanish(LivingDamageEvent event){
        var mob=event.getEntity();
        if(!echo(mob) || !WorldRules.fade(mob.getPersistentData(),mob.getHealth(),mob.getMaxHealth(),event.getAmount()))return;
        var level=(ServerLevel)mob.level();
        level.sendParticles(ParticleTypes.REVERSE_PORTAL,mob.getX(),mob.getY()+1,mob.getZ(),35,.35,.7,.35,.03);
        if(!mob.hasEffect(MobEffects.INVISIBILITY))mob.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY,60,0,false,false));
    }
    private static ItemStack relic(){
        var item=new ItemStack(Items.ECHO_SHARD);
        item.getOrCreateTag().putBoolean(WorldRules.RELIC,true);
        item.setHoverName(Component.literal("失重的余响").withStyle(ChatFormatting.LIGHT_PURPLE));
        var lore=new ListTag();
        for(String text:new String[]{"对空使用 · 缓降 10 秒、速度 8 秒","冷却 45 秒，海与灰共鸣后 25 秒","用作普通回响碎片合成会消耗遗物"})
            lore.add(StringTag.valueOf(Component.Serializer.toJson(Component.literal(text).withStyle(ChatFormatting.GRAY))));
        item.getOrCreateTagElement("display").put("Lore",lore);
        return item;
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void drops(LivingDropsEvent event){
        var mob=event.getEntity();
        if(!echo(mob) || !real(event.getSource().getEntity()) || !event.isRecentlyHit()
                || !mob.level().getGameRules().getBoolean(GameRules.RULE_DOMOBLOOT)
                || !WorldRules.take(mob.getPersistentData()))return;
        var item=new ItemEntity(mob.level(),mob.getX(),mob.getY(),mob.getZ(),relic());
        item.setDefaultPickUpDelay();
        event.getDrops().add(item);
    }
    @SubscribeEvent(priority=EventPriority.LOW)
    public static void use(PlayerInteractEvent.RightClickItem event){
        if(!(event.getEntity() instanceof ServerPlayer p) || p instanceof FakePlayer || !p.isAlive() || p.isSpectator())return;
        if(event.getHand()!=net.minecraft.world.InteractionHand.MAIN_HAND)return;
        var item=event.getItemStack();
        WorldRules.Power power;
        if(item.is(Items.HEART_OF_THE_SEA))power=WorldRules.Power.TIDE;
        else if(item.is(Items.NETHER_STAR))power=WorldRules.Power.CINDER;
        else if(item.is(Items.ECHO_SHARD) && WorldRules.relic(item.getTag()))power=WorldRules.Power.DRIFT;
        else return;
        if(p.getCooldowns().isOnCooldown(item.getItem()))return;
        var state=get(p.server);
        if(!power.available(state,p.isShiftKeyDown(),p.isUnderWater(),p.isOnFire()))return;
        boolean changed=switch(power){
            case TIDE -> grant(p,MobEffects.DOLPHINS_GRACE,8);
            case CINDER -> {
                p.clearFire();
                grant(p,MobEffects.FIRE_RESISTANCE,5);
                yield true;
            }
            // Both benefits are attempted even if the first one succeeded.
            case DRIFT -> grant(p,MobEffects.SLOW_FALLING,10) | grant(p,MobEffects.MOVEMENT_SPEED,8);
        };
        if(!changed)return;
        p.getCooldowns().addCooldown(item.getItem(),power.delay(state)*20);
        var particle=switch(power){
            case TIDE -> ParticleTypes.BUBBLE;
            case CINDER -> ParticleTypes.SMOKE;
            case DRIFT -> ParticleTypes.REVERSE_PORTAL;
        };
        p.serverLevel().sendParticles(particle,p.getX(),p.getY()+.3,p.getZ(),20,.35,.1,.35,.02);
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);
    }
}
