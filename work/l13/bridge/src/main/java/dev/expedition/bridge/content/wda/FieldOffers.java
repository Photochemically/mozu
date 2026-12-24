package dev.expedition.bridge.content.wda;

import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.item.trading.MerchantOffer;
import dev.expedition.bridge.worldgen.FarmSite;

/** Reading AbstractVillager.getOffers or saving the villager would roll its first offers. */
public interface FieldOffers {
    String RESIDENT="expedition_bridge.field_resident";
    String NATIVE="expedition_bridge.wda_villager";
    String PORTAL="expedition_bridge:resident_portal", RUN="expedition_bridge:resident_run";
    String REFILLS="expedition_bridge.field_refills";
    String LAST="expedition_bridge.field_last_refill";
    String TRADES="expedition_bridge.field_trades";
    String LAST_TRADE="expedition_bridge.field_last_trade";
    MerchantOffers expedition$existingOffers();

    static boolean tracked(Villager resident){
        return resident.getTags().contains(RESIDENT)||resident.getTags().contains(NATIVE)
                &&resident.getPersistentData().hasUUID(PORTAL)&&resident.getPersistentData().hasUUID(RUN)
                ||resident.getTags().contains(FarmSite.FARMER)
                &&FarmSite.read(resident.getPersistentData())!=null;
    }
    static void traded(Villager resident,MerchantOffer trade){
        if(!tracked(resident)||resident.level().isClientSide()||trade.getUses()<=0)return;
        var tag=resident.getPersistentData();
        int n=tag.getInt(TRADES);
        if(n>=0&&n<Integer.MAX_VALUE)tag.putInt(TRADES,n+1);
        tag.putLong(LAST_TRADE,resident.level().getGameTime());
        if(resident.getTags().contains(NATIVE))ResidentInspection.rememberJob(resident,LAST_TRADE);
    }
    static int used(Villager resident){
        if(!tracked(resident))return -1;
        var offers=((FieldOffers)resident).expedition$existingOffers();
        return offers==null?-1:offers.stream().mapToInt(o->o.getUses()).sum();
    }
    static void refilled(Villager resident,int before){
        if(before<=0||used(resident)!=0||resident.level().isClientSide())return;
        var tag=resident.getPersistentData();
        int n=tag.getInt(REFILLS);
        if(n>=0 && n<Integer.MAX_VALUE)tag.putInt(REFILLS,n+1);
        tag.putLong(LAST,resident.level().getGameTime());
        if(resident.getTags().contains(NATIVE))ResidentInspection.rememberJob(resident,LAST);
    }
}
