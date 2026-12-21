package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.diagnostics.DevelopmentWorldGate;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.dimension.DimensionType;
import java.util.*;
import static dev.expedition.bridge.content.wda.ExteriorLedger.*;

/** Development-only. No inferred rerolls, no collection on behalf of another recipient. */
public final class ExteriorRecovery {
    private ExteriorRecovery(){}
    private static final String JOURNAL="expedition_bridge:exterior_claims_v1";
    private record Record(ExteriorLedger ledger,Entry entry) {}
    static String hazards(Entry e){
        var issues=new ArrayList<String>();
        if(e.interrupted)issues.add("中断冻结");
        if(e.parcel!=null)issues.add("个人暂存 "+e.parcel.status()+" ×"+e.parcel.count);
        else if(e.sources!=null && e.sources.missingPersonal()>0)issues.add("未入槽且无原物凭据");
        for(var g:e.deliveries.values())switch(g.state()){
            case STOPPED,UNCERTAIN,DETACHED,FULL,PARTIAL -> issues.add(g.offer().key()+" "+g.state());
            default -> {}
        }
        return String.join(" / ",issues);
    }
    // Filter before paginating. A page count must never reveal other players' unclaimed parcels.
    static String mine(Collection<Entry> entries,UUID owner,int page){
        var labels=new ArrayList<String>();
        for(var e:entries)
            if(e.parcel!=null && e.parcel.owns(owner) && e.parcel.status()!=PersonalParcel.Status.CLAIMED)
                labels.add(e.label()+"("+e.parcel.status()+"/"+e.parcel.slots()+"格)");
        int pages=(labels.size()+11)/12;
        if(labels.isEmpty())return "本人没有待处理的暂存奖励";
        if(page<1 || page>pages)throw new IllegalArgumentException("本人的暂存清单共 "+pages+" 页");
        return "本人暂存 "+page+"/"+pages+" "+String.join(" ",labels.subList((page-1)*12,Math.min(labels.size(),page*12)));
    }
    public static String execute(ServerPlayer player,String op,String label) throws Exception {
        var server=player.serverLevel().getServer();
        if(!server.isSameThread() || !player.hasPermissions(4) || !player.isAlive() || player.isRemoved()
                || player.hasDisconnected() || server.getPlayerList().getPlayer(player.getUUID())!=player
                || player instanceof net.minecraftforge.common.util.FakePlayer)
            throw new IllegalStateException("请由在线管理员本人操作");
        var root=server.getWorldPath(LevelResource.ROOT);
        DevelopmentWorldGate.require(root);
        var records=new LinkedHashMap<String,Record>();
        for(var level:server.getAllLevels()){
            var host=level.dimension().location().toString();
            if(!Cargo.vanilla(host))continue;
            var ledger=ExteriorFill.read(level);
            if(ledger==null){
                ExteriorLedger.requireNew(DimensionType.getStorageFolder(level.dimension(),root));
                continue;
            }
            for(var e:ledger.entries())
                if(!host.equals(e.site.host()) || records.put(e.label(),new Record(ledger,e))!=null)
                    throw new IllegalStateException("账本归属或样本编号冲突，已停止处理");
        }
        if(op.equals("mine"))return mine(records.values().stream().map(Record::entry).toList(),
                player.getUUID(),label.isEmpty()?1:Integer.parseInt(label));
        if(op.equals("list")){
            int n=0;var labels=new StringJoiner(" ");
            for(var r:records.values()){
                var e=r.entry;
                if(e.parcel!=null && e.parcel.status()==PersonalParcel.Status.CLAIMED
                        && !e.interrupted && e.deliveries.isEmpty())continue;
                if(hazards(e).isEmpty())continue;
                if(++n<=12)labels.add(e.label());
            }
            return "需核对 "+n+" 项 "+labels+(n>12?"，完整清单请查快照":"");
        }
        var record=records.get(label);
        if(record==null)throw new IllegalArgumentException("找不到该样本");
        var e=record.entry;
        if(op.equals("inspect"))return e.summary()+" "+hazards(e);
        var parcel=e.parcel;
        if(parcel==null || !parcel.owns(player.getUUID()))throw new IllegalStateException("本人无此暂存奖励");
        var data=player.getPersistentData();
        if(op.equals("reconcile")){
            if(!reconcile(data,e,player.getUUID()))throw new IllegalStateException("没有可核对的新领取凭据，不会补发");
            record.ledger.setDirty();
            return "领取凭据已对账 "+parcel.status()+"，未发放物品";
        }
        if(!op.equals("claim") || player.isSpectator() || player.containerMenu!=player.inventoryMenu
                || !player.inventoryMenu.getCarried().isEmpty())throw new IllegalStateException("请先关闭容器并清空鼠标拖动物品");
        var inventory=player.getInventory();
        var level=player.serverLevel();
        var bag=ParcelTransfer.inventory(player.getUUID(),data,inventory.items,inventory::setItem,
                ()->player.serverLevel()==level && server.getPlayerList().getPlayer(player.getUUID())==player
                        && player.getInventory()==inventory && !player.isRemoved() && player.isAlive() && !player.hasDisconnected()
                        && !player.isSpectator() && player.hasPermissions(4) && player.containerMenu==player.inventoryMenu
                        && player.inventoryMenu.getCarried().isEmpty());
        var result=ParcelTransfer.collect(record.ledger,e,bag);
        switch(result){
            case FULL -> throw new IllegalStateException("背包需有 "+parcel.slots()+" 个空格，奖励仍保留");
            case STAMPED -> throw new IllegalStateException("已有写入凭据，请先执行 reconcile，禁止重复领取");
            case UNCERTAIN -> throw new IllegalStateException("写入中断，保留占款，禁止重发");
            case INVALID -> throw new IllegalStateException("物品或领取凭据无法核验，请检查模组版本和存档");
            case PAID -> {}
            default -> throw new IllegalStateException("领取人或暂存状态不允许此次操作");
        }
        inventory.setChanged();player.inventoryMenu.broadcastChanges();
        return "已领取原首取奖励 "+parcel.count+" 件";
    }
    static <T> int[] emptySlots(List<T> main,int needed,java.util.function.Predicate<T> empty){
        if(main.size()!=36 || needed<1 || needed>36)return new int[0];
        int[] slots=new int[needed];int found=0;
        for(int i=0;i<36;i++)if(empty.test(main.get(i))){
            slots[found++]=i;
            if(found==needed)return slots;
        }
        return new int[0];
    }
    // Stored with the player, including respawns. A newer player save must block an older READY world save.
    private static CompoundTag child(CompoundTag n,String key,boolean create){
        if(n.contains(key) && !n.contains(key,Tag.TAG_COMPOUND))throw new IllegalStateException("领取记录损坏");
        if(create && !n.contains(key))n.put(key,new CompoundTag());
        return n.getCompound(key);
    }
    static int stamp(CompoundTag data,UUID ticket){
        var journal=child(child(data,Player.PERSISTED_NBT_TAG,false),JOURNAL,false);
        String key=ticket.toString();
        if(!journal.contains(key))return 0;
        int status=journal.getByte(key);
        if(!journal.contains(key,Tag.TAG_BYTE) || status<1 || status>2)throw new IllegalStateException("领取状态损坏");
        return status;
    }
    static void mark(CompoundTag data,UUID ticket,int status){
        if(status<1 || status>2 || stamp(data,ticket)!=status-1)throw new IllegalStateException("领取状态冲突");
        child(child(data,Player.PERSISTED_NBT_TAG,true),JOURNAL,true).putByte(ticket.toString(),(byte)status);
    }
    static boolean reconcile(CompoundTag data,Entry e,UUID viewer){
        int code=stamp(data,e.ticket);
        return code!=0 && e.parcel.reconcile(viewer,code==2);
    }
}
