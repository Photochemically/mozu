package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import dev.expedition.bridge.domain.BuildingBudget.Usage;
import dev.expedition.bridge.domain.StructureMaterials;
import dev.expedition.bridge.domain.HarvestBudget;
import net.minecraft.core.BlockPos;
import dev.expedition.bridge.domain.StructureMaterials.*;
import net.minecraft.nbt.*;
import java.util.*;

/** Reload validates the pinned allocation without touching entities, rolling gates or restoring inventory. */
record MaterialReceipt(Rules rules,Plan plan,List<Evidence> observed,int reserved36,
                       boolean expanded,DisplayRewards.Allocation displays,HarvestReceipt harvest) {
    enum Origin { FRAME, HEAD, HOPPER, CHEST, LEGS, FEET }
    record Evidence(Point pos,Origin origin,String item,int count,int slot,UUID entity,String potion) {
        Evidence(Point pos,Origin origin,String item,int count,int slot,UUID entity) {
            this(pos,origin,item,count,slot,entity,"");
        }
        Evidence {
            Objects.requireNonNull(pos);
            boolean hopper=origin==Origin.HOPPER;
            Objects.requireNonNull(potion);
            boolean valid=hopper?potion.isEmpty() && "minecraft:diamond".equals(item):DisplayRewards.tracks(origin,item,potion);
            if(!potion.isEmpty() && count!=1)throw new IllegalArgumentException("Unexpected potion stack");
            if(!valid || count<1 || count>64 || hopper!=(entity==null) || (hopper?(slot<0 || slot>=5):slot!=-1))
                throw new IllegalArgumentException("Invalid material observation");
        }
    }
    MaterialReceipt {
        observed=List.copyOf(observed);
        if(plan.rows().size()+observed.size()>StructureMaterials.MAX_SOURCES)
            throw new IllegalArgumentException("Too many structure sources");
        var entities=new HashMap<UUID,Point>();
        var equipment=new HashMap<UUID,Set<Origin>>();
        var slots=new HashMap<Point,Set<Integer>>();
        for(var e:observed) {
            if(e.entity==null) {
                if(!slots.computeIfAbsent(e.pos,k->new HashSet<>()).add(e.slot))
                    throw new IllegalArgumentException("Repeated hopper observation");
                continue;
            }
            if(DisplayRewards.reviewed(e) && e.count()!=1)throw new IllegalArgumentException("Invalid reviewed stack");
            var at=entities.putIfAbsent(e.entity,e.pos);
            var used=equipment.computeIfAbsent(e.entity,k->EnumSet.noneOf(Origin.class));
            if((at!=null && !at.equals(e.pos)) || !used.add(e.origin) || (used.contains(Origin.FRAME) && used.size()>1))
                throw new IllegalArgumentException("Inconsistent display identity");
            if(!expanded && !Set.of("minecraft:ancient_debris","minecraft:netherite_hoe",
                    "minecraft:enchanted_golden_apple","minecraft:diamond_helmet").contains(e.item))
                throw new IllegalArgumentException("Unknown legacy display");
        }
        if(expanded && entities.isEmpty())throw new IllegalArgumentException("Missing display sources");
        if((rules.harvestPercent()>0)!=(harvest!=null))throw new IllegalArgumentException("Missing harvest receipt");
        if(!expanded && !entities.isEmpty() && (harvest!=null || plan.rows().stream().anyMatch(r->r.source().kind()==Kind.REDSTONE_BLOCK)))
            throw new IllegalArgumentException("Legacy display in temple receipt");
        for(var row:plan.rows())if(slots.containsKey(row.source().pos()))
            throw new IllegalArgumentException("Material overlaps a hopper");
    }
    static MaterialReceipt allocate(Rules rules,Collection<Source> blocks,List<Evidence> observations,int tier,
                                    Usage limits,int reserved,boolean expanded) {
        return allocate(rules,blocks,observations,tier,limits,reserved,expanded,Map.of(),pos->true);
    }
    static MaterialReceipt allocate(Rules rules,Collection<Source> blocks,List<Evidence> observations,int tier,
                                    Usage limits,int reserved,boolean expanded,Map<HarvestBudget.Kind,long[]> input,
                                    java.util.function.LongPredicate permitted) {
        var displays=expanded && rules.settle()?DisplayRewards.plan(observations,tier,limits,
                StructureMaterials.ceiling(rules,limits,reserved)):DisplayRewards.Allocation.NONE;
        var plan=StructureMaterials.plan(rules,blocks,tier,limits,reserved,displays.debit());
        var occupied=new HashSet<Long>();
        if(!input.isEmpty()) {
            for(var b:blocks)occupied.add(BlockPos.asLong(b.pos().x(),b.pos().y(),b.pos().z()));
            for(var e:observations)if(e.origin()==Origin.HOPPER)occupied.add(BlockPos.asLong(e.pos().x(),e.pos().y(),e.pos().z()));
        }
        int left=plan.ceiling()-plan.debit().units()-displays.debit().units();
        var harvest=HarvestReceipt.allocate(rules,input,limits.units(),left,id->!occupied.contains(id) && permitted.test(id));
        return new MaterialReceipt(rules,plan,observations,reserved,expanded,displays,harvest);
    }
    boolean reviewed(){return observed.stream().anyMatch(DisplayRewards::reviewed);}
    private boolean hasPower(){return plan.rows().stream().anyMatch(r->r.source().kind()==Kind.REDSTONE_BLOCK);}
    void validateTarget(String target) {
        if(hasPower() && !InfestedLayout.TARGET.equals(target))throw new IllegalArgumentException("Invalid temple source");
    }
    int mode(){return harvest!=null?6:reviewed() || hasPower()?5:expanded?4:3;}
    Usage blockDebit(){return harvest==null?plan.debit():plan.debit().plus(harvest.allocation().debit());}
    Usage debit(){return blockDebit().plus(displays.debit());}
    private static CompoundTag position(Point p) {
        var n=new CompoundTag();
        n.putInt("X",p.x());n.putInt("Y",p.y());n.putInt("Z",p.z());
        return n;
    }
    private static Point point(CompoundTag n){return new Point(n.getInt("X"),n.getInt("Y"),n.getInt("Z"));}
    CompoundTag save() {
        var n=new CompoundTag();
        n.putInt("Schema",mode()-2);n.putBoolean("Settle",rules.settle());n.putInt("Percent",rules.percent());
        n.putInt("Reserved36",reserved36);n.putInt("Ceiling36",plan.ceiling());
        n.putIntArray("Debit",blockDebit().fields());
        if(harvest!=null)n.put("Harvest",harvest.save());
        var blocks=new ListTag();
        for(var row:plan.rows()) {
            var b=position(row.source().pos());
            b.putString("Kind",row.source().kind().name());b.putString("Result",row.result().name());
            blocks.add(b);
        }
        n.put("Blocks",blocks);
        var other=new ListTag();
        for(var e:observed) {
            var b=position(e.pos);
            b.putString("Origin",e.origin.name());b.putString("Item",e.item);b.putInt("Count",e.count);
            b.putInt("Slot",e.slot);
            if(!e.potion.isEmpty())b.putString("Potion",e.potion);
            if(e.entity!=null)b.putUUID("Entity",e.entity);
            other.add(b);
        }
        n.put("Observed",other);
        if(expanded) {
            var delivered=new ListTag();
            for(var d:displays.rows()) {
                var s=new CompoundTag();
                s.putUUID("Entity",d.source().entity());s.putString("Slot",d.source().origin().name());
                s.putString("Item",d.delivered());s.putString("Reason",d.reason());
                if(!d.changed() && !d.source().potion().isEmpty())s.putString("Potion",d.source().potion());
                s.putIntArray("Debit",d.cost().fields());
                delivered.add(s);
            }
            n.put("Displays",delivered);
            n.putIntArray("DisplayDebit",displays.debit().fields());
        }
        return n;
    }
    static MaterialReceipt load(CompoundTag n,int tier,Usage limits,int currentReserved36) {
        boolean enabled=n.contains("Harvest",Tag.TAG_COMPOUND);
        var extra=n.getCompound("Harvest");
        var rules=new Rules(n.getBoolean("Settle"),n.getInt("Percent"),enabled?extra.getInt("Share"):0);
        int reserved=n.getInt("Reserved36");
        var blocks=n.getList("Blocks",Tag.TAG_COMPOUND);
        var other=n.getList("Observed",Tag.TAG_COMPOUND);
        if(blocks.size()+other.size()>StructureMaterials.MAX_SOURCES || reserved<currentReserved36)
            throw new IllegalArgumentException("Invalid stored structure sources");
        var sources=new ArrayList<Source>();
        for(int i=0;i<blocks.size();i++) {
            var b=blocks.getCompound(i);
            sources.add(new Source(point(b),Kind.valueOf(b.getString("Kind"))));
        }
        var evidence=new ArrayList<Evidence>();
        for(int i=0;i<other.size();i++) {
            var b=other.getCompound(i);
            evidence.add(new Evidence(point(b),Origin.valueOf(b.getString("Origin")),b.getString("Item"),
                    b.getInt("Count"),b.getInt("Slot"),b.hasUUID("Entity")?b.getUUID("Entity"):null,b.getString("Potion")));
        }
        // A failed supply delivery can refund points later. Keep the original ceiling, never refill deposits.
        var receipt=allocate(rules,sources,evidence,tier,limits,reserved,n.contains("Displays"),
                enabled?HarvestReceipt.read(extra):Map.of(),id->true);
        if(!n.equals(receipt.save()))throw new IllegalArgumentException("Inconsistent structure receipt");
        return receipt;
    }
    JsonObject snapshot() {
        var out=new JsonObject();
        out.addProperty("mode",rules.settle()?"settle":"survey");
        out.addProperty("ceiling36",plan.ceiling());out.addProperty("debit36",debit().units());
        out.addProperty("receiptSchema",mode()-2);
        if(hasPower()) {
            var power=plan.rows().stream().filter(row->row.source().kind()==Kind.REDSTONE_BLOCK).toList();
            int retained=(int)power.stream().filter(row->row.result()==Result.KEEP).count();
            out.addProperty("lampPairs",power.size());
            out.addProperty("powerKept",retained);
            out.addProperty("powerReplaced",power.stream().filter(Row::replace).count());
            out.addProperty("power36",retained*Kind.REDSTONE_BLOCK.value.units());
        }
        out.addProperty("blockCount",plan.rows().size());out.addProperty("readOnlyCount",observed.size()-displays.rows().size());
        if(reviewed())out.addProperty("reviewedSlots",observed.stream().filter(DisplayRewards::reviewed).count());
        if(harvest!=null) {
            var dense=harvest.snapshot();
            out.add("harvest",dense);
            out.addProperty("maxPercent",rules.percent());
            out.addProperty("reserved36",reserved36);
            out.addProperty("allBlockCount",plan.rows().size()+harvest.allocation().count());
        }
        if(expanded || harvest!=null) {
            out.addProperty("block36",blockDebit().units());
            out.addProperty("display36",displays.debit().units());
            out.addProperty("settledSlots",displays.rows().size());
            out.addProperty("changedSlots",displays.rows().stream().filter(DisplayRewards.Decision::changed).count());
            out.addProperty("emptySlots",displays.rows().stream().filter(d->"minecraft:air".equals(d.delivered())).count());
        }
        var rows=new JsonArray();
        int kept=0,changed=0;
        for(var row:plan.rows()) {
            var kind=row.source().kind();
            if(row.result()==Result.KEEP)kept++;
            if(row.replace())changed++;
            var b=detail(row.source().pos(),"block",kind.id,1);
            b.addProperty("decision",row.result().name().toLowerCase(Locale.ROOT));
            b.addProperty("debit36",row.result()==Result.KEEP?kind.value.units():0);
            if(row.replace())b.addProperty("replacement",kind.replacement);
            rows.add(b);
        }
        for(var d:displays.rows()) {
            var e=d.source();
            var b=detail(e.pos,e.origin.name().toLowerCase(Locale.ROOT),e.item,e.count);
            if(!e.potion.isEmpty())b.addProperty("potion",e.potion);
            b.addProperty("decision",d.reason());b.addProperty("delivered",d.delivered());
            b.addProperty("debit36",d.cost().units());
            rows.add(b);
        }
        for(var e:observed) {
            if(e.entity!=null && expanded && rules.settle())continue;
            var b=detail(e.pos,e.origin.name().toLowerCase(Locale.ROOT),e.item,e.count);
            if(!e.potion.isEmpty())b.addProperty("potion",e.potion);
            if(e.slot>=0)b.addProperty("slot",e.slot);
            b.addProperty("decision","observed");
            rows.add(b);
        }
        out.addProperty("kept",kept);out.addProperty("replaced",changed);out.add("sources",rows);
        if(harvest!=null) {
            var dense=out.getAsJsonObject("harvest");
            out.addProperty("allKept",kept+dense.get("kept").getAsInt());
            out.addProperty("allReplaced",changed+dense.get("replaced").getAsInt());
        }
        return out;
    }
    private static JsonObject detail(Point p,String origin,String id,int count) {
        var b=new JsonObject();
        b.addProperty("x",p.x());b.addProperty("y",p.y());b.addProperty("z",p.z());
        b.addProperty("origin",origin);b.addProperty("id",id);b.addProperty("count",count);
        return b;
    }
}
