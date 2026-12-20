package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.StructureMaterials;
import dev.expedition.bridge.content.wda.MaterialReceipt.*;
import dev.expedition.bridge.content.wda.DisplayRewards.Decision;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.ItemStack;
import java.util.*;
import java.util.function.Consumer;

/** Hold only newly created template displays, before admission. Never look up and edit an existing entity. */
final class DisplayPlacement {
    private static final List<Origin> ARMOR=List.of(Origin.HEAD,Origin.CHEST,Origin.LEGS,Origin.FEET);
    private record Pending(Entity entity,List<Evidence> sources,Consumer<Entity> after) {}
    private final Map<UUID,Pending> waiting=new LinkedHashMap<>();
    private final Map<Evidence,Decision> decisions=new HashMap<>();
    private boolean planned;

    private static EquipmentSlot slot(Origin origin) {
        return switch(origin) {
            case HEAD -> EquipmentSlot.HEAD;
            case CHEST -> EquipmentSlot.CHEST;
            case LEGS -> EquipmentSlot.LEGS;
            case FEET -> EquipmentSlot.FEET;
            default -> throw new IllegalArgumentException("Not an armor stand slot");
        };
    }
    private static ItemStack read(Entity entity,Origin origin) {
        return origin==Origin.FRAME?((ItemFrame)entity).getItem():((ArmorStand)entity).getItemBySlot(slot(origin));
    }
    private static String id(ItemStack stack){return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();}
    private static void collect(Entity entity,Origin origin,List<Evidence> out) {
        var stack=read(entity,origin);
        if(stack.isEmpty())return;
        String item=id(stack);
        String potion=potionKey(origin,item,stack.getTag());
        if(!DisplayRewards.tracks(origin,item,potion))return;
        out.add(new Evidence(MaterialCapture.point(entity.blockPosition()),origin,item,stack.getCount(),-1,entity.getUUID(),potion));
    }
    static void observe(Entity entity,List<Evidence> out) {
        if(entity instanceof ItemFrame)collect(entity,Origin.FRAME,out);
        if(entity instanceof ArmorStand)for(var origin:ARMOR)collect(entity,origin,out);
    }
    boolean defer(Entity entity,Consumer<Entity> after,List<Evidence> observed) {
        if(!(entity instanceof ItemFrame || entity instanceof ArmorStand))return false;
        var slots=new ArrayList<Evidence>();
        observe(entity,slots);
        if(slots.isEmpty())return false;
        if(planned || entity.isRemoved() || entity.isPassenger() || entity.isVehicle() || entity.isAddedToWorld()
                || slots.size()+observed.size()>StructureMaterials.MAX_SOURCES)
            throw new IllegalStateException("Unsupported template display lifecycle");
        for(var source:slots) {
            var stack=read(entity,source.origin());
            var tag=stack.getTag();
            if(source.count()!=1 || !matches(source,source.item(),tag))throw new IllegalStateException("Unsupported template display metadata");
        }
        if(waiting.putIfAbsent(entity.getUUID(),new Pending(entity,List.copyOf(slots),after))!=null)
            throw new IllegalStateException("Duplicate pending display");
        observed.addAll(slots);
        return true;
    }
    // Only three locked bathhouse frames have a reviewed effect. Do not accept a custom payload
    // under the same base potion ID. No code here visits an inventory or a player's own frame.
    static String potionKey(Origin slot,String item,net.minecraft.nbt.CompoundTag tag) {
        if(slot!=Origin.FRAME || !"minecraft:potion".equals(item) || tag==null)return "";
        var id=tag.getString("Potion");
        if(!DisplayRewards.tracks(slot,item,id))return "";
        if(tag.size()!=1 || !tag.contains("Potion",net.minecraft.nbt.Tag.TAG_STRING))
            throw new IllegalStateException("Unexpected premium display potion");
        return id;
    }
    static boolean matches(Evidence source,String expected,net.minecraft.nbt.CompoundTag tag) {
        if(!source.potion().isEmpty() && expected.equals(source.item()))
            return source.potion().equals(potionKey(source.origin(),expected,tag));
        return plain(tag);
    }
    static boolean plain(net.minecraft.nbt.CompoundTag n) {
        return n==null || n.isEmpty() || (n.size()==1 && n.contains("Damage",net.minecraft.nbt.Tag.TAG_INT)
                && n.getInt("Damage")==0);
    }
    void plan(DisplayRewards.Allocation allocation) {
        if(planned)throw new IllegalStateException("Repeated display allocation");
        for(var d:allocation.rows())if(decisions.putIfAbsent(d.source(),d)!=null)
            throw new IllegalStateException("Repeated display slot");
        int size=0;
        for(var pending:waiting.values())for(var source:pending.sources) {
            size++;
            if(!decisions.containsKey(source))throw new IllegalStateException("Unpriced display slot");
        }
        if(decisions.size()!=size)throw new IllegalStateException("Orphaned display decision");
        planned=true;
    }
    private static void replace(Entity entity,Decision d) {
        var item=BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(d.delivered())).orElseThrow();
        var replacement=new ItemStack(item);
        if(d.source().origin()==Origin.FRAME) {
            var frame=(ItemFrame)entity;
            frame.setItem(replacement,false);
            // An invisible empty frame still intercepts interactions. Leave that one frame discoverable.
            if(replacement.isEmpty() && frame.isInvisible())frame.setInvisible(false);
        } else ((ArmorStand)entity).setItemSlot(slot(d.source().origin()),replacement);
    }
    private void verify(Pending pending,boolean delivered) {
        var entity=pending.entity;
        for(var source:pending.sources) {
            var stack=read(entity,source.origin());
            var expected=delivered?decisions.get(source).delivered():source.item();
            if(!source.entity().equals(entity.getUUID()) || !source.pos().equals(MaterialCapture.point(entity.blockPosition()))
                    || !expected.equals(id(stack)) || stack.getCount()!=(expected.equals("minecraft:air")?0:1)
                    || !matches(source,expected,stack.getTag()))throw new IllegalStateException("Template display changed");
        }
    }
    // At most one entity per build step. A rejected add invalidates the unpublished build, never a live account.
    boolean step(ServerLevel world) {
        if(!planned)throw new IllegalStateException("Missing display allocation");
        if(waiting.isEmpty())return true;
        var it=waiting.values().iterator();
        var pending=it.next();
        var entity=pending.entity;
        if(entity.level()!=world || entity.isRemoved() || entity.isAddedToWorld())
            throw new IllegalStateException("Invalid pending display");
        var pos=entity.blockPosition();
        world.getChunk(pos.getX()>>4,pos.getZ()>>4);
        verify(pending,false);
        for(var source:pending.sources) {
            var decision=decisions.get(source);
            if(decision.changed())replace(entity,decision);
        }
        verify(pending,true);
        // Section visibility can lag behind admission in a fresh chunk. Forge marks this exact instance on success.
        if(!world.addFreshEntity(entity) || entity.isRemoved() || !entity.isAddedToWorld() || entity.level()!=world)
            throw new IllegalStateException("Display admission failed");
        if(pending.after!=null)pending.after.accept(entity);
        verify(pending,true);
        for(var source:pending.sources)decisions.remove(source);
        it.remove();
        return done();
    }
    int remaining(){return waiting.size();}
    boolean done(){return planned && waiting.isEmpty() && decisions.isEmpty();}
}
