package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.TechSupplies;
import dev.expedition.bridge.storage.ExpeditionSavedData;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import java.util.*;

/** Explicit acceptance operations. Even a simulated read can consume an unopened table. */
public final class LootProbe {
    private LootProbe() {}
    static void nearby(ServerPlayer player,ServerLevel level,BlockPos pos) {
        if(player.serverLevel()!=level || !pos.closerToCenterThan(player.position(),12)
                || !level.getServer().isSameThread() || level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4)==null)
            throw new IllegalArgumentException("需要在同维度 12 格内指定已加载位置");
    }
    static RandomizableContainerBlockEntity find(ServerLevel level,BlockPos pos) {
        var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        if(chunk==null || !(chunk.getBlockEntity(pos) instanceof RandomizableContainerBlockEntity box) || box.isRemoved())
            throw new IllegalArgumentException("未找到已加载的箱子或木桶");
        var state=box.getBlockState();
        if(!state.is(Blocks.CHEST) && !state.is(Blocks.TRAPPED_CHEST) && !state.is(Blocks.BARREL)
                && !dev.expedition.bridge.domain.EngineerLoot.crate(ExteriorFill.kind(box))
                && !dev.expedition.bridge.domain.EngineerLoot.small(ExteriorFill.kind(box)))
            throw new IllegalArgumentException("只支持原版箱桶、漏斗、投掷器或已核验的工程木箱");
        return box;
    }
    private static String signed(ServerLevel level,RandomizableContainerBlockEntity box) {
        if(!TechSupplies.DIMENSION.equals(level.dimension().location().toString()))
            return ExteriorFill.probeOwner(level,box);
        var saved=box.saveWithoutMetadata();
        var data=saved.getCompound("ForgeData");
        var source=data.getCompound(GemLedger.MARK);
        if(saved.contains("LootTable") && source.hasUUID("Portal")) {
            var portal=ExpeditionSavedData.get(level.getServer()).get(source.getUUID("Portal"));
            var p=box.getBlockPos();
            var site=new TechSupplies.Site(p.getX(),p.getY(),p.getZ(),saved.getString("LootTable"));
            var owner=GemLedger.marker(data,site,portal);
            var ledger=level.getDataStorage().get(GemLedger::load,GemLedger.NAME);
            if(owner!=null && ledger!=null && ledger.pending(portal,site,saved.getLong("LootTableSeed"),owner))return owner.toString();
        }
        throw new IllegalArgumentException("仅允许探测已签发且尚未填充的就绪箱位，双箱两侧都须满足条件");
    }
    static BlockPos peer(RandomizableContainerBlockEntity box) {
        var state=box.getBlockState();
        return state.getBlock() instanceof ChestBlock && state.getValue(ChestBlock.TYPE)!=ChestType.SINGLE
            ?box.getBlockPos().relative(ChestBlock.getConnectedDirection(state)):null;
    }
    public static String probe(ServerPlayer player,ServerLevel level,String action,BlockPos pos) {
        nearby(player,level,pos);
        var box=find(level,pos);
        var owner=signed(level,box);
        var boxes=new ArrayList<RandomizableContainerBlockEntity>();
        boxes.add(box);
        var other=peer(box);
        if(other!=null) {
            var adjacent=find(level,other);
            if(!pos.equals(peer(adjacent)) || !owner.equals(signed(level,adjacent)))
                throw new IllegalArgumentException("双箱两半不匹配");
            boxes.add(adjacent);
        }
        String result;
        if(action.equals("signal"))result="比较器读数 "+box.getBlockState().getAnalogOutputSignal(level,pos);
        else {
            var handler=box.getCapability(ForgeCapabilities.ITEM_HANDLER).resolve().orElseThrow();
            int size=handler.getSlots(),available=0;
            if(action.equals("simulate")) {
                for(int i=0;i<size;i++)if(!handler.extractItem(i,1,true).isEmpty())available++;
                result="模拟可提取槽 "+available+"/"+size;
            } else if(action.equals("insert")) {
                for(int i=0;i<size;i++) {
                    var sample=new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STICK);
                    if(handler.insertItem(i,sample,true).isEmpty())available++;
                }
                result="模拟可插入槽 "+available+"/"+size;
            } else if(action.equals("slots"))result="容量 "+size;
            else throw new IllegalArgumentException("未知探测方式");
        }
        long unpacked=boxes.stream().filter(b->!b.saveWithoutMetadata().contains("LootTable")).count();
        return result+"，本次消耗箱表 "+unpacked+"/"+boxes.size()+"，请导出实例快照核账";
    }
}
