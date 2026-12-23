package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.ExteriorBudget;
import dev.expedition.bridge.domain.FoundryBudget;
import dev.expedition.bridge.domain.ExteriorStructure;
import dev.expedition.bridge.domain.ExteriorStructure.*;
import net.minecraft.nbt.*;
import net.minecraft.world.level.saveddata.SavedData;
import java.util.*;

/** Per-dimension, bounded acceptance records. No re-enrolment or recovery of a consumed roll. */
final class ExteriorLedger extends SavedData {
    static final String NAME="expedition_exterior_v1";
    static final String MARK="expedition_bridge:exterior_ticket_v1";
    // DimensionDataStorage can return null for an unreadable file. Never replace it with an empty ledger.
    static void requireNew(java.nio.file.Path dimension) {
        var file=dimension.resolve("data").resolve(NAME+".dat");
        if(!java.nio.file.Files.notExists(file,java.nio.file.LinkOption.NOFOLLOW_LINKS))
            throw new IllegalStateException("外部账本已存在但未能读取，停止登记，请先检查存档");
    }
    private final Map<String,Entry> records=new LinkedHashMap<>();
    enum Mode { SURVEY, SETTLE }
    enum State { PENDING, HELD, FINAL }
    record Site(String host,String key,String kind,String table,long seed) {
        ExteriorBudget.Rule rule(){return dev.expedition.bridge.domain.EngineerLoot.rule(host,table,kind);}
    }
    record Member(Site site,int floor) {
        Risk risk(String id) {
            if(id.startsWith(RoomOrigin.PREFIX)) {
                if(floor!=0 || !RoomOrigin.member(id,site))throw new IllegalArgumentException("Invalid monster room source");
                return ExteriorStructure.monsterRoom();
            }
            String[] parts=id.split("/",-1);
            boolean rail=parts[0].equals("rail");
            if(parts.length!=(rail?5:4) || parts[1].isBlank() || id.length()>240 || Math.abs((long)floor)>128 || site.rule()==null
                    || !Integer.toString(Integer.parseInt(parts[2])).equals(parts[2])
                    || !Integer.toString(Integer.parseInt(parts[3])).equals(parts[3])
                    || (rail && (!parts[1].equals("lostcities:rail") || !parts[4].equals(Integer.toString(floor)))))
                throw new IllegalArgumentException("Invalid building identity");
            if(parts[0].equals("vanilla")) {
                var r=ExteriorStructure.vanilla(site.table);
                if(floor==0 && ExteriorStructure.matches(r,parts[1]))return r;
            } else if(parts[0].equals("city") || parts[0].equals("rail")) {
                var r=ExteriorStructure.city(site.table,floor);
                if(r!=null && parts[0].equals(site.rule().profile()))return r;
            }
            throw new IllegalArgumentException("Building source mismatch");
        }
    }
    static final class Pool {
        final String id;
        final List<Entry> entries;
        final Limits limits;
        Pool(String id,List<Entry> items) {
            if(id.startsWith(RoomOrigin.PREFIX) && items.size()>2)throw new IllegalArgumentException("Oversized monster room");
            this.id=id;entries=List.copyOf(items);
            String run=entries.get(0).discovery;
            if(entries.stream().allMatch(e->e.detached) || entries.stream().anyMatch(e->e.detached
                    && (e.discovery==null || !e.site.key.startsWith("b:") || !(id.startsWith("vanilla/") || id.startsWith("city/")))))
                throw new IllegalArgumentException("Missing live witness");
            if(entries.stream().anyMatch(e->e.balanced!=entries.get(0).balanced || e.scale!=entries.get(0).scale))
                throw new IllegalArgumentException("Mixed supplement controls");
            if((run!=null && !run.matches("[0-9a-f]{16}")) || entries.stream().anyMatch(e->!Objects.equals(run,e.discovery)))
                throw new IllegalArgumentException("Inconsistent discovery evidence");
            var stock=entries.get(0).foundryStock;
            if(entries.stream().anyMatch(e->!Objects.equals(stock,e.foundryStock)))
                throw new IllegalArgumentException("Inconsistent foundry materials");
            limits=ExteriorStructure.limits(entries.stream().map(e->e.risk).toList(),stock);
            var quotas=FoundryBudget.FAMILY.equals(entries.get(0).risk.family())?FoundryBudget.shares(entries.stream()
                    .map(e->new FoundryBudget.Chest(e.ticket,e.site.table,e.site.seed)).toList(),stock):Map.<UUID,FoundryBudget.Quota>of();
            for(int i=0;i<entries.size();i++) {
                var e=entries.get(i);
                if(e.mode!=entries.get(0).mode || !e.site.host.equals(entries.get(0).site.host))
                    throw new IllegalArgumentException("Mixed settlement modes or hosts");
                e.pool=this;e.share=limits.shares().get(i);
                e.foundry=quotas.get(e.ticket);
            }
        }
        // Only real unspent units can subsidize another box. Survey uses the proposed debits.
        Allowance available(Entry current) {
            long funds=limits.cap36(),dynamic=limits.dynamic36();
            for(var e:entries) {
                if(e==current)continue;
                if(e.state==State.PENDING) {
                    funds-=e.share.base36();dynamic-=e.share.dynamic36();
                } else {
                    boolean actual=e.mode==Mode.SETTLE && e.state==State.FINAL;
                    // A protected map/template may exceed this site's allowance, never another site's reservation.
                    // The per-building advance can never increase the opening
                    // site's cap, only keep it out of followers' base shares.
                    funds-=e.committed()-e.openingDebit();
                    dynamic-=actual?e.paidBonus:e.granted;
                }
            }
            return ExteriorStructure.available(current.risk,current.share,funds,dynamic);
        }
        void validate() {
            long spent=0,exception=0,bonuses=0;
            boolean first=false;
            int advance=0;
            for(var row:entries)if(row.hasOpening()){
                if(first || row.scale!=4)throw new IllegalArgumentException("Multiple opening claims");
                first=true;advance=row.openingDebit();
                if(advance>FutureReserve.FIRST)throw new IllegalArgumentException("Oversized opening claim");
            }
            for(var e:entries) {
                if(e.state==State.PENDING) {
                    spent+=e.share.base36();bonuses+=e.share.dynamic36();continue;
                }
                var ceiling=ExteriorStructure.available(e.risk,e.share,e.risk.limit36(),e.risk.dynamic36());
                if(e.limit>ceiling.total() || e.dynamicLimit>ceiling.dynamic())
                    throw new IllegalArgumentException("Invalid carry allowance");
                boolean actual=e.mode==Mode.SETTLE && e.state==State.FINAL;
                spent+=(actual?e.heldBase():e.planned)+e.extraDebit();
                exception+=Math.max(0,(actual?e.heldBase():e.planned)-e.limit);
                bonuses+=actual?e.paidBonus:e.granted;
            }
            if(spent>limits.cap36()+exception+advance || bonuses>limits.dynamic36())
                throw new IllegalArgumentException("Overdrawn building");
        }
    }
    static final class Entry {
        Pool pool;
        String discovery;
        boolean detached,balanced;
        int scale;
        // Present only for a live, synchronous write. Never restore a callback.
        private BuildingDiscovery writingRun;
        final Map<String,SharedRewardLimit> supplements=new LinkedHashMap<>();
        SourceReceipt sources;
        PriceGaps priceGaps;
        PersonalParcel parcel;
        boolean interrupted;
        String label(){return Long.toUnsignedString(ticket.getMostSignificantBits(),16);}
        private int retained(){return parcel==null?0:parcel.debit;}
        private boolean validParcel(){
            return parcel==null || mode==Mode.SETTLE && player && state==State.FINAL && sources!=null
                    && parcel.valid(site.table) && sources.missingPersonal()==parcel.count && parcel.debit<=protectedCost
                    && (long)paid+parcel.debit<=planned;
        }
        LateEvidence menu;
        boolean forgeScreen;
        String menuPath,menuOwner;
        final Map<String,OpeningGrant> deliveries=new LinkedHashMap<>();
        int extraDebit(){
            int sum=menu==null?0:menu.debit36();
            for(var g:deliveries.values())sum+=g.charged(mode);
            return sum;
        }
        boolean acceptsDelivery(){
            return player && state==State.FINAL && menu!=null &&
                    (menu.status()==LateEvidence.Status.CLEAN || menu.status()==LateEvidence.Status.ADDED);
        }
        private boolean validDeliveries(int cap){
            if(deliveries.isEmpty())return true;
            if(!acceptsDelivery() || deliveries.size()>OpeningGrant.MAX || extraDebit()>Math.max(0,cap-heldBase()))return false;
            for(var g:deliveries.values())
                if(((g.proof()==OpeningGrant.Proof.LEGACY)!=(menuOwner==null)) || !g.valid(mode,site.table) || g.room()>Math.max(0,cap-heldBase()-menu.debit36()))return false;
            return true;
        }
        boolean hasOpening(){
            boolean found=false;
            int index=0;
            for(var q:supplements.values()){
                if(q.reserve()!=null && q.reserve().opener()){
                    if(index!=0)throw new IllegalArgumentException("Late opening claim");
                    found=true;
                }
                index++;
            }
            return found;
        }
        int openingDebit(){
            if(!hasOpening())return 0;
            var g=deliveries.get(supplements.keySet().iterator().next());
            if(g==null)throw new IllegalArgumentException("Missing opening grant");
            return g.charged(mode);
        }
        int committed(){
            if(state==State.PENDING)return share.base36();
            return Math.min(limit,(mode==Mode.SETTLE && state==State.FINAL?heldBase():planned)+extraDebit());
        }
        int headroom(){
            int cap=pool==null?site.rule().cap36():Math.min(limit,pool.available(this).total());
            return Math.max(0,cap-heldBase()-extraDebit());
        }
        boolean settled(){return state==State.FINAL;}
        int paidUnits(){return paid;}
        private int heldBase(){return mode==Mode.SETTLE?paid+retained():planned;}
        Risk risk;
        Share share;
        FoundryBudget.Quota foundry;
        FoundryBudget.Stock foundryStock;
        int floor,limit,dynamicLimit,asked,granted,paidBonus,conversion,extra,gem,restored,refused,ambiguous;
        void member(String group,int floor) {
            this.floor=floor;risk=new Member(site,floor).risk(group);
        }
        int[] terms(){return new int[]{floor,limit,dynamicLimit,asked,granted,paidBonus,conversion,extra,gem,restored,refused,ambiguous};}
        void restore(String group,int[] data) {
            if(data.length!=12)throw new IllegalArgumentException("Missing building terms");
            member(group,data[0]);limit=data[1];dynamicLimit=data[2];asked=data[3];granted=data[4];
            paidBonus=data[5];conversion=data[6];extra=data[7];gem=data[8];restored=data[9];refused=data[10];ambiguous=data[11];
        }
        private boolean validBonus() {
            if(risk==null)return true;
            int[] data=terms();
            for(int i=1;i<data.length;i++)if(data[i]<0 || (state==State.PENDING && data[i]!=0) || (i>=6 && data[i]>512))return false;
            return limit<=risk.limit36() && dynamicLimit<=Math.min(limit,risk.dynamic36()) && asked<=raw
                && granted<=Math.min(asked,Math.min(dynamicLimit,planned)) && paidBonus<=Math.min(paid,mode==Mode.SURVEY?asked:granted)
                && restored<=conversion && refused<=extra+gem && refused<=cut && conversion+extra+gem<=512
                && ((asked==0)==(conversion+extra+gem==0))
                && planned-granted<=raw-asked && protectedCost<=planned-granted
                && paid+retained()-paidBonus<=held()-(mode==Mode.SURVEY?asked:granted);
        }
        final Site site;
        final UUID ticket;
        final Mode mode;
        private State state=State.PENDING;
        private boolean player;
        private int raw,planned,protectedCost,cut,unknown,watch,paid;
        Entry(Site site,UUID ticket,Mode mode){this.site=site;this.ticket=ticket;this.mode=mode;}
        boolean pending(){return state==State.PENDING;}
        boolean ready(Site source,UUID tag) {return state==State.PENDING && ticket.equals(tag) && site.equals(source);}
        int held(){return mode==Mode.SURVEY?raw:planned;}
        com.google.gson.JsonObject report() {
            var out=new com.google.gson.JsonObject();
            // This random sample label is unrelated to player, minecart and world IDs. Never export the ticket or seed.
            out.addProperty("sample",label());
            if(parcel!=null)out.add("parcel",parcel.report());
            if(interrupted)out.addProperty("interrupted",true);
            out.addProperty("host",site.host);out.addProperty("kind",site.kind);out.addProperty("root",site.table);
            out.addProperty("profile",site.rule().profile());out.addProperty("cap36",site.rule().cap36());
            out.addProperty("mode",mode.name());out.addProperty("state",state.name());
            if(pool!=null) {
                var b=new com.google.gson.JsonObject();
                if(discovery!=null)b.addProperty("discovery",discovery);
                if(detached)b.addProperty("detached",true);
                if(balanced){
                    var shared=new com.google.gson.JsonObject();
                    supplements.forEach((k,q)->shared.add(k,q.report()));
                    b.add("shared",shared);
                    if(scale!=0)b.addProperty("scale",scale);
                }
                b.addProperty("id",pool.id);b.addProperty("family",risk.family());b.addProperty("grade",risk.grade());
                b.addProperty("floor",floor);b.addProperty("sites",pool.entries.size());b.addProperty("limit36",risk.limit36());
                b.addProperty("budget36",pool.limits.cap36());b.addProperty("dynamic36",pool.limits.dynamic36());
                b.addProperty("share36",share.base36());b.addProperty("bonusShare36",share.dynamic36());
                if(foundry!=null){
                    b.addProperty("foundryScrapUnits",foundry.fragments());
                    b.addProperty("foundryLooseDiamonds",foundry.diamonds());
                    b.addProperty("foundryDebris",foundryStock.debris());
                    b.addProperty("foundryGoldBlocks",foundryStock.goldBlocks());
                    b.addProperty("foundryGoldOre",foundryStock.goldOre());
                    b.addProperty("foundryStock36",foundryStock.units());
                }
                if(state!=State.PENDING) {
                    b.addProperty("allowed36",limit);b.addProperty("bonusLimit36",dynamicLimit);
                    b.addProperty("asked36",asked);b.addProperty("granted36",granted);
                    if(state==State.FINAL)b.addProperty("paidBonus36",paidBonus);
                    b.addProperty("conversions",conversion);b.addProperty("extras",extra);b.addProperty("gems",gem);
                    b.addProperty("wouldRestore",restored);b.addProperty("wouldBlock",refused);b.addProperty("ambiguous",ambiguous);
                }
                out.add("building",b);
            }
            if(sources!=null)out.add("sources",sources.report());
            if(priceGaps!=null)out.add("priceGaps",priceGaps.report());
            if(menu!=null)out.add("menu",menu.report());
            if(forgeScreen)out.addProperty("forgeScreen",true);
            if(menuPath!=null)out.addProperty("menuPath",menuPath);
            if(menuOwner!=null)out.addProperty("menuOwner",menuOwner);
            if(!deliveries.isEmpty()){
                var rows=new com.google.gson.JsonArray();
                deliveries.values().forEach(g->rows.add(g.report(mode)));
                out.add("deliveries",rows);
            }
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
                +(pool==null?"":" group="+pool.id+" grade="+risk.grade()+" pool36="+pool.limits.cap36()+" bonus36="+paidBonus)
                +(state==State.PENDING?"":(" context="+(player?"player":"no_player")+" raw36="+raw
                +" planned36="+planned+" protected36="+protectedCost+" held36="+held()
                +" paid36="+(state==State.FINAL?Integer.toString(paid):"?")+" wouldRemove="+cut
                +" removed="+(mode==Mode.SETTLE?cut:0)+" unpriced="+unknown+" watch="+watch))
                +(interrupted?" interrupted":"")+(parcel==null?"":" parcel="+parcel.status()+" retained36="+retained())
                +(menu==null?"":" menu="+menu.status()+" added="+menu.added()+" removedLater="+menu.removed()
                        +" lateValue36="+menu.value36()+" lateDebit36="+menu.debit36())
                +(deliveries.isEmpty()?"":" offers="+deliveries.size()+" offerDebit36="+(extraDebit()-menu.debit36()));
        }
        private boolean valid() {
            var rule=site.rule();
            if((FoundryBudget.limit(site.table)>0)!=(foundryStock!=null)||foundryStock!=null&&risk==null)return false;
            if(sources!=null && !sources.valid(site,risk,limit,protectedCost,state,mode,player,raw,planned))return false;
            if(priceGaps!=null && (state==State.PENDING || priceGaps.size()!=unknown))return false;
            if(!validParcel())return false;
            if(menuOwner!=null && (menuPath==null || !Set.of("PLAYER_SLOTS","OPENER_ONLY").contains(menuOwner)))return false;
            if(menuPath!=null && (menu==null || !player
                    || !Set.of(LateEvidence.Status.ADDED,LateEvidence.Status.CLEAN,LateEvidence.Status.MIXED).contains(menu.status())
                    || !HandlerPath.valid(menuPath,dev.expedition.bridge.domain.EngineerLoot.crate(site.kind),
                            site.kind.equals("chest") || site.kind.equals("trapped"))))return false;
            if(forgeScreen && (!player || menu==null || menu.status()==LateEvidence.Status.OUTSIDE_MENU))return false;
            if(menu!=null && (state!=State.FINAL || rule==null || !menu.valid(player,risk==null?rule.cap36():limit,heldBase())))return false;
            if(menu!=null && risk==null && menu.status()==LateEvidence.Status.ADDED
                    && menu.debit36()!=Math.min(menu.value36(),Math.max(0,rule.cap36()-heldBase())))return false;
            if(rule==null || !validDeliveries(risk==null?rule.cap36():limit) || !validBonus()
                    || !site.key.startsWith(site.kind.equals("cart")?"c:":"b:"))return false;
            if(state==State.PENDING)return !player && (raw|planned|protectedCost|cut|unknown|watch|paid)==0;
            return protectedCost>=0 && protectedCost<=planned && planned<=Math.max(protectedCost,risk==null?rule.cap36():limit)
                && planned<=raw && raw<=512*64*720*36 && paid>=0 && paid<=held()
                && (state==State.FINAL || paid==0) && cut>=0 && cut<=32768 && ((cut==0 && restored==0)==(raw==planned))
                && unknown>=0 && unknown<=32768 && watch>=0 && watch<=32768;
        }
    }
    void append(com.google.gson.JsonArray samples){for(var row:records.values())samples.add(row.report());}
    Entry get(String key){return records.get(key);}
    Collection<Entry> entries(){return Collections.unmodifiableCollection(records.values());}
    final Map<String,Pool> pools=new LinkedHashMap<>();
    Pool enroll(String id,List<Member> members,Mode mode) {
        return enroll(id,members,mode,null);
    }
    Pool enroll(String id,List<Member> members,Mode mode,String discovery) {
        return enroll(id,members,mode,discovery,Map.of());
    }
    Pool enroll(String id,List<Member> members,Mode mode,String discovery,Map<String,UUID> detached) {
        return enroll(id,members,mode,discovery,detached,null);
    }
    Pool enroll(String id,List<Member> members,Mode mode,String discovery,Map<String,UUID> detached,FoundryBudget.Stock stock) {
        var tokens=new HashSet<>(detached.values());
        if(tokens.contains(null) || tokens.size()!=detached.size()
                || records.values().stream().anyMatch(e->tokens.contains(e.ticket)))
            throw new IllegalArgumentException("Invalid remote token");
        if(members.isEmpty() || members.size()+records.size()>256 || pools.containsKey(id))
            throw new IllegalArgumentException("建筑已有登记、无待开箱或超过本维度的试验上限");
        var staged=new LinkedHashMap<String,Entry>();
        for(var member:members) {
            var token=detached.get(member.site.key);
            var e=new Entry(member.site,token==null?UUID.randomUUID():token,mode);
            e.member(id,member.floor);e.discovery=discovery;e.detached=token!=null;e.foundryStock=stock;
            if(!e.valid() || records.containsKey(e.site.key) || staged.put(e.site.key,e)!=null)
                throw new IllegalArgumentException("重复或无效箱位，未登记整组");
        }
        if(!staged.keySet().containsAll(detached.keySet()))throw new IllegalArgumentException("Extra remote member");
        var pool=new Pool(id,new ArrayList<>(staged.values()));
        records.putAll(staged);pools.put(id,pool);setDirty();return pool;
    }
    void withdraw(Pool pool) {
        if(pools.get(pool.id)!=pool || pool.entries.stream().anyMatch(e->e.state!=State.PENDING))
            throw new IllegalStateException("已消耗的建筑不能撤销");
        for(var e:pool.entries)records.remove(e.site.key);
        pools.remove(pool.id);setDirty();
    }
    Entry arm(Site site,Mode mode) {
        var e=new Entry(site,UUID.randomUUID(),mode);
        if(!e.valid() || records.size()>=256 || records.putIfAbsent(site.key,e)!=null)
            throw new IllegalArgumentException("来源不支持、已登记或当前维度的 256 个试验名额已满");
        setDirty();return e;
    }
    void cancel(Site site,UUID ticket) {
        var e=get(site.key);
        if(e==null || e.pool!=null || !e.ready(site,ticket))throw new IllegalStateException("仅能撤销未使用且来源相同的登记");
        records.remove(site.key);setDirty();
    }
    boolean hold(Site site,UUID tag,ExteriorBudget.Plan p,boolean player) {
        var e=get(site.key);
        if(e==null || e.pool!=null || !e.ready(site,tag))return false;
        return reserve(e,p,player);
    }
    boolean hold(Site site,UUID tag,Allowance room,Result plan,int ambiguous,boolean player) {
        var e=get(site.key);
        if(e==null || e.pool==null || !e.ready(site,tag) || !e.pool.available(e).equals(room))return false;
        e.limit=room.total();e.dynamicLimit=room.dynamic();
        e.asked=plan.asked36();e.granted=plan.granted36();e.conversion=plan.conversions();
        e.extra=plan.extras();e.gem=plan.gems();e.restored=plan.downgraded();e.refused=plan.refused();
        e.ambiguous=ambiguous;
        return reserve(e,plan.plan(),player);
    }
    private boolean reserve(Entry e,ExteriorBudget.Plan p,boolean player) {
        e.state=State.HELD;e.player=player;
        e.raw=p.raw36();e.planned=p.kept36();e.protectedCost=p.exempt36();
        e.cut=p.removed();e.unknown=p.unknown();e.watch=p.watch();
        setDirty();return true;
    }
    void finish(Entry e,int actual){finish(e,actual,0);}
    void finish(Entry e,int actual,int bonus){finish(e,actual,bonus,null);}
    void finish(Entry e,int actual,int bonus,PersonalParcel parcel) {
        if(e.interrupted)throw new IllegalStateException("Interrupted fill cannot be replayed");
        int allocated=e.mode==Mode.SURVEY?e.asked:e.granted;
        if(bonus<0 || bonus>actual || bonus>allocated || actual-bonus>e.held()-allocated)
            throw new IllegalStateException("Invalid dynamic settlement");
        if(get(e.site.key)!=e || e.state!=State.HELD || actual<0 || actual>e.held())
            throw new IllegalStateException("Invalid exterior settlement");
        if(parcel!=null && (e.mode!=Mode.SETTLE || !e.player || e.sources==null || !parcel.valid(e.site.table)
                || parcel.status()!=PersonalParcel.Status.READY || parcel.count!=e.sources.missingPersonal()
                || parcel.debit>e.protectedCost || parcel.debit>e.held()-allocated-(actual-bonus)))
            throw new IllegalStateException("Invalid personal reserve");
        e.parcel=parcel;e.state=State.FINAL;e.paid=actual;e.paidBonus=bonus;setDirty();
    }
    boolean beginMenu(Entry e,boolean bound){
        if(get(e.site.key)!=e || e.state!=State.FINAL || e.menu!=null)return false;
        var status=!e.player?LateEvidence.Status.NO_PLAYER:bound?LateEvidence.Status.OBSERVING:LateEvidence.Status.OUTSIDE_MENU;
        e.menu=LateEvidence.empty(status);setDirty();return status==LateEvidence.Status.OBSERVING;
    }
    void completeMenu(Entry e,LateEvidence receipt){
        if(get(e.site.key)!=e || e.interrupted || e.state!=State.FINAL || e.menu==null || e.menu.status()!=LateEvidence.Status.OBSERVING
                || receipt.status()==LateEvidence.Status.OBSERVING || receipt.status()==LateEvidence.Status.OUTSIDE_MENU
                || !receipt.valid(e.player,e.pool==null?e.site.rule().cap36():e.limit,e.heldBase())
                || receipt.debit36()!=(receipt.status()==LateEvidence.Status.ADDED?Math.min(receipt.value36(),e.headroom()):0))
            throw new IllegalStateException("Invalid first-open handoff");
        e.menu=receipt;setDirty();
    }
    OpeningGrant enqueue(Entry e,OpeningGrant.Offer offer){
        if(get(e.site.key)!=e || !e.acceptsDelivery() || !offer.fits(e.site.table)
                || e.deliveries.size()>=OpeningGrant.MAX)return null;
        var g=e.menuOwner==null?OpeningGrant.waitFor(offer):OpeningGrant.bound(offer);
        if(e.deliveries.putIfAbsent(offer.key(),g)!=null)return null;
        setDirty();return g;
    }
    private OpeningGrant advance(Entry e,OpeningGrant current,OpeningGrant next){
        String key=current.offer().key();
        if(get(e.site.key)!=e || e.deliveries.get(key)!=current || !next.valid(e.mode,e.site.table))
            throw new IllegalStateException("Stale reward");
        e.deliveries.put(key,next);setDirty();
        if(e.writingRun!=null && e.supplements.containsKey(key)){
            e.writingRun.decision(e);
            if(e.supplements.keySet().stream().noneMatch(k->e.deliveries.get(k).state()==OpeningGrant.State.WRITING))
                e.writingRun=null;
        }
        return next;
    }
    OpeningGrant start(Entry e,OpeningGrant g){return start(e,g,null,null,-1);}
    OpeningGrant start(Entry e,OpeningGrant g,BuildingDiscovery d,UUID player,long now){
        if(!e.balanced || g.offer().to()!=OpeningGrant.To.PLAYER)return advance(e,g,g.start(e.mode,e.headroom()));
        var q=SharedRewardLimit.next(this,d,e,player,now);
        var next=advance(e,g,g.start(e.mode,Math.min(e.headroom(),q.available())));
        e.supplements.put(g.offer().key(),q);
        if(next.state()==OpeningGrant.State.WRITING)e.writingRun=d;
        d.decision(e);
        return next;
    }
    OpeningGrant end(Entry e,OpeningGrant g,int paid){return advance(e,g,g.end(e.mode,paid));}
    void detach(Entry e,OpeningGrant g,OpeningGrant.Proof proof){
        advance(e,g,g.stop(OpeningGrant.State.DETACHED,proof));
    }
    void stop(Entry e,OpeningGrant g,OpeningGrant.State why){advance(e,g,g.stop(why));}
    @Override public CompoundTag save(CompoundTag root) {
        var rows=new ListTag();
        for(var e:records.values()) {
            var n=new CompoundTag();
            n.putString("Key",e.site.key);n.putString("Host",e.site.host);n.putString("Kind",e.site.kind);
            n.putString("Table",e.site.table);n.putLong("Seed",e.site.seed);n.putUUID("Ticket",e.ticket);
            n.putString("Mode",e.mode.name());n.putString("State",e.state.name());n.putBoolean("Player",e.player);
            n.putIntArray("Costs",new int[]{e.raw,e.planned,e.protectedCost,e.cut,e.unknown,e.watch,e.paid});
            if(e.sources!=null)n.put("Sources",e.sources.save());
            if(e.priceGaps!=null)n.put("PriceGaps",e.priceGaps.save());
            if(e.parcel!=null)n.put("Parcel",e.parcel.save());
            if(e.menu!=null)n.put("Menu",e.menu.save());
            if(e.forgeScreen)n.putBoolean("ForgeScreen",true);
            if(e.menuPath!=null)n.putString("MenuPath",e.menuPath);
            if(e.menuOwner!=null)n.putString("MenuOwner",e.menuOwner);
            if(!e.deliveries.isEmpty()){
                var list=new ListTag();e.deliveries.values().forEach(g->list.add(g.save()));
                n.put("Deliveries",list);
            }
            if(e.pool!=null) {
                if(e.discovery!=null)n.putString("Discovery",e.discovery);
                if(e.detached)n.putBoolean("Detached",true);
                if(e.balanced){
                    var shared=new ListTag();e.supplements.forEach((k,q)->shared.add(q.save(k)));
                    n.put("Shared",shared);
                    if(e.scale!=0)n.putInt("Scale",e.scale);
                }
                n.putString("Group",e.pool.id);n.putIntArray("Terms",e.terms());
                if(e.foundryStock!=null)n.putIntArray("FoundryStockV1",e.foundryStock.pack());
                n.putIntArray("Limits",new int[]{e.pool.entries.size(),e.pool.limits.cap36(),e.pool.limits.dynamic36(),
                        e.share.base36(),e.share.dynamic36(),e.risk.grade(),e.risk.limit36()});
            }
            rows.add(n);
        }
        root.put("Entries",rows);
        // Keep old ledgers readable, but do not let a pre-parcel reader silently discard escrow.
        int parcels=(int)records.values().stream().filter(e->e.parcel!=null).count();
        int shared=(int)records.values().stream().filter(e->e.balanced).count();
        int scaled=(int)records.values().stream().filter(e->e.scale!=0).count();
        int starter=(int)records.values().stream().filter(e->e.scale==4).count();
        if(starter>0)root.putInt("StarterCount",starter);else root.remove("StarterCount");
        int guarded=(int)records.values().stream().filter(e->e.scale>=3).count();
        if(guarded>0)root.putInt("GuardedCount",guarded);else root.remove("GuardedCount");
        root.putInt("Version",starter>0?7:guarded>0?6:scaled>0?5:shared>0?4:parcels>0?3:pools.isEmpty()?1:2);
        if(scaled>0)root.putInt("ScaledCount",scaled);else root.remove("ScaledCount");
        if(shared>0)root.putInt("SharedCount",shared);else root.remove("SharedCount");
        if(parcels>0)root.putInt("ParcelCount",parcels);else root.remove("ParcelCount");
        return root;
    }
    static ExteriorLedger load(CompoundTag root) {
        var ledger=new ExteriorLedger();
        var groups=new LinkedHashMap<String,List<Entry>>();
        var limits=new HashMap<String,int[]>();
        int version=root.getInt("Version");
        int parcels=0;
        if(!root.contains("Version",Tag.TAG_INT) || version<1 || version>7
                || (version==7? !root.contains("StarterCount",Tag.TAG_INT) || root.getInt("StarterCount")<1:root.contains("StarterCount"))
                || (version>=6? !root.contains("GuardedCount",Tag.TAG_INT) || root.getInt("GuardedCount")<1:root.contains("GuardedCount"))
                || (version>=5? !root.contains("ScaledCount",Tag.TAG_INT) || root.getInt("ScaledCount")<1:root.contains("ScaledCount"))
                || (version>=4? !root.contains("SharedCount",Tag.TAG_INT) || root.getInt("SharedCount")<1:root.contains("SharedCount"))
                || (version==3 || version>=4 && root.contains("ParcelCount")?(!root.contains("ParcelCount",Tag.TAG_INT) || root.getInt("ParcelCount")<1):root.contains("ParcelCount"))
                || !(root.get("Entries") instanceof ListTag list) || list.size()>256)
            throw new IllegalArgumentException("Invalid exterior ledger");
        var tickets=new HashSet<UUID>();
        for(var tag:list) {
            if(!(tag instanceof CompoundTag n) || !n.contains("Seed",Tag.TAG_LONG) || !n.contains("Player",Tag.TAG_BYTE))
                throw new IllegalArgumentException("Invalid exterior record");
            var site=new Site(n.getString("Host"),n.getString("Key"),n.getString("Kind"),n.getString("Table"),n.getLong("Seed"));
            var e=new Entry(site,n.getUUID("Ticket"),Mode.valueOf(n.getString("Mode")));
            if(n.contains("FoundryStockV1"))e.foundryStock=FoundryBudget.Stock.unpack(n.getIntArray("FoundryStockV1"));
            if(!tickets.add(e.ticket))throw new IllegalArgumentException("Duplicate exterior ticket");
            e.state=State.valueOf(n.getString("State"));e.player=n.getBoolean("Player");
            int[] a=n.getIntArray("Costs");
            if(a.length!=7)throw new IllegalArgumentException("Invalid exterior cost fields");
            e.raw=a[0];e.planned=a[1];e.protectedCost=a[2];e.cut=a[3];e.unknown=a[4];e.watch=a[5];e.paid=a[6];
            if(n.contains("Sources"))e.sources=SourceReceipt.load(n.getCompound("Sources"));
            if(n.contains("PriceGaps"))e.priceGaps=PriceGaps.load(n.get("PriceGaps"),e.unknown);
            if(n.contains("Menu"))e.menu=LateEvidence.load(n.getCompound("Menu"));
            if(n.contains("Parcel")){
                if(version<3)throw new IllegalArgumentException("Parcel without schema");
                parcels++;
                var packet=n.getCompound("Parcel");
                e.parcel=PersonalParcel.load(packet,site.table);
                if(!packet.getString("State").equals(e.parcel.status().name()))ledger.setDirty();
            }
            e.interrupted=e.state==State.HELD || e.menu!=null && e.menu.status()==LateEvidence.Status.OBSERVING;
            e.forgeScreen=n.getBoolean("ForgeScreen");
            if(n.contains("MenuPath"))e.menuPath=n.getString("MenuPath");
            if(n.contains("MenuOwner"))e.menuOwner=n.getString("MenuOwner");
            if(n.contains("Deliveries")){
                var grants=n.getList("Deliveries",Tag.TAG_COMPOUND);
                if(grants.isEmpty() || grants.size()>OpeningGrant.MAX)throw new IllegalArgumentException("Invalid reward list");
                for(int i=0;i<grants.size();i++){
                    var g=OpeningGrant.load(grants.getCompound(i));
                    if(!g.state().name().equals(grants.getCompound(i).getString("State")))ledger.setDirty();
                    if(e.deliveries.putIfAbsent(g.offer().key(),g)!=null)throw new IllegalArgumentException("Duplicate reward");
                }
            }
            if(n.contains("Scale")){
                if(version<5 || !n.contains("Scale",Tag.TAG_INT)
                        || !(n.getInt("Scale")==2 || n.getInt("Scale")==3 && version>=6 || n.getInt("Scale")==4 && version==7) || !n.contains("Shared"))
                    throw new IllegalArgumentException("Unsupported supplement scale");
                e.scale=n.getInt("Scale");
            }
            if(n.contains("Shared")){
                if(version<4)throw new IllegalArgumentException("Unexpected shared terms");
                SharedRewardLimit.read(e,n);
            }
            if(n.contains("Detached")){
                if(!n.contains("Detached",Tag.TAG_BYTE) || n.getByte("Detached")!=1)throw new IllegalArgumentException("Bad witness");
                e.detached=true;
            }
            if(n.contains("Discovery")){
                if(!n.contains("Group",Tag.TAG_STRING))throw new IllegalArgumentException("Orphan discovery evidence");
                e.discovery=n.getString("Discovery");
            }
            if(e.detached && e.discovery==null)throw new IllegalArgumentException("Missing discovery");
            if(n.contains("Group") || n.contains("Terms") || n.contains("Limits")) {
                if(version<2)throw new IllegalArgumentException("Group in legacy record");
                String group=n.getString("Group");e.restore(group,n.getIntArray("Terms"));
                groups.computeIfAbsent(group,k->new ArrayList<>()).add(e);
                limits.put(site.key,n.getIntArray("Limits"));
            }
            if(!e.valid() || ledger.records.put(site.key,e)!=null)throw new IllegalArgumentException("Invalid exterior entry");
        }
        if(root.getInt("SharedCount")!=ledger.records.values().stream().filter(e->e.balanced).count())
            throw new IllegalArgumentException("Missing shared records");
        if(root.getInt("ScaledCount")!=ledger.records.values().stream().filter(e->e.scale!=0).count())
            throw new IllegalArgumentException("Missing scaled records");
        if(root.getInt("StarterCount")!=ledger.records.values().stream().filter(e->e.scale==4).count())
            throw new IllegalArgumentException("Missing first site controls");
        if(root.getInt("GuardedCount")!=ledger.records.values().stream().filter(e->e.scale>=3).count())
            throw new IllegalArgumentException("Missing guarded records");
        if(parcels!=root.getInt("ParcelCount"))throw new IllegalArgumentException("Lost parcel record");
        if(version==2 && groups.isEmpty())throw new IllegalArgumentException("Missing building records");
        for(var pair:groups.entrySet()) {
            var pool=new Pool(pair.getKey(),pair.getValue());pool.validate();
            for(var e:pool.entries) {
                if(!Arrays.equals(limits.get(e.site.key),new int[]{pool.entries.size(),pool.limits.cap36(),pool.limits.dynamic36(),
                        e.share.base36(),e.share.dynamic36(),e.risk.grade(),e.risk.limit36()}))
                    throw new IllegalArgumentException("Building membership or policy changed");
            }
            ledger.pools.put(pair.getKey(),pool);
        }
        SharedRewardLimit.validate(ledger.records.values());
        return ledger;
    }
}
