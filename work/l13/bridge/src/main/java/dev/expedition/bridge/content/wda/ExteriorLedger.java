package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.ExteriorBudget;
import net.minecraft.nbt.*;
import net.minecraft.world.level.saveddata.SavedData;
import java.util.*;

/** Per-dimension, bounded acceptance records. No automatic enrolment or recovery of a consumed roll. */
final class ExteriorLedger extends SavedData {
    static final String NAME="expedition_exterior_v1";
    static final String MARK="expedition_bridge:exterior_ticket_v1";
    private final Map<String,Entry> records=new LinkedHashMap<>();
    enum Mode { SURVEY, SETTLE }
    enum State { PENDING, HELD, FINAL }
    record Site(String host,String key,String kind,String table,long seed) {
        ExteriorBudget.Rule rule(){return ExteriorBudget.find(host,table,kind.equals("cart"));}
    }
    static final class Entry {
        final Site site;
        final UUID ticket;
        final Mode mode;
        private State state=State.PENDING;
        private boolean player;
        private int raw,planned,protectedCost,cut,unknown,watch,paid;
        Entry(Site site,UUID ticket,Mode mode){this.site=site;this.ticket=ticket;this.mode=mode;}
        boolean ready(Site source,UUID tag) {return state==State.PENDING && ticket.equals(tag) && site.equals(source);}
        int held(){return mode==Mode.SURVEY?raw:planned;}
        com.google.gson.JsonObject report() {
            var out=new com.google.gson.JsonObject();
            // This random sample label is unrelated to player, minecart and world IDs. Never export the ticket or seed.
            out.addProperty("sample",Long.toUnsignedString(ticket.getMostSignificantBits(),16));
            out.addProperty("host",site.host);out.addProperty("kind",site.kind);out.addProperty("root",site.table);
            out.addProperty("profile",site.rule().profile());out.addProperty("cap36",site.rule().cap36());
            out.addProperty("mode",mode.name());out.addProperty("state",state.name());
            if(state==State.PENDING)return out;
            out.addProperty("access",player?"player":"no_player");out.addProperty("raw36",raw);
            out.addProperty("planned36",planned);out.addProperty("protected36",protectedCost);
            out.addProperty("held36",held());out.addProperty("wouldRemove",cut);
            out.addProperty("removed",mode==Mode.SETTLE?cut:0);
            out.addProperty("unpriced",unknown);out.addProperty("watch",watch);
            if(state==State.FINAL)out.addProperty("paid36",paid);
            return out;
        }
        String summary() {
            var rule=site.rule();
            return "#"+Long.toUnsignedString(ticket.getMostSignificantBits(),16)+" "+site.table+" "+rule.profile()+" "+mode+" "+state+" cap36="+rule.cap36()
                +(state==State.PENDING?"":(" context="+(player?"player":"no_player")+" raw36="+raw
                +" planned36="+planned+" protected36="+protectedCost+" held36="+held()
                +" paid36="+(state==State.FINAL?Integer.toString(paid):"?")+" wouldRemove="+cut
                +" removed="+(mode==Mode.SETTLE?cut:0)+" unpriced="+unknown+" watch="+watch));
        }
        private boolean valid() {
            var rule=site.rule();
            if(rule==null || !Set.of("chest","trapped","barrel","cart").contains(site.kind)
                    || !site.key.startsWith(site.kind.equals("cart")?"c:":"b:"))return false;
            if(state==State.PENDING)return !player && (raw|planned|protectedCost|cut|unknown|watch|paid)==0;
            return protectedCost>=0 && protectedCost<=planned && planned<=Math.max(protectedCost,rule.cap36())
                && planned<=raw && raw<=512*64*720*36 && paid>=0 && paid<=held()
                && (state==State.FINAL || paid==0) && cut>=0 && cut<=32768 && (cut==0)==(raw==planned)
                && unknown>=0 && unknown<=32768 && watch>=0 && watch<=32768;
        }
    }
    void append(com.google.gson.JsonArray samples){for(var row:records.values())samples.add(row.report());}
    Entry get(String key){return records.get(key);}
    Entry arm(Site site,Mode mode) {
        var e=new Entry(site,UUID.randomUUID(),mode);
        if(!e.valid() || records.size()>=256 || records.putIfAbsent(site.key,e)!=null)
            throw new IllegalArgumentException("来源不支持、已登记或当前维度的 256 个试验名额已满");
        setDirty();return e;
    }
    void cancel(Site site,UUID ticket) {
        var e=get(site.key);
        if(e==null || !e.ready(site,ticket))throw new IllegalStateException("仅能撤销未使用且来源相同的登记");
        records.remove(site.key);setDirty();
    }
    boolean hold(Site site,UUID tag,ExteriorBudget.Plan p,boolean player) {
        var e=get(site.key);
        if(e==null || !e.ready(site,tag))return false;
        e.state=State.HELD;e.player=player;
        e.raw=p.raw36();e.planned=p.kept36();e.protectedCost=p.exempt36();
        e.cut=p.removed();e.unknown=p.unknown();e.watch=p.watch();
        setDirty();return true;
    }
    void finish(Entry e,int actual) {
        if(get(e.site.key)!=e || e.state!=State.HELD || actual<0 || actual>e.held())
            throw new IllegalStateException("Invalid exterior settlement");
        e.state=State.FINAL;e.paid=actual;setDirty();
    }
    @Override public CompoundTag save(CompoundTag root) {
        var rows=new ListTag();
        for(var e:records.values()) {
            var n=new CompoundTag();
            n.putString("Key",e.site.key);n.putString("Host",e.site.host);n.putString("Kind",e.site.kind);
            n.putString("Table",e.site.table);n.putLong("Seed",e.site.seed);n.putUUID("Ticket",e.ticket);
            n.putString("Mode",e.mode.name());n.putString("State",e.state.name());n.putBoolean("Player",e.player);
            n.putIntArray("Costs",new int[]{e.raw,e.planned,e.protectedCost,e.cut,e.unknown,e.watch,e.paid});
            rows.add(n);
        }
        root.put("Entries",rows);root.putInt("Version",1);return root;
    }
    static ExteriorLedger load(CompoundTag root) {
        var ledger=new ExteriorLedger();
        if(root.getInt("Version")!=1 || !(root.get("Entries") instanceof ListTag list) || list.size()>256)
            throw new IllegalArgumentException("Invalid exterior ledger");
        for(var tag:list) {
            if(!(tag instanceof CompoundTag n) || !n.contains("Seed",Tag.TAG_LONG) || !n.contains("Player",Tag.TAG_BYTE))
                throw new IllegalArgumentException("Invalid exterior record");
            var site=new Site(n.getString("Host"),n.getString("Key"),n.getString("Kind"),n.getString("Table"),n.getLong("Seed"));
            var e=new Entry(site,n.getUUID("Ticket"),Mode.valueOf(n.getString("Mode")));
            e.state=State.valueOf(n.getString("State"));e.player=n.getBoolean("Player");
            int[] a=n.getIntArray("Costs");
            if(a.length!=7)throw new IllegalArgumentException("Invalid exterior cost fields");
            e.raw=a[0];e.planned=a[1];e.protectedCost=a[2];e.cut=a[3];e.unknown=a[4];e.watch=a[5];e.paid=a[6];
            if(!e.valid() || ledger.records.put(site.key,e)!=null)throw new IllegalArgumentException("Invalid exterior entry");
        }
        return ledger;
    }
}
