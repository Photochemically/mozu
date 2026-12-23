package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import dev.expedition.bridge.domain.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.vehicle.MinecartChest;
import net.minecraft.world.item.*;

/** No delayed table, no first-open listener. The one funded manifest travels as ordinary inventory. */
final class MiningCart {
    private static final String KEY="expedition_bridge:mine_cart_v1";
    static UUID id(UUID portal){return UUID.nameUUIDFromBytes(("expedition_bridge:mine/"+portal).getBytes(StandardCharsets.UTF_8));}
    private static List<ItemStack> load(MiningSite.Supplies s){
        return List.of(new ItemStack(Items.RAIL,s.rails()),new ItemStack(Items.POWERED_RAIL,s.powered()),
                new ItemStack(Items.TORCH,s.torches()),new ItemStack(Items.BREAD,s.bread()));
    }
    static void place(ServerLevel level,PortalRecord portal,BlockPos pos,MiningSite.Supplies stock){
        if(portal.phase()!=PortalRecord.Phase.GENERATING||!MiningSite.selected(portal.selection().content())
                ||!portal.destination().bounds().contains(pos.getX(),pos.getY(),pos.getZ())
                ||!level.getBlockState(pos).isAir()||level.getEntity(id(portal.id()))!=null)
            throw new IllegalStateException("Invalid mine cart reservation");
        if(!level.setBlock(pos,MineRails.siding(),2|16)||!MineRails.matches(level.getBlockState(pos),false))
            throw new IllegalStateException("Mine siding unavailable");
        var cart=new MinecartChest(level,pos.getX()+.5,pos.getY()+.0625,pos.getZ()+.5);
        cart.setUUID(id(portal.id()));
        var manifest=new CompoundTag();
        manifest.putUUID("Portal",portal.id());manifest.putLong("Berth",pos.asLong());
        cart.getPersistentData().put(KEY,manifest);
        var cargo=load(stock);
        for(int i=0;i<cargo.size();i++)if(!cargo.get(i).isEmpty())cart.setItem(i,cargo.get(i).copy());
        if(!level.addFreshEntity(cart)||!cart.isAlive()||cart.getLootTable()!=null||!matches(cart,cargo))
            throw new IllegalStateException("Failed to place funded supply cart");
    }
    private static boolean matches(MinecartChest cart,List<ItemStack> cargo){
        for(int i=0;i<cart.getContainerSize();i++){
            if(!ItemStack.matches(cart.getItem(i),i<cargo.size()?cargo.get(i):ItemStack.EMPTY))return false;
        }
        return true;
    }
    // No chunk tickets, no inventory read for an unknown cart or an unresolved loot table.
    static void observe(JsonObject loot,ServerLevel level,PortalRecord portal){
        if(!loot.has("mining")||!MiningSite.selected(portal.selection().content()))return;
        var view=new JsonObject();loot.add("mineCart",view);
        var entity=level.getEntity(id(portal.id()));
        if(entity==null){view.addProperty("state","not_loaded_or_removed");return;}
        var bounds=portal.destination().bounds();var p=entity.blockPosition();
        if(!(entity instanceof MinecartChest cart)||!cart.isAlive()||cart.getLootTable()!=null
                ||!bounds.contains(p.getX(),p.getY(),p.getZ())){
            view.addProperty("state","outside_or_changed");return;
        }
        var data=cart.getPersistentData().getCompound(KEY);
        if(!data.hasUUID("Portal")||!data.getUUID("Portal").equals(portal.id())||!data.contains("Berth",4)){
            view.addProperty("state","identity_mismatch");return;
        }
        var stock=loot.getAsJsonObject("mining");
        var cargo=MiningSite.supplies(portal.effectiveTier(),stock.get("ironOre").getAsInt(),stock.get("coalOre").getAsInt());
        view.addProperty("state","loaded");
        view.addProperty("x",p.getX());view.addProperty("y",p.getY());view.addProperty("z",p.getZ());
        var home=BlockPos.of(data.getLong("Berth"));
        var berth=new JsonArray();berth.add(home.getX());berth.add(home.getY());berth.add(home.getZ());
        view.add("berth",berth);
        view.addProperty("atBerth",p.equals(home));
        view.addProperty("originalContents",matches(cart,load(cargo)));
        view.addProperty("empty",cart.isEmpty());
    }
}
