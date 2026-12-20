package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.HarvestBudget.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import java.util.*;
import java.util.function.LongPredicate;

/** Coordinates are verified once, sorted per kind and stored at eight bytes each. No world access on replay. */
final class HarvestReceipt {
    private final EnumMap<Kind,long[]> sites;
    private final Plan allocation;
    private final int percent;
    private final long siteChecksum;

    private HarvestReceipt(EnumMap<Kind,long[]> sites,Plan allocation,int percent) {
        this.sites=sites;
        this.allocation=allocation;
        this.percent=percent;
        // Detect accidental coordinate edits even when the changed row stays sorted.
        var crc=new java.util.zip.CRC32();
        for(var s:allocation.shares()) {
            crc.update(s.kind().id.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            for(long id:sites.get(s.kind()))for(int shift=0;shift<64;shift+=8)crc.update((int)(id>>>shift));
        }
        siteChecksum=crc.getValue();
    }
    Plan allocation(){return allocation;}
    long at(Share s,int index){return sites.get(s.kind())[index];}

    static HarvestReceipt allocate(StructureMaterials.Rules rules,Map<Kind,long[]> input,int total36,int available36,
                                   LongPredicate permitted) {
        if(rules.harvestPercent()==0) {
            if(!input.isEmpty())throw new IllegalArgumentException("Unconfigured harvest sources");
            return null;
        }
        var counts=new EnumMap<Kind,Integer>(Kind.class);
        input.forEach((k,ids)->counts.put(k,ids.length));
        var plan=HarvestBudget.plan(counts,rules.settle(),rules.harvestPercent(),total36,available36);
        var sorted=new EnumMap<Kind,long[]>(Kind.class);
        var seen=new HashSet<Long>();
        for(var s:plan.shares()) {
            long[] ids=input.get(s.kind()).clone();
            for(long id:ids)if(!seen.add(id) || !permitted.test(id))
                throw new IllegalArgumentException("Repeated, overlapping or escaped harvest position");
            Arrays.sort(ids);
            sorted.put(s.kind(),ids);
        }
        return new HarvestReceipt(sorted,plan,rules.harvestPercent());
    }
    CompoundTag save() {
        var n=new CompoundTag();
        n.putInt("Share",percent);n.putLong("SitesCRC32",siteChecksum);
        n.putInt("Ceiling36",allocation.ceiling36());
        n.putInt("Debit36",allocation.debit().units());
        var sources=new CompoundTag();
        for(var s:allocation.shares()) {
            var group=new CompoundTag();
            group.putLongArray("Positions",sites.get(s.kind()).clone());
            group.putInt("Kept",s.kept());
            if(!s.kind().watch())group.putInt("Unit36",s.kind().cost36);
            sources.put(s.kind().name(),group);
        }
        n.put("Sources",sources);
        return n;
    }
    static Map<Kind,long[]> read(CompoundTag n) {
        if(!n.contains("Sources",Tag.TAG_COMPOUND))throw new IllegalArgumentException("Missing harvest sources");
        var input=new EnumMap<Kind,long[]>(Kind.class);
        var sources=n.getCompound("Sources");
        for(String name:sources.getAllKeys()) {
            var group=sources.getCompound(name);
            if(!group.contains("Positions",Tag.TAG_LONG_ARRAY))throw new IllegalArgumentException("Bad harvest source");
            input.put(Kind.valueOf(name),group.getLongArray("Positions"));
        }
        return input; // The caller recomputes all totals and checks canonical NBT equality.
    }
    void validate(LongPredicate allowed) {
        for(long[] row:sites.values())for(long id:row)
            if(!allowed.test(id))throw new IllegalArgumentException("Harvest overlaps a signed site");
    }
    private static JsonObject sample(long id,String decision) {
        var p=BlockPos.of(id);var row=new JsonObject();
        row.addProperty("x",p.getX());row.addProperty("y",p.getY());row.addProperty("z",p.getZ());
        row.addProperty("decision",decision);
        return row;
    }
    JsonObject snapshot() {
        var out=new JsonObject();var groups=new JsonArray();
        out.addProperty("maxPercent",percent);out.addProperty("sitesCRC32",siteChecksum);
        out.addProperty("ceiling36",allocation.ceiling36());out.addProperty("debit36",allocation.debit().units());
        out.addProperty("positions",allocation.count());
        int kept=0,changed=0;
        for(var s:allocation.shares()) {
            var k=s.kind();var row=new JsonObject();
            row.addProperty("id",k.id);row.addProperty("sourceCount",s.sources());
            row.addProperty("surveyOnly",k.watch());
            if(!k.watch())row.addProperty("unit36",k.cost36);
            row.addProperty("debit36",s.debit36());
            row.addProperty("kept",s.kept());row.addProperty("replaced",s.replaced());
            row.addProperty("observed",s.sources()-s.kept()-s.replaced());
            if(s.replaced()>0)row.addProperty("replacement",k.replacement);
            var examples=new JsonArray();
            // Bound the audit even if a room occurs many times. Include both outcomes when present.
            if(!s.settle())examples.add(sample(at(s,0),"observed"));
            else {
                boolean needKeep=s.kept()>0,needChange=s.replaced()>0;
                for(int i=0;i<s.sources() && (needKeep||needChange);i++) {
                    boolean keep=s.keep(i);
                    if(keep && needKeep){examples.add(sample(at(s,i),"keep"));needKeep=false;}
                    if(!keep && needChange){examples.add(sample(at(s,i),"replace"));needChange=false;}
                }
            }
            row.add("examples",examples);
            groups.add(row);
            kept+=s.kept();changed+=s.replaced();
        }
        out.addProperty("kept",kept);out.addProperty("replaced",changed);
        out.addProperty("observed",allocation.count()-kept-changed);
        out.add("groups",groups);
        return out;
    }
}
