package dev.expedition.bridge.content.wda;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.vehicle.MinecartChest;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraftforge.common.util.FakePlayer;
import java.util.*;
import static dev.expedition.bridge.content.wda.OpeningGrant.Proof.*;

/** Ephemeral authority for one recipient, menu generation and signed physical container. */
record DeliverySession(ServerPlayer player, Inventory inventory, ServerLevel level, AbstractContainerMenu menu,
                       long epoch, Container box, View initial) {
    record View(List<Route> routes,boolean playerSlots) {
        String evidence(){return playerSlots?"PLAYER_SLOTS":"OPENER_ONLY";}
        boolean matches(View now){return playerSlots==now.playerSlots && same(routes,now.routes);}
    }
    record Route(Object slot,Object handler,int exposed,int physical,String path) {
        boolean matches(Route now){
            return slot==now.slot && handler==now.handler && exposed==now.exposed &&
                    physical==now.physical && path.equals(now.path);
        }
    }
    static boolean same(List<Route> before,List<Route> now){
        if(before.isEmpty() || before.size()!=now.size())return false;
        for(int i=0;i<before.size();i++)if(!before.get(i).matches(now.get(i)))return false;
        return true;
    }
    static DeliverySession capture(ServerPlayer player,AbstractContainerMenu menu,Container box){
        var view=HandlerPath.routes(menu,box,player.getInventory());
        if(view==null || view.routes.isEmpty())return null;
        return new DeliverySession(player,player.getInventory(),player.serverLevel(),menu,
                ((MenuWindow.Scope)(Object)player).expedition$epoch(),box,view);
    }
    static OpeningGrant.Proof identity(boolean active,boolean open,boolean shared,boolean source){
        if(!active)return OWNER_LOST;
        if(!open)return MENU_CLOSED;
        if(shared)return FOREIGN_MENU;
        return source?CHECKED:SOURCE_LOST;
    }
    static boolean physical(ExteriorLedger.Entry entry,String dimension,String key,String kind,boolean pending){
        var site=entry.site;
        return !pending && site.kind().equals(kind) && site.key().equals(key) && Cargo.vanilla(dimension)
                && (site.host().equals(dimension) || kind.equals("cart"));
    }
    OpeningGrant.Proof current(MinecraftServer server){
        var players=server.getPlayerList();
        boolean active=players.getPlayer(player.getUUID())==player && !(player instanceof FakePlayer)
                && player.isAlive() && !player.isRemoved() && !player.isSpectator() && !player.hasDisconnected()
                && player.getInventory()==inventory && player.serverLevel()==level;
        boolean open=player.containerMenu==menu && menu!=player.inventoryMenu &&
                ((MenuWindow.Scope)(Object)player).expedition$epoch()==epoch;
        boolean shared=players.getPlayers().stream().anyMatch(p->p!=player && p.containerMenu==menu);
        return identity(active,open,shared,active && open && !shared && MenuWindow.present(player,box));
    }
    OpeningGrant.Proof check(MinecraftServer server,ExteriorLedger.Entry entry){
        var status=current(server);
        if(status!=CHECKED)return status;
        if(!menu.stillValid(player))return MENU_CLOSED;
        boolean pending=box instanceof MinecartChest c?c.getLootTable()!=null:
                ((RandomizableContainerBlockEntity)box).saveWithoutMetadata().contains("LootTable");
        if(!physical(entry,level.dimension().location().toString(),ExteriorFill.key(box),ExteriorFill.kind(box),
                pending || ExteriorFill.data(box).contains(ExteriorLedger.MARK)))return SOURCE_LOST;
        var view=HandlerPath.routes(menu,box,inventory);
        if(view==null)return FOREIGN_MENU;
        if(!initial.matches(view))return VIEW_CHANGED;
        return current(server);
    }
}
