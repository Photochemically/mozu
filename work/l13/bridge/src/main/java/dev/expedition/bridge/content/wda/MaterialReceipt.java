package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import dev.expedition.bridge.domain.BuildingBudget.Usage;
import dev.expedition.bridge.domain.StructureMaterials;
import dev.expedition.bridge.domain.StructureMaterials.*;
import net.minecraft.nbt.*;
import java.util.*;

/** Immutable generation receipt. Reload validates the pinned v1 allocation without touching the world. */
record MaterialReceipt(Rules rules,Plan plan,List<Evidence> observed,int reserved36) {
    enum Origin { FRAME, HEAD, HOPPER }
    record Evidence(Point pos,Origin origin,String item,int count,int slot,UUID entity) {
        Evidence {
            Objects.requireNonNull(pos);
            boolean hopper=origin==Origin.HOPPER;
            boolean valid=switch(origin) {
                case FRAME -> Set.of("minecraft:ancient_debris","minecraft:netherite_hoe","minecraft:enchanted_golden_apple").contains(item);
                case HEAD -> "minecraft:diamond_helmet".equals(item);
                case HOPPER -> "minecraft:diamond".equals(item);
            };
            if(!valid || count<1 || count>64 || hopper!=(entity==null) || (hopper?(slot<0 || slot>=5):slot!=-1))
                throw new IllegalArgumentException("Invalid material observation");
        }
    }
    MaterialReceipt {
        observed=List.copyOf(observed);
        if(plan.rows().size()+observed.size()>StructureMaterials.MAX_SOURCES)
            throw new IllegalArgumentException("Too many structure sources");
        var entities=new HashSet<UUID>();
        var slots=new HashMap<Point,Set<Integer>>();
        for(var e:observed) {
            if(e.entity!=null?!entities.add(e.entity):!slots.computeIfAbsent(e.pos,k->new HashSet<>()).add(e.slot))
                throw new IllegalArgumentException("Repeated material observation");
        }
        for(var row:plan.rows())if(slots.containsKey(row.source().pos()))
            throw new IllegalArgumentException("Material overlaps a hopper");
    }
    private static CompoundTag position(Point p) {
        var n=new CompoundTag();
        n.putInt("X",p.x());n.putInt("Y",p.y());n.putInt("Z",p.z());
        return n;
    }
    private static Point point(CompoundTag n){return new Point(n.getInt("X"),n.getInt("Y"),n.getInt("Z"));}
    CompoundTag save() {
        var n=new CompoundTag();
        n.putInt("Schema",1);n.putBoolean("Settle",rules.settle());n.putInt("Percent",rules.percent());
        n.putInt("Reserved36",reserved36);n.putInt("Ceiling36",plan.ceiling());
        n.putIntArray("Debit",plan.debit().fields());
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
            if(e.entity!=null)b.putUUID("Entity",e.entity);
            other.add(b);
        }
        n.put("Observed",other);
        return n;
    }
    static MaterialReceipt load(CompoundTag n,int tier,Usage limits,int currentReserved36) {
        var rules=new Rules(n.getBoolean("Settle"),n.getInt("Percent"));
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
                    b.getInt("Count"),b.getInt("Slot"),b.hasUUID("Entity")?b.getUUID("Entity"):null));
        }
        // A failed supply delivery can refund points later. Keep the original ceiling, never refill deposits.
        var receipt=new MaterialReceipt(rules,StructureMaterials.plan(rules,sources,tier,limits,reserved),evidence,reserved);
        if(!n.equals(receipt.save()))throw new IllegalArgumentException("Inconsistent structure receipt");
        return receipt;
    }
    JsonObject snapshot() {
        var out=new JsonObject();
        out.addProperty("mode",rules.settle()?"settle":"survey");
        out.addProperty("ceiling36",plan.ceiling());out.addProperty("debit36",plan.debit().units());
        out.addProperty("blockCount",plan.rows().size());out.addProperty("readOnlyCount",observed.size());
        var rows=new JsonArray();
        int kept=0,changed=0;
        for(var row:plan.rows()) {
            var kind=row.source().kind();
            if(row.result()==Result.KEEP)kept++;
            if(row.replace())changed++;
            var b=detail(row.source().pos(),"block",kind.id,1);
            b.addProperty("decision",row.result().name().toLowerCase(Locale.ROOT));
            if(row.replace())b.addProperty("replacement",kind.replacement);
            rows.add(b);
        }
        for(var e:observed) {
            var b=detail(e.pos,e.origin.name().toLowerCase(Locale.ROOT),e.item,e.count);
            if(e.slot>=0)b.addProperty("slot",e.slot);
            b.addProperty("decision","observed");
            rows.add(b);
        }
        out.addProperty("kept",kept);out.addProperty("replaced",changed);out.add("sources",rows);
        return out;
    }
    private static JsonObject detail(Point p,String origin,String id,int count) {
        var b=new JsonObject();
        b.addProperty("x",p.x());b.addProperty("y",p.y());b.addProperty("z",p.z());
        b.addProperty("origin",origin);b.addProperty("id",id);b.addProperty("count",count);
        return b;
    }
}
