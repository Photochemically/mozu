package dev.expedition.exchange;

import java.util.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.ModList;
import static dev.expedition.exchange.FieldKits.*;

/** All optional API call sites stay behind mod checks. Never inspect cosmetic stacks or change NBT. */
final class FieldWear {
    static boolean available(){
        return !Exchange.loaded.field().modes().isEmpty() && ModList.get().isLoaded("curios")
            && ModList.get().isLoaded("enigmaticlegacy");
    }
    static boolean known(String id){
        return BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse(id));
    }
    static boolean enabled(Mode m){
        return available() && known(m.item) && Curios.enabled(m);
    }
    static int supported(FieldKits field){
        int ready=0;
        for(var mode:field.modes())if(enabled(mode)&&mode.heads.stream().allMatch(FieldWear::known))ready++;
        return ready;
    }
    private static boolean intact(ItemStack stack){
        return !stack.isEmpty() && stack.getCount()==1 && (!stack.isDamageableItem() || stack.getDamageValue()<stack.getMaxDamage());
    }
    static boolean usable(ItemStack stack){
        return SilentParts.key(stack).equals("silentgear:helmet")?SilentParts.soundHelmet(stack):intact(stack);
    }
    static Worn read(ServerPlayer p){
        return read(p,p.getItemBySlot(EquipmentSlot.HEAD));
    }
    static Worn read(ServerPlayer p,ItemStack head){
        Worn worn=new Worn();
        if(!available())return worn;
        if(!head.isEmpty()){
            var id=SilentParts.key(head);
            if(Exchange.loaded.field().modes().stream().anyMatch(m->m.heads.contains(id)))worn.equip("helmet",id,usable(head));
        }
        Curios.read(p,worn);
        return worn;
    }
    private static final class Curios {
        static boolean enabled(Mode m){
            return com.aizistral.enigmaticlegacy.config.OmniconfigHandler.isItemEnabled(
                BuiltInRegistries.ITEM.get(ResourceLocation.parse(m.item)));
        }
        static void read(ServerPlayer p,Worn worn){
            top.theillusivec4.curios.api.CuriosApi.getCuriosInventory(p).ifPresent(inv->{
                var stacks=inv.getCurios();
                for(String key:List.of("head","charm","spellstone","ring")){
                    var entry=stacks.get(key);
                    if(entry==null)continue;
                    var equipment=entry.getStacks();
                    for(int i=0;i<Math.min(64,equipment.getSlots());i++){
                        ItemStack live=equipment.getStackInSlot(i);
                        if(live.isEmpty() || !RepairWatch.safe(live))continue;
                        var stack=live.copy();
                        if(!intact(stack))continue;
                        String id=SilentParts.key(stack);
                        if(key.equals("head")){
                            if(id.equals("create:goggles"))worn.equip(key,id,true);
                            continue;
                        }
                        for(var m:Exchange.loaded.field().modes())if(m.slot.equals(key)&&m.item.equals(id)&&enabled(m)){
                            worn.equip(key,id,true);break;
                        }
                    }
                }
            });
        }
    }
}
