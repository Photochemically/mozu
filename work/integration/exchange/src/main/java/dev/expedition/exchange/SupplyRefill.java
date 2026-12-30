package dev.expedition.exchange;

import java.util.*;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.logging.LogUtils;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.PlayerEnderChestContainer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.EnderChestBlockEntity;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerContainerEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import static net.minecraft.commands.Commands.literal;
import static dev.expedition.exchange.Exchange.*;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.RefillPlan.*;

/** Refill the actual opener only. No link to a team, remote block lookup or capability transfer. */
public final class SupplyRefill {
    private SupplyRefill(){}
    private static final RefillRequests requests=new RefillRequests();
    private static final String BARREL="远征补给";
    private static final int SOURCE=27;
    static void reset(){requests.reset();}
    private static long now(){return System.nanoTime()/1_000_000L;}
    static boolean pending(ServerPlayer p){return requests.pending(p.getUUID(),now());}
    static void disarm(ServerPlayer p){requests.clear(p.getUUID());}
    private static void remove(PlayerEvent e){if(e.getEntity() instanceof ServerPlayer p)disarm(p);}
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent e){remove(e);}
    @SubscribeEvent public static void respawn(PlayerEvent.PlayerRespawnEvent e){remove(e);}
    @SubscribeEvent public static void travel(PlayerEvent.PlayerChangedDimensionEvent e){remove(e);}
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void death(LivingDeathEvent e){
        if(e.getEntity() instanceof ServerPlayer p)disarm(p);
    }
    static LiteralArgumentBuilder<CommandSourceStack> route(Mode mode,boolean extended){
        return literal("refill").executes(c->arm(c.getSource().getPlayerOrException(),mode,extended));
    }
    static int cancel(ServerPlayer p){
        disarm(p);
        p.sendSystemMessage(Component.literal("已关闭本次开箱补货。"));
        return 1;
    }
    private static int arm(ServerPlayer p,Mode mode,boolean extended){
        if(!JourneyLog.eligible(p) || p.getAbilities().instabuild || !JourneyDesk.clearHands(p))
            return fail(p,"请在生存或冒险模式下关闭菜单、收好物品再开启补货");
        int seconds=loaded.refillSeconds();
        requests.arm(p.getUUID(),mode,extended,now(),seconds);
        p.sendSystemMessage(Component.literal(DepartureDesk.title(mode)+(extended?"长途":"短途")
            +" · "+seconds+" 秒内亲手打开本人的末影箱或命名「"+BARREL+"」的木桶，按开箱时的缺口补一次。")
            .append(action("取消补货","trip unarm")));
        return 1;
    }
    private static String dimension(ServerPlayer p){return p.level().dimension().location().toString();}
    private static boolean named(BarrelBlockEntity barrel){
        var name=barrel.getCustomName();
        return barrel.getClass()==BarrelBlockEntity.class && name!=null && BARREL.equals(name.getString());
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void contact(PlayerInteractEvent.RightClickBlock e){
        if(!(e.getEntity() instanceof ServerPlayer p) || !pending(p))return;
        requests.click(p.getUUID(),now(),null);
        if(e.getHand()!=InteractionHand.MAIN_HAND || e.getUseBlock()==Event.Result.DENY
            || !JourneyLog.eligible(p) || p.getAbilities().instabuild || !JourneyDesk.clearHands(p))return;
        var pos=e.getPos();
        if(!pos.closerToCenterThan(p.position(),6) || !p.level().hasChunkAt(pos))return;
        var be=p.level().getBlockEntity(pos);
        if(be instanceof BarrelBlockEntity barrel){
            if(!named(barrel) || barrel.saveWithoutMetadata().contains("LootTable"))return;
        }else if(be==null || be.getClass()!=EnderChestBlockEntity.class)return;
        requests.click(p.getUUID(),now(),new RefillRequests.Click(dimension(p),pos.asLong(),p.server.getTickCount()));
    }
    private static boolean valid(ServerPlayer p,ChestMenu menu,BlockPos pos){
        if(p.containerMenu!=menu || menu.getClass()!=ChestMenu.class || !menu.getCarried().isEmpty()
            || menu.slots.size()!=SOURCE+36 || !p.level().hasChunkAt(pos)
            || !pos.closerToCenterThan(p.position(),6) || !menu.stillValid(p))return false;
        var be=p.level().getBlockEntity(pos);
        var inv=menu.getContainer();
        if(be==null || be.isRemoved() || inv.getContainerSize()!=SOURCE)return false;
        if(be instanceof BarrelBlockEntity barrel){
            if(inv!=barrel || !named(barrel) || !barrel.canOpen(p) || barrel.saveWithoutMetadata().contains("LootTable"))return false;
        }else if(be.getClass()!=EnderChestBlockEntity.class || inv!=p.getEnderChestInventory()
            || inv.getClass()!=PlayerEnderChestContainer.class
            || !p.getEnderChestInventory().isActiveChest((EnderChestBlockEntity)be))return false;
        for(int i=0;i<menu.slots.size();i++){
            var slot=menu.getSlot(i);
            int expected=i<SOURCE?i:(i-SOURCE+9)%36;
            if(slot.getClass()!=Slot.class || !slot.isActive() || slot.getContainerSlot()!=expected
                || slot.container!=(i<SOURCE?inv:p.getInventory()))return false;
        }
        return true;
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void open(PlayerContainerEvent.Open e){
        if(!(e.getEntity() instanceof ServerPlayer p) || !pending(p))return;
        var click=requests.opened(p.getUUID(),now(),dimension(p),p.server.getTickCount());
        if(click==null || !(e.getContainer() instanceof ChestMenu menu) || !JourneyLog.eligible(p)
            || p.getAbilities().instabuild)return;
        var pos=BlockPos.of(click.position());
        var request=requests.claim(p.getUUID(),now());
        if(request==null)return;
        try{
            if(!valid(p,menu,pos)){fail(p,"容器或菜单已变化，未补货");return;}
            var mode=request.mode();
            var bag=new DepartureBag(p,false);
            if(bag.skipped!=0){fail(p,"背包存在未能核实的物品，已停用本次补货");return;}
            var need=JourneyLog.target(mode,request.extended()).missing(JourneyLog.stock(bag,mode));
            if(need.empty()){p.sendSystemMessage(Component.literal("该路线消耗品已备齐，无需补货。"));return;}
            var access=new Access(p,menu,mode);
            var cells=new ArrayList<Cell>();
            for(int i=0;i<menu.slots.size();i++)cells.add(access.read(i));
            var plan=RefillPlan.build(cells,SOURCE,need,mode==Mode.DIVE);
            if(plan.moved.empty()){fail(p,"容器缺少适用的普通成品或背包没有空间");return;}
            if(!valid(p,menu,pos)){fail(p,"容器已变化，未补货");return;}
            var data=ledger(p);
            JourneyBook live;
            try{live=JourneyBook.get(data,p.getUUID(),false);}
            catch(RuntimeException invalid){fail(p,"行程记录异常，已取消本次补货");return;}
            // Prepare the personal accounting change first; publish it only after both sides match.
            var receipt=live==null?null:live.refill(plan.withdrawals()).write();
            var result=plan.apply(access);
            if(result==Outcome.APPLIED && receipt!=null)data.put(JourneyBook.LIVE,receipt);
            menu.broadcastChanges();
            if(result==Outcome.APPLIED){
                var rest=need.missing(plan.moved);
                var msg=Component.literal("已从箱内补入 "+JourneyDesk.stock(plan.moved));
                if(!rest.empty()){
                    msg.append(" · 仍缺 "+JourneyDesk.stock(rest));
                    if(TripCrew.enabled())msg.append(action("查生产",TripCrew.key(mode,request.extended())+" line"));
                }
                p.sendSystemMessage(msg.append(action("核对","trip "+mode.key()+(request.extended()?" long":""))));
            }else if(result==Outcome.REVIEW){
                LogUtils.getLogger().error("Expedition supply transfer needs manual inventory review");
                fail(p,"补货中断，无法确认回滚。请先核对容器和背包。");
            }else fail(p,"库存已变动或未接受交接，本次补货已取消");
        }catch(RuntimeException incompatible){
            LogUtils.getLogger().warn("Expedition supply check interrupted",incompatible);
            fail(p,"补货检查中断，请核对容器和背包。");
        }
    }

    private static final class Access implements Slots {
        final ServerPlayer player;
        final ChestMenu menu;
        final Mode mode;
        final Map<String,ItemStack> samples=new HashMap<>();
        Access(ServerPlayer p,ChestMenu menu,Mode mode){this.player=p;this.menu=menu;this.mode=mode;}
        Kind kind(ItemStack s,String id){
            if(id.startsWith("minecraft:")){
                if(DepartureLights.WET.contains(id.substring(10)))return Kind.WET;
                if(DepartureLights.DRY.contains(id.substring(10)))return Kind.DRY;
            }
            if(loaded.rations()){
                var r=FieldRation.valueOf(mode.name());
                if(id.equals(r.item) && CampMeal.matches(r,s.copy(),player))return Kind.MEAL;
            }
            if(loaded.finds() && id.equals(FieldFind.valueOf(mode.name()).item) && s.getMaxStackSize()==16)
                return Kind.POWDER;
            return null;
        }
        @Override public Cell read(int i){
            if(player.containerMenu!=menu)throw new IllegalStateException("Menu changed");
            var slot=menu.getSlot(i);
            if(i>=SOURCE && slot.getContainerSlot()==player.getInventory().selected && !slot.hasItem())return Cell.BLOCKED;
            var stack=slot.getItem();
            if(stack.isEmpty())return Cell.EMPTY;
            if(stack.getTag()!=null || stack.getCount()>64 || stack.getCount()>stack.getMaxStackSize()
                || (i<SOURCE && !slot.mayPickup(player)))return Cell.BLOCKED;
            var id=SilentParts.key(stack);
            var kind=kind(stack,id);
            if(kind==null || stack.save(new CompoundTag()).contains("ForgeCaps"))return Cell.BLOCKED;
            var sample=samples.computeIfAbsent(id,k->stack.copyWithCount(1));
            if(!ItemStack.isSameItemSameTags(sample,stack))return Cell.BLOCKED;
            return new Cell(id,kind,stack.getCount(),stack.getMaxStackSize());
        }
        @Override public void write(int i,Cell next){
            var slot=menu.getSlot(i);
            var result=next.equals(Cell.EMPTY)?ItemStack.EMPTY:samples.get(next.id()).copyWithCount(next.count());
            if(player.containerMenu!=menu || !slot.mayPickup(player)
                || !result.isEmpty() && (!slot.mayPlace(result) || slot.getMaxStackSize(result)<result.getCount()))
                throw new IllegalStateException("Slot unavailable");
            slot.set(result);
        }
    }
}
