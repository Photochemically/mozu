package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.content.wda.SideRewards.*;
import dev.expedition.bridge.domain.EngineerLoot;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BrushableBlockEntity;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraftforge.registries.ForgeRegistries;
import java.util.*;

/** Observer only. Never rolls a second table, changes a stack, or claims player receipt. */
public final class NativeRewards {
    private static final String MARK="expedition_bridge:brush_observation_v1";
    private static Line line(String root,ItemStack stack){
        var id=Objects.toString(ForgeRegistries.ITEMS.getKey(stack.getItem()),"");
        int base=SideRewards.base(root,id);
        int value=base;
        if(stack.hasTag() && stack.getTag().contains("BlockEntityTag"))throw new IllegalArgumentException("Nested inventory");
        if(base==0 || stack.hasTag())
            value=Math.max(value,Math.max(ExteriorFill.cost(id,stack),EngineerLoot.price(EngineerLoot.ROOT,id)));
        return new Line(id,stack.getCount(),value,value>base);
    }
    private static void skip(BuildingDiscovery d){d.rewards.skip();d.rewardChanged();}
    public static void generated(ServerLevel level,LootTable table,List<ItemStack> result){
        var d=NaturalBuildings.active(level);if(d==null)return;
        try{
            String root=RawLoot.id(table);
            if(!SideRewards.accepts(d,root,false))return;
            if(d.rewards.full() || result==null || result.size()>SideRewards.STACKS){skip(d);return;}
            var lines=new ArrayList<Line>();
            for(var stack:result)if(!stack.isEmpty())lines.add(line(root,stack));
            int index=d.rewards.append(d,new Sample(root,Stage.GENERATED,lines,0,0,null));d.rewardChanged();
            if(index>0)d.transfers.track(level.getGameTime(),root,index,result);
        }catch(RuntimeException | LinkageError failure){skip(d);}
    }
    public static void selected(BrushableBlockEntity box){
        if(!(box.getLevel() instanceof ServerLevel level))return;
        var d=NaturalBuildings.active(level);if(d==null)return;
        try{
            String root=box.saveWithoutMetadata().getString("LootTable");
            if(!SideRewards.accepts(d,root,true))return;
            if(d.rewards.full() || box.getItem().isEmpty()){skip(d);return;}
            var token=UUID.randomUUID();
            int index=d.rewards.append(d,new Sample(root,Stage.SELECTED,List.of(line(root,box.getItem())),0,
                    box.getBlockPos().asLong(),token));
            d.rewardChanged();
            if(index>0){
                var marker=new CompoundTag();marker.putInt("Index",index);marker.putUUID("Nonce",token);
                box.getPersistentData().put(MARK,marker);
            }
        }catch(RuntimeException | LinkageError failure){skip(d);}
    }
    public static void dropped(BrushableBlockEntity box,Entity entity,boolean spawned){
        if(!(entity.level() instanceof ServerLevel level) || box.getLevel()!=level)return;
        var d=NaturalBuildings.active(level);if(d==null)return;
        try{
            var marker=box.getPersistentData().getCompound(MARK);
            if(!marker.hasUUID("Nonce"))return;
            int parent=marker.getInt("Index");
            var picked=d.rewards.selected(parent,box.getBlockPos().asLong(),marker.getUUID("Nonce"));
            if(picked==null || !(entity instanceof ItemEntity drop) || drop.getItem().isEmpty()){skip(d);return;}
            int index=d.rewards.append(d,new Sample(picked.root(),spawned?Stage.SPAWNED:Stage.REJECTED,
                    List.of(line(picked.root(),drop.getItem())),parent,0,null));
            d.rewardChanged();
            if(spawned && index>0)NativeTransfers.ground(d,level,new RewardReceipts.Ref(index,0),drop,true);
        }catch(RuntimeException | LinkageError failure){skip(d);}
    }
}
