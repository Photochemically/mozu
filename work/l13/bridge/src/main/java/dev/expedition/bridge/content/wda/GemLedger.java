package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.BuildingBudget.*;
import dev.expedition.bridge.domain.GemBudget.Decision;
import dev.expedition.bridge.domain.TechSupplies.Site;
import net.minecraft.nbt.*;
import net.minecraft.world.level.saveddata.SavedData;
import java.util.*;

/** One shared ledger per pocket dimension. A site is consumed before vanilla starts placing stacks. */
final class GemLedger extends SavedData {
    static final String NAME="expedition_gem_budget";
    static final String MARK="expedition_bridge:gem_source_v1";
    private final Map<UUID,Account> accounts=new HashMap<>();

    record Position(int x,int y,int z) {
        Position(Site s){this(s.x(),s.y(),s.z());}
    }

    private static final class Entry {
        final String table;
        final long seed;
        boolean used;
        int cost;
        Usage goods=Usage.ZERO;
        Entry(String table,long seed){this.table=table;this.seed=seed;}
    }

    static final class Account {
        final UUID id;
        final int pocket,tier,cap;
        final String target;
        final GemBudget.Rules rules;
        private final Map<Position,Entry> entries=new LinkedHashMap<>();
        private int spent,mask,futureWeight;
        private long gateSeed;
        private Usage limits,paid=Usage.ZERO;
        private boolean sealed;

        Account(PortalRecord p,GemBudget.Rules rules) {
            this(p.id(),p.destination().nativePocketId(),p.effectiveTier(),p.structureId(),rules);
            gateSeed=p.seed();
        }
        private Account(UUID id,int pocket,int tier,String target,GemBudget.Rules rules) {
            this.id=id;this.pocket=pocket;this.tier=tier;this.target=target;this.rules=rules;
            cap=rules.cap(target,tier);
        }

        private boolean matches(PortalRecord portal,Site site,PortalRecord.Phase phase) {
            return TechClaim.matches(portal,target,phase) && portal.id().equals(id)
                    && portal.destination().nativePocketId()==pocket && portal.effectiveTier()==tier
                    && portal.destination().bounds().contains(site.x(),site.y(),site.z());
        }

        boolean stamp(PortalRecord portal,Site site,long seed,CompoundTag data) {
            if(sealed || data.contains(MARK) || !matches(portal,site,PortalRecord.Phase.GENERATING)
                    || !GemBudget.eligible(target,site.table())
                    || entries.putIfAbsent(new Position(site),new Entry(site.table(),seed))!=null)return false;
            var mark=new CompoundTag();
            mark.putUUID("Portal",id);mark.putInt("Pocket",pocket);
            mark.putInt("X",site.x());mark.putInt("Y",site.y());mark.putInt("Z",site.z());
            data.put(MARK,mark);
            return true;
        }
        int count(){return entries.size();}
        int remainingUnits(){return limits==null?0:limits.units()-paid.units()-spent*BuildingBudget.UNIT;}
        int remaining(){return limits==null?cap-spent:Math.min(cap-spent,remainingUnits()/BuildingBudget.UNIT);}
        private void seal(boolean restoring) {
            if(rules.settlement()) {
                if(!restoring)mask=BuildingBudget.gates(entries.values().stream().map(e->e.table).sorted().toList(),tier,gateSeed);
                limits=BuildingBudget.limits(target,tier,mask);
                for(var e:entries.values()) {
                    if(!e.goods.fits(limits))throw new IllegalArgumentException("Invalid site usage");
                    if(!e.used)futureWeight+=BuildingBudget.weight(e.table);
                    paid=paid.plus(e.goods);
                    if(!paid.fits(limits) || remainingUnits()<0)throw new IllegalArgumentException("Overspent building");
                }
            }
            sealed=true;
        }
    }

    boolean register(Account a) {
        if(a.sealed || a.count()==0 || accounts.containsKey(a.id))return false;
        a.seal(false);
        accounts.put(a.id,a);
        setDirty();
        return true;
    }

    static UUID marker(CompoundTag data,Site site,PortalRecord portal) {
        var m=data.getCompound(MARK);
        if(portal==null || portal.destination()==null || !m.hasUUID("Portal"))return null;
        for(String key:List.of("X","Y","Z","Pocket"))if(!m.contains(key,Tag.TAG_INT))return null;
        if(m.getInt("X")!=site.x() || m.getInt("Y")!=site.y() || m.getInt("Z")!=site.z()
                || m.getInt("Pocket")!=portal.destination().nativePocketId())return null;
        return m.getUUID("Portal");
    }

    final class Receipt {
        final Decision decision;
        final Account account;
        private final Entry entry;
        private boolean closed,reserved;
        Receipt(Account a,Entry e,Decision decision) {this.account=a;this.entry=e;this.decision=decision;}
        boolean reject(){return decision==Decision.OVER_BUDGET || decision==Decision.OVER_TIER || decision==Decision.REPLAY;}
        boolean settlesGoods(){return account.rules.settlement();}
        Plan hold(List<Line> lines) {
            if(closed || reserved || !settlesGoods())throw new IllegalStateException("Invalid goods reservation");
            reserved=true;
            if(decision==Decision.REPLAY)return BuildingBudget.plan(lines,account.limits,account.limits,0,1,0);
            var plan=BuildingBudget.plan(lines,account.limits,account.paid,account.spent,
                    BuildingBudget.weight(entry.table),account.futureWeight);
            entry.goods=plan.held();
            account.paid=account.paid.plus(entry.goods);
            setDirty();
            return plan;
        }
        int finish(boolean delivered){return finish(delivered,Usage.ZERO);}
        int finish(boolean delivered,Usage actual) {
            if(closed || decision==Decision.REPLAY)return 0;
            var refund=entry.goods.minus(actual);
            if(!actual.fits(entry.goods) || !refund.fits(entry.goods))
                throw new IllegalArgumentException("Invalid goods delivery");
            closed=true;
            if(!refund.equals(Usage.ZERO)) {
                account.paid=account.paid.minus(refund);
                entry.goods=actual;
                setDirty();
            }
            if(decision==Decision.HOLD && !delivered) {
                account.spent-=entry.cost;
                entry.cost=0;
                setDirty();
            }
            return entry.cost;
        }
    }

