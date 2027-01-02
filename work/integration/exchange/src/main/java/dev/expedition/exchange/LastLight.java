package dev.expedition.exchange;

import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import net.minecraft.server.level.ServerPlayer;

/** The manager owns the only live instance at a site. No autonomous AI, loot table or chunk save. */
public final class LastLight extends PathfinderMob {
    private static final DeferredRegister<EntityType<?>> TYPES=DeferredRegister.create(ForgeRegistries.ENTITY_TYPES,"expedition_exchange");
    private static final DeferredRegister<Item> ITEMS=DeferredRegister.create(ForgeRegistries.ITEMS,"expedition_exchange");
    public static final RegistryObject<EntityType<LastLight>> TYPE=TYPES.register("last_light",()->
        EntityType.Builder.<LastLight>of(LastLight::new,MobCategory.MISC)
            .sized(1.12f,2.52f).noSave().noSummon().fireImmune().clientTrackingRange(6).updateInterval(1)
            .build("expedition_exchange:last_light"));
    static final RegistryObject<Item> WICK=ITEMS.register("watch_wick",()->
        new Item(new Item.Properties().stacksTo(1).rarity(Rarity.RARE).fireResistant()){
            @Override public void appendHoverText(net.minecraft.world.item.ItemStack stack,Level level,
                    java.util.List<Component> lines,net.minecraft.world.item.TooltipFlag flags){
                lines.add(Component.translatable("item.expedition_exchange.watch_wick.hint"));
            }
        });
    static void register(IEventBus bus){
        TYPES.register(bus);
        ITEMS.register(bus);
        bus.addListener(LastLight::attributes);
    }
    private static void attributes(EntityAttributeCreationEvent e){
        e.put(TYPE.get(),createMobAttributes().add(Attributes.MAX_HEALTH,84)
            .add(Attributes.KNOCKBACK_RESISTANCE,1).add(Attributes.MOVEMENT_SPEED,0).build());
    }
    private static final EntityDataAccessor<Integer> POSE=SynchedEntityData.defineId(LastLight.class,EntityDataSerializers.INT);
    LightCourt.Battle battle;
    boolean fallen;
    private boolean dropped;
    private UUID striking;
    private LastLight(EntityType<? extends LastLight> type,Level level){
        super(type,level);
        setNoAi(true);setNoGravity(true);setSilent(true);
        setPersistenceRequired();
    }
    @Override protected void defineSynchedData(){super.defineSynchedData();entityData.define(POSE,0);}
    public int signal(){return entityData.get(POSE);}
    void pose(int value){if(signal()!=value)entityData.set(POSE,value);}
    @Override public boolean isPushable(){return false;}
    @Override protected void pushEntities(){}
    @Override public boolean canChangeDimensions(){return false;}
    @Override protected boolean canRide(Entity other){return false;}
    @Override public boolean canBeLeashed(Player player){return false;}
    @Override public boolean canBeAffected(MobEffectInstance effect){return false;}
    @Override public boolean shouldBeSaved(){return false;}
    @Override public boolean hurt(DamageSource source,float damage){
        if(level().isClientSide || !(source.getEntity() instanceof ServerPlayer p) || p instanceof FakePlayer
                || battle==null || fallen || striking!=null || !battle.mayHurt(p) || !(damage>0) || !Float.isFinite(damage))return false;
        var direct=source.getDirectEntity();
        if(direct!=p && (!(direct instanceof Projectile shot) || shot.getOwner()!=p))return false;
        striking=p.getUUID();
        try{return super.hurt(source,damage);}
        finally{striking=null;}
    }
    @Override public void setHealth(float amount){
        // Even a lethal critical hit must leave time for the lantern to open.
        super.setHealth(battle!=null && striking!=null?battle.fight.damageFloor(amount,getMaxHealth()):amount);
    }
    @Override public void die(DamageSource source){
        if(!level().isClientSide && (battle==null || striking==null || source.getEntity()==null ||
                !striking.equals(source.getEntity().getUUID())))return;
        super.die(source);
        if(level().isClientSide)return;
        // Forge can cancel LivingDeathEvent before dead or loot are set.
        if(!dead){if(getHealth()<=0)setHealth(1);return;}
        if(!fallen && battle!=null && isDeadOrDying()){
            fallen=true;
            battle.victory();
        }
    }
    boolean offer(){
        if(dropped || !dead || striking==null || battle==null || !battle.fight.member(striking))return false;
        dropped=true;
        return true;
    }
    @Override public void travel(Vec3 move){setDeltaMovement(Vec3.ZERO);}
}
