package dev.expedition.bridge.content.wda;

import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.trading.MerchantOffers;

/** Reading AbstractVillager.getOffers or saving the villager would roll its first offers. */
public interface FieldOffers {
    String RESIDENT="expedition_bridge.field_resident";
    String REFILLS="expedition_bridge.field_refills";
    String LAST="expedition_bridge.field_last_refill";
    MerchantOffers expedition$existingOffers();

    static int used(Villager resident){
        if(!resident.getTags().contains(RESIDENT))return -1;
        var offers=((FieldOffers)resident).expedition$existingOffers();
        return offers==null?-1:offers.stream().mapToInt(o->o.getUses()).sum();
    }
    static void refilled(Villager resident,int before){
        if(before<=0||used(resident)!=0||resident.level().isClientSide())return;
        var tag=resident.getPersistentData();
        int n=tag.getInt(REFILLS);
        if(n>=0 && n<Integer.MAX_VALUE)tag.putInt(REFILLS,n+1);
        tag.putLong(LAST,resident.level().getGameTime());
    }
}