    Receipt open(PortalRecord portal,Site site,long seed,UUID marker,int price) {
        Account a=accounts.get(marker);
        if(a==null || !a.matches(portal,site,PortalRecord.Phase.READY))return null;
        Entry e=a.entries.get(new Position(site));
        if(e==null || !e.table.equals(site.table()) || e.seed!=seed)return null;
        if(e.used)return new Receipt(a,e,Decision.REPLAY);
        Decision decision=GemBudget.decide(a.tier,a.remaining(),price);
        e.used=true;
        if(a.rules.settlement())a.futureWeight-=BuildingBudget.weight(e.table);
        if(decision==Decision.HOLD) {
            e.cost=price;
            a.spent+=price;
        }
        setDirty();
        return new Receipt(a,e,decision);
    }

    @Override public CompoundTag save(CompoundTag root) {
        boolean shared=accounts.values().stream().anyMatch(a->a.rules.settlement());
        root.putInt("Version",shared?2:1);
        ListTag groups=new ListTag();
        for(var a:accounts.values()) {
            var n=new CompoundTag();
            n.putUUID("Portal",a.id);n.putInt("Pocket",a.pocket);n.putInt("Tier",a.tier);
            n.putString("Target",a.target);n.putInt("Share",a.rules.percent());
            if(shared)n.putInt("Mode",a.rules.settlement()?1:0);
            if(a.rules.settlement())n.putInt("Gates",a.mask);
            var sites=new ListTag();
            a.entries.forEach((p,e)->{
                var s=new CompoundTag();
                s.putInt("X",p.x());s.putInt("Y",p.y());s.putInt("Z",p.z());
                s.putString("Table",e.table);s.putLong("Seed",e.seed);
                s.putBoolean("Used",e.used);s.putInt("Paid",e.cost);
                if(a.rules.settlement())s.putIntArray("Goods",e.goods.fields());
                sites.add(s);
            });
            n.put("Sites",sites);groups.add(n);
        }
        root.put("Accounts",groups);
        return root;
    }

    static GemLedger load(CompoundTag root) {
        var ledger=new GemLedger();
        int version=integer(root,"Version");
        if(version!=1 && version!=2)throw new IllegalArgumentException("Unsupported gem ledger");
        for(Tag tag:list(root,"Accounts")) {
            var n=(CompoundTag)tag;
            int mode=version==1?0:integer(n,"Mode");
            if(mode<0 || mode>1 || (mode==1)!=n.contains("Gates") || (version==1 && n.contains("Mode")))
                throw new IllegalArgumentException("Invalid ledger mode");
            var a=new Account(n.getUUID("Portal"),integer(n,"Pocket"),integer(n,"Tier"),
                    n.getString("Target"),new GemBudget.Rules(integer(n,"Share"),mode==1));
            if(mode==1)a.mask=integer(n,"Gates");
            for(Tag raw:list(n,"Sites")) {
                var s=(CompoundTag)raw;
                var pos=new Position(integer(s,"X"),integer(s,"Y"),integer(s,"Z"));
                Entry e=new Entry(s.getString("Table"),s.getLong("Seed"));
                e.cost=integer(s,"Paid");e.used=s.getBoolean("Used");
                if(mode==1)e.goods=Usage.from(s.getIntArray("Goods"));
                if((mode==0 && s.contains("Goods")) || ((!e.used || e.goods.units()==0) && !e.goods.equals(Usage.ZERO)))
                    throw new IllegalArgumentException("Unexpected goods debit");
                if(!s.contains("Seed",Tag.TAG_LONG) || !s.contains("Used",Tag.TAG_BYTE)
                        || !GemBudget.eligible(a.target,e.table) || a.entries.putIfAbsent(pos,e)!=null
                        || (e.cost!=0 && (!e.used || GemBudget.decide(a.tier,a.remaining(),e.cost)!=Decision.HOLD)))
                    throw new IllegalArgumentException("Invalid gem source");
                a.spent+=e.cost;
            }
            if(a.count()==0 || ledger.accounts.putIfAbsent(a.id,a)!=null)
                throw new IllegalArgumentException("Repeated or empty gem account");
            a.seal(true);
        }
        ledger.setDirty(false);
        return ledger;
    }

    private static ListTag list(CompoundTag n,String k) {
        if(n.get(k) instanceof ListTag l && (l.isEmpty() || l.getElementType()==Tag.TAG_COMPOUND))return l;
        throw new IllegalArgumentException("Invalid list "+k);
    }
    private static int integer(CompoundTag n,String k) {
        if(!n.contains(k,Tag.TAG_INT))throw new IllegalArgumentException("Missing gem field "+k);
        return n.getInt(k);
    }
}
