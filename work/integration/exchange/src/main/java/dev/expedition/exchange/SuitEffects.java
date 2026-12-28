package dev.expedition.exchange;

import java.nio.charset.StandardCharsets;
import java.util.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.ForgeMod;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.OnDatapackSyncEvent;
import net.minecraftforge.event.entity.living.*;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import static dev.expedition.exchange.ArmorSets.*;
import static dev.expedition.exchange.ArmorSets.Family.*;

/** Server authority. No tick listener, player cache or serialized bonuses. */
public final class SuitEffects {
    private SuitEffects() {}
    static Slot slot(EquipmentSlot slot) {
        return switch(slot) {
            case HEAD -> Slot.HEAD;
            case CHEST -> Slot.CHEST;
            case LEGS -> Slot.LEGS;
            case FEET -> Slot.FEET;
            default -> null;
        };
    }

    static Piece piece(ArmorSets rules,EquipmentSlot where,ItemStack stack) {
        if(stack.isEmpty() || !(stack.getItem() instanceof ArmorItem armor) || armor.getEquipmentSlot()!=where)return null;
        String key=BuiltInRegistries.ITEM.getKey(armor).toString();
        if(!rules.parts().containsKey(key))return null;
        return rules.piece(key,slot(where),stack.getCount(),stack.getDamageValue(),stack.getMaxDamage(),stack.getTag());
    }

    private static final List<EquipmentSlot> SLOTS=List.of(EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET);
    static Outfit worn(ServerPlayer player,ArmorSets rules) {
        var entries=new EnumMap<Slot,Piece>(Slot.class);
        if(!(player instanceof FakePlayer) && !rules.parts().isEmpty())for(var where:SLOTS) {
            var found=piece(rules,where,player.getItemBySlot(where));
            if(found!=null)entries.put(slot(where),found);
        }
        return new Outfit(entries);
    }

    static long supported(ArmorSets rules) {
        return rules.parts().entrySet().stream().filter(e->{
            var stack=Exchange.stack(new Catalog.Bundle(e.getKey(),1));
            return stack.getItem() instanceof ArmorItem armor &&
                    e.getValue().equals(Optional.ofNullable(piece(rules,armor.getEquipmentSlot(),stack))
                        .map(Piece::part).orElse(null));
        }).count();
    }

    private record Bonus(Family family,String name,UUID id,AttributeModifier.Operation operation) {
        Bonus(Family family,AttributeModifier.Operation operation) {
            this(family,"expedition_exchange.set."+family.name(),
                UUID.nameUUIDFromBytes(("expedition_exchange.set."+family.name()).getBytes(StandardCharsets.UTF_8)),operation);
        }
    }
    private static final List<Bonus> PASSIVES=List.of(
        new Bonus(STEEL,AttributeModifier.Operation.ADDITION),
        new Bonus(FARADAY,AttributeModifier.Operation.ADDITION),
        new Bonus(COPPER,AttributeModifier.Operation.MULTIPLY_BASE),
        new Bonus(THREAD,AttributeModifier.Operation.MULTIPLY_BASE),
        new Bonus(ETHERIUM,AttributeModifier.Operation.ADDITION));

    static Attribute type(Family family) {
        return switch(family) {
            case STEEL -> Attributes.KNOCKBACK_RESISTANCE;
            case FARADAY -> ForgeMod.BLOCK_REACH.get();
            case COPPER -> ForgeMod.SWIM_SPEED.get();
            case THREAD -> Attributes.MOVEMENT_SPEED;
            case ETHERIUM -> Attributes.ARMOR_TOUGHNESS;
            default -> throw new IllegalArgumentException("Not a passive attribute");
        };
    }

    // Refresh in place only when a value actually changed. Never clear the whole attribute.
    static boolean reconcile(Result result,java.util.function.Function<Family,AttributeInstance> attributes,boolean write) {
        boolean ok=true;
        for(var b:PASSIVES) {
            var stat=attributes.apply(b.family);
            double amount=result.power(b.family)/(b.family==ETHERIUM?1.0:100.0);
            if(stat==null){ if(amount!=0)ok=false; continue; }
            var old=stat.getModifier(b.id);
            if(old!=null) {
                if(!b.name.equals(old.getName()) || old.getOperation()!=b.operation){ok=false; continue;}
                if(amount!=0 && old.getAmount()==amount)continue;
                if(!write)return false;
                stat.removeModifier(old);
            }
            if(!write && amount!=0)return false;
            if(amount!=0)stat.addTransientModifier(new AttributeModifier(b.id,b.name,amount,b.operation));
        }
        return ok;
    }

    static boolean consistent(ServerPlayer player,ArmorSets rules) {
        return reconcile(worn(player,rules).resolve(),f->player.getAttribute(type(f)),false);
    }

    static boolean refresh(ServerPlayer player) {
        if(player instanceof FakePlayer)return false;
        var state=worn(player,Exchange.loaded.sets()).resolve();
        return reconcile(state,f->player.getAttribute(type(f)),true);
    }
    @SubscribeEvent public static void changed(LivingEquipmentChangeEvent event) {
        if(event.getEntity() instanceof ServerPlayer p && event.getSlot().isArmor())refresh(p);
    }
    @SubscribeEvent public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if(event.getEntity() instanceof ServerPlayer p)refresh(p);
    }
    @SubscribeEvent public static void respawn(PlayerEvent.PlayerRespawnEvent event) {
        if(event.getEntity() instanceof ServerPlayer p)refresh(p);
    }
    @SubscribeEvent public static void travel(PlayerEvent.PlayerChangedDimensionEvent event) {
        if(event.getEntity() instanceof ServerPlayer p)refresh(p);
    }
    @SubscribeEvent public static void sync(OnDatapackSyncEvent event) {
        // A global /reload also removes bonuses for a disabled or malformed table.
        if(event.getPlayer()==null)event.getPlayerList().getPlayers().forEach(SuitEffects::refresh);
    }

    @SubscribeEvent public static void fall(LivingFallEvent event) {
        if(!(event.getEntity() instanceof ServerPlayer p) || p instanceof FakePlayer || event.getDistance()<=0)return;
        var rules=Exchange.loaded.sets();
        if(rules.parts().isEmpty())return;
        var state=worn(p,rules).resolve();
        if(state.power(REALITY)>0)event.setDistance(state.fallDistance(event.getDistance()));
    }
    @SubscribeEvent public static void heat(LivingHurtEvent event) {
        if(!(event.getEntity() instanceof ServerPlayer p) || p instanceof FakePlayer || event.getAmount()<=0)return;
        var source=event.getSource();
        if(!source.is(DamageTypes.IN_FIRE) && !source.is(DamageTypes.ON_FIRE)
                && !source.is(DamageTypes.LAVA) && !source.is(DamageTypes.HOT_FLOOR))return;
        var rules=Exchange.loaded.sets();
        if(rules.parts().isEmpty())return;
        var state=worn(p,rules).resolve();
        if(state.power(NETHERITE)>0)event.setAmount(state.heatDamage(event.getAmount()));
    }
}
