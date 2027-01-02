package dev.expedition.exchange;

import java.util.Map;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.ModList;
import static dev.expedition.exchange.CounterBeat.Paths;

/** No class selection. Reuse the same slot, wear and family rules as the suit passives. */
final class CounterKit {
    private CounterKit(){}
    static Paths resolve(ArmorSets.Result suit,int protectedPieces,boolean gem){
        boolean steel=false,spell=gem || protectedPieces>=2;
        for(var f:ArmorSets.Family.values())if(suit.count(f)>=2){
            if(f.tech)steel=true;
            else if(suit.ready().contains(f))spell=true;
        }
        return new Paths(steel,spell);
    }
    static boolean protection(Map<String,Integer> levels){
        return levels!=null && levels.getOrDefault("minecraft:protection",0)>=2;
    }
    static boolean serviceable(int count,int wear,int limit){
        return count==1 && wear>=0 && wear<limit;
    }
    private static final class Socket {
        static boolean valid(ItemStack stack){
            if(!dev.shadowsoffire.apotheosis.Apotheosis.enableAdventure)return false;
            var copy=stack.copy();
            int size=dev.shadowsoffire.apotheosis.adventure.socket.SocketHelper.getSockets(copy);
            return size>0 && size<=256 && dev.shadowsoffire.apotheosis.adventure.socket.SocketHelper
                .getGems(copy).streamValidGems().findAny().isPresent();
        }
    }
    static Paths worn(ServerPlayer p){
        int count=0;
        boolean gem=false;
        for(var slot:EquipmentSlot.values()){
            if(!slot.isArmor())continue;
            var stack=p.getItemBySlot(slot);
            if(!(stack.getItem() instanceof ArmorItem armor) || armor.getEquipmentSlot()!=slot || !stack.hasTag()
                    || !serviceable(stack.getCount(),stack.getDamageValue(),stack.getMaxDamage()))continue;
            var tag=stack.getTag();
            var levels=ArmorTags.read(tag);
            if(levels==null)continue;
            if(protection(levels))count++;
            if(!gem && EnhancementSafety.gems(tag.get("affix_data"))==EnhancementSafety.State.INLAID
                    && ModList.get().isLoaded("apotheosis")){
                try{gem=Socket.valid(stack);}
                catch(RuntimeException | LinkageError unavailable){ /* retain the enchantment and suit routes */ }
            }
        }
        return resolve(SuitEffects.worn(p,Exchange.loaded.sets()).resolve(),count,gem);
    }
}
