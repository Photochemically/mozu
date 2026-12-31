package dev.expedition.exchange;

import java.util.*;
import com.simibubi.create.content.logistics.box.PackageItem;
import com.simibubi.create.content.logistics.filter.FilterItemStack;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.items.ItemStackHandler;
import static dev.expedition.exchange.DepotRules.*;
import static dev.expedition.exchange.Exchange.*;

/** Optional Create adapter. Never open a parcel or a carrier to assign a route. */
final class DepotFilters {
    private DepotFilters(){}
    static boolean parcel(ServerPlayer player){
        var stack=player.getMainHandItem();
        if(!PackageItem.isPackage(stack))return false;
        // Match only the four literal addresses. Native Create also understands wildcards.
        var name=PackageItem.getAddress(stack.copy());
        boolean exact=Arrays.stream(Lane.values()).anyMatch(l->l.address.equals(name));
        player.sendSystemMessage(Component.literal(name.isBlank()?"包裹未写地址。":
            exact?"包裹写给「"+name+"」。只核对地址，未查内容或到货。":
            "包裹不是本站的四个固定地址。请检查地址和通配符，未改写包裹。"));
        return true;
    }

    private static ItemStack list(ServerPlayer player,ItemStack copy,List<Good> goods){
        var slots=new ItemStackHandler(18);
        for(int i=0;i<goods.size();i++){
            var s=ForgeGuide.sample(goods.get(i).id());
            if(s.isEmpty() || s.getTag()!=null || s.save(new CompoundTag()).contains("ForgeCaps"))
                throw new IllegalStateException("Unresolved filter example");
            slots.setStackInSlot(i,s);
        }
        var nbt=copy.getOrCreateTag();
        nbt.put("Items",slots.serializeNBT());
        nbt.putBoolean("RespectNBT",true);
        nbt.putBoolean("Blacklist",false);
        // Create trims tags while wrapping. Only pass a detached candidate, never the player's live item.
        var nativeFilter=FilterItemStack.of(copy.copy());
        if(nativeFilter.test(player.level(),new ItemStack(Items.DIRT)))throw new IllegalStateException("Not a whitelist");
        for(int i=0;i<goods.size();i++){
            var s=slots.getStackInSlot(i).copy();
            if(!nativeFilter.test(player.level(),s))throw new IllegalStateException("Missing example");
            s.setHoverName(Component.literal("样本"));
            if(nativeFilter.test(player.level(),s))throw new IllegalStateException("Loose data comparison");
        }
        return copy;
    }
    static int prepare(ServerPlayer p,Lane lane,List<Good> goods){
        if(!DepotDesk.eligible(p) || !JourneyDesk.clearHands(p))return fail(p,"请在生存或冒险模式下关好菜单再配置。");
        var held=p.getMainHandItem();
        var id=SilentParts.key(held);
        boolean address=id.equals("create:package_filter");
        if(!(address || id.equals("create:filter")) || held.getCount()!=1 || held.hasTag() ||
            held.save(new CompoundTag()).contains("ForgeCaps"))
            return fail(p,"请主手单拿一个全新的列表过滤器或包裹过滤器。原有设置、命名和叠放物品不会被覆盖。");
        var result=held.copy();
        if(address){
            result.getOrCreateTag().putString("Address",lane.address);
            if(!(FilterItemStack.of(result.copy()) instanceof FilterItemStack.PackageFilterItemStack filter)
                    || !lane.address.equals(filter.filterString))
                return fail(p,"包裹地址校验失败，未改动。");
        }else result=list(p,result,goods);
        if(p.getMainHandItem()!=held || held.hasTag() || held.getCount()!=1)return fail(p,"手中物品已变化。");
        p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,result);
        p.inventoryMenu.broadcastChanges();
        p.sendSystemMessage(Component.literal(address?"包裹过滤器已填「"+lane.address+"」。发件地址请另用打包机告示牌填写。":
            lane.label+" · 已填 "+goods.size()+" 种样本，匹配附加数据。装到黄铜漏斗，仅接出货桶。"));
        return 1;
    }
}
