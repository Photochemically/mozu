package dev.expedition.exchange;

import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import static dev.expedition.exchange.Weaves.*;

public final class PartEffects {
    static Job job(ServerPlayer p,ItemStack stack) {
        var copy=stack.copy();
        int max=copy.getMaxDamage();
        return new Job(p.getBlockY(),p.isInWater(),p.level().dimension()!=Level.OVERWORLD,
                max-copy.getDamageValue(),max);
    }
    // Sample once before decoding parts. No world RNG, no durability refund and no extra item writes.
    public static int wear(ItemStack stack,int amount,LivingEntity entity,EquipmentSlot slot) {
        if(amount<=0 || !(entity instanceof ServerPlayer p) || p instanceof FakePlayer || p.isCreative() || p.isSpectator()
                || slot!=EquipmentSlot.MAINHAND || p.getMainHandItem()!=stack || !SilentParts.TOOLS.contains(SilentParts.key(stack))
                || !SilentParts.active())return amount;
        int roll=ThreadLocalRandom.current().nextInt(100);
        int result=amount;
        if(roll<MAX_WORK) {
            var view=SilentParts.inspect(stack,false);
            if(view!=null)result=Weaves.wear(amount,Exchange.loaded.weaves().chance(view.layout(),job(p,stack)),roll);
        }
        GearCheck.worked(p,stack,result<amount);
        return result;
    }
    static Effect hazard(DamageSource source) {
        if(source.is(DamageTypes.CACTUS) || source.is(DamageTypes.SWEET_BERRY_BUSH))return Effect.BRUSH;
        if(source.is(DamageTypes.FALLING_BLOCK) || source.is(DamageTypes.FALLING_ANVIL)
                || source.is(DamageTypes.FALLING_STALACTITE) || source.is(DamageTypes.STALAGMITE))return Effect.DEBRIS;
        if(source.is(DamageTypes.FREEZE))return Effect.COLD;
        if(source.is(DamageTypes.DROWN))return Effect.DROWN;
        if(source.is(DamageTypes.MAGIC) || source.is(DamageTypes.INDIRECT_MAGIC))return Effect.ARCANE;
        if(source.is(DamageTypes.IN_FIRE) || source.is(DamageTypes.ON_FIRE)
                || source.is(DamageTypes.LAVA) || source.is(DamageTypes.HOT_FLOOR))return Effect.HEAT;
        return null;
    }
    @SubscribeEvent public static void resist(LivingHurtEvent event) {
        if(!(event.getEntity() instanceof ServerPlayer p) || p instanceof FakePlayer
                || event.getAmount()<=0)return;
        var effect=hazard(event.getSource());
        if(effect==null)return;
        int best=SilentParts.active()?worn(p).protection(Exchange.loaded.weaves(),effect):0;
        if(LimboField.shore() && LimboGuard.relevant(effect) && !Exchange.loaded.sets().parts().isEmpty()){
            var guard=LimboGuard.read(Exchange.ledger(p));
            if(guard.earned(effect))best=guard.strongest(best,SuitEffects.worn(p,Exchange.loaded.sets()).resolve(),effect);
        }
        if(best>0)event.setAmount(Weaves.damage(event.getAmount(),best));
    }
    static Worn worn(ServerPlayer p) {
        var armor=new java.util.HashMap<Integer,Layout>();
        for(var slot:EquipmentSlot.values()) {
            if(slot.getType()!=EquipmentSlot.Type.ARMOR)continue;
            var piece=p.getItemBySlot(slot);
            if(!SilentParts.ARMOR.get(slot.getIndex()).equals(SilentParts.key(piece)))continue;
            var view=SilentParts.inspect(piece,false);
            if(view!=null)armor.put(slot.getIndex(),view.layout());
        }
        return new Worn(armor);
    }
}
