package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.MidGoods.*;

/** A single request's relative coordinates. No world, inventory, or entity references escape the scan. */
final class WorkFloor {
    static final String OVEN="minecraft:furnace",ARC="immersiveengineering:arc_furnace",
            SPOUT="create:spout",DEPOT="create:depot",BELT="create:belt";
    static final Set<String> BLOCKS=Set.of(LOOM,BENCH,OVEN,FURNACE,ARC,MIXER,BASIN,RAM,CRAFTER,SPOUT,DEPOT,BELT,WORKBENCH,CUTTER,SALVAGE);
    enum Power { TURNING, STOPPED, UNKNOWN }
    enum Level { READY, VERIFY, ADJUST, PLACE, FIND }
    record At(int x,int y,int z){
        At down(int n){return new At(x,y-n,z);}
        int distance(){return x*x+y*y+z*z;}
        String directions(){
            var s=new StringBuilder();
            if(x!=0)s.append(x>0?"东":"西").append(Math.abs(x));
            if(z!=0)s.append(z>0?"南":"北").append(Math.abs(z));
            if(y!=0)s.append(y>0?"上":"下").append(Math.abs(y));
            return s.isEmpty()?"脚下":s.toString();
        }
    }
    // Basin heat is the current source immediately below this basin, never the nearest burner.
    record Node(String id,Power power,int heat,String facing){}
    record Site(String station,Level level,At pos,String reason){
        int distance(){return pos==null?Integer.MAX_VALUE:pos.distance();}
    }
    enum Tool {
        PARTS(CRAFTER,"动力合成 3×2"),DESK(WORKBENCH,"工程师装配台"),
        TABLE(BENCH,"工作台"),WEAVE(LOOM,"维度门织机"),SMELT(OVEN,"熔炉"),BLAST(FURNACE,"高炉"),
        ARC_FURNACE(ARC,"电弧炉"),HEAT(MIXER,"加热搅拌"),SUPER(MIXER,"超级加热搅拌"),
        COMPACT(RAM,"工作盆辊压"),PRESS(RAM,"辊压机"),GRID(CRAFTER,"动力合成"),POUR(SPOUT,"注液器灌装"),FILL(SPOUT,"注液器");
        final String block,label;
        Tool(String block,String label){this.block=block;this.label=label;}
        static Tool craft(MasterCraft m){
            if(m==MasterCraft.COMPACT_BASE)return COMPACT;
            if(m==MasterCraft.STURDY)return FILL;
            if(m.station.equals(LOOM))return WEAVE;
            if(m.station.equals(BENCH))return TABLE;
            if(m.station.equals(CRAFTER))return GRID;
            if(m.station.equals(RAM))return PRESS;
            return machine(m.label());
        }
        static Tool machine(String name){
            for(var t:values())if(t.label.equals(name))return t;
            throw new IllegalArgumentException("Unverified process");
        }
    }
    static final Comparator<Site> ORDER=Comparator.comparing(Site::level).thenComparingInt(Site::distance)
            .thenComparingInt(s->s.pos==null?0:s.pos.y).thenComparingInt(s->s.pos==null?0:s.pos.x)
            .thenComparingInt(s->s.pos==null?0:s.pos.z).thenComparing(Site::station);
    private final Map<At,Node> blocks;
    private final Set<String> carried;
    private final EnumMap<Tool,Site> checked=new EnumMap<>(Tool.class);
    WorkFloor(Map<At,Node> blocks,Set<String> carried){
        this.blocks=Map.copyOf(blocks);
        this.carried=Set.copyOf(carried);
    }
    Site site(Tool t){return checked.computeIfAbsent(t,this::locate);}
    Set<String> installed(){
        var seen=new HashSet<String>();
        for(var node:blocks.values())seen.add(node.id);
        return seen;
    }
    Set<String> equipment(){
        var seen=new HashSet<String>();
        for(Node n:blocks.values())seen.add(n.id);
        // Disconnected or stopped Create parts cannot displace a working alternative.
        if(site(Tool.HEAT).level!=Level.READY)seen.remove(MIXER);
        if(site(Tool.GRID).level!=Level.VERIFY)seen.remove(CRAFTER);
        if(site(Tool.PRESS).level!=Level.READY)seen.remove(RAM);
        return seen;
    }
    private Site locate(Tool t){
        Site best=null;
        for(var entry:blocks.entrySet())if(entry.getValue().id.equals(t.block)){
            Site s=inspect(t,entry.getKey(),entry.getValue());
            if(best==null || ORDER.compare(s,best)<0)best=s;
        }
        if(best!=null)return best;
        String setup=switch(t){
            case HEAT,SUPER,COMPACT -> basinHint();
            case POUR,PRESS,FILL -> supportHint();
            case GRID,PARTS -> t==Tool.PARTS?"请核对同向六格":"请核对同向九格";
            default -> "";
        };
        return carried.contains(t.block)?new Site(t.label,Level.PLACE,null,"随身有，先摆放"+(setup.isEmpty()?"":"，"+setup)):
                new Site(t.label,Level.FIND,null,"附近未见，靠近工位再查");
    }
    private String basinHint(){
        return carried.contains(BASIN)?"把随身工作盆放在正下两格":"正下两格需工作盆";
    }
    private String supportHint(){
        return carried.contains(DEPOT)?"把随身置物台放在正下两格":"正下两格需置物台或传送带";
    }
    private Site inspect(Tool t,At at,Node n){
        switch(t){
            case TABLE,WEAVE: return new Site(t.label,Level.READY,at,"");
            case SMELT,BLAST: return new Site(t.label,Level.VERIFY,at,"另查燃料与空位");
            case ARC_FURNACE: return new Site(t.label,Level.VERIFY,at,"核对供电、电极与空位");
            case DESK: return new Site(t.label,Level.VERIFY,at,"另查装配台与制作组件蓝图");
            case PARTS,GRID: return grid(t,at,n);
            case POUR,FILL:
                if(!platform(at))return new Site(t.label,Level.ADJUST,at,supportHint());
                if(t==Tool.POUR)return new Site(t.label,Level.VERIFY,at,"核对供液和下方空位");
                var press=site(Tool.PRESS);
                if(press.level!=Level.READY)return new Site(t.label,Level.ADJUST,at,"先备辊压工位，"+press.reason);
                return new Site(t.label,Level.VERIFY,at,"另备熔岩 500 mB，注液后辊压两次（"+press.pos.directions()+"）");
            case HEAT,SUPER,COMPACT:
                var basin=blocks.get(at.down(2));
                if(basin==null || !BASIN.equals(basin.id))return new Site(t.label,Level.ADJUST,at,basinHint());
                if(t==Tool.SUPER && basin.heat<2)return new Site(t.label,Level.ADJUST,at,"盆底未确认超级加热");
                if(t==Tool.HEAT && basin.heat<1)return new Site(t.label,Level.ADJUST,at,"盆底未确认加热");
                break;
            case PRESS:
                if(!platform(at))return new Site(t.label,Level.ADJUST,at,supportHint());
                break;
        }
        if(n.power!=Power.TURNING)return new Site(t.label,Level.ADJUST,at,
                n.power==Power.STOPPED?"检查动力和转速":"转速待核，靠近重查");
        return new Site(t.label,Level.READY,at,"");
    }
    private boolean platform(At at){
        Node below=blocks.get(at.down(2));
        return below!=null && (DEPOT.equals(below.id) || BELT.equals(below.id));
    }
    private Site grid(Tool t,At center,Node n){
        boolean xAxis=n.facing.equals("north") || n.facing.equals("south");
        boolean powered=true;
        boolean oriented=xAxis || n.facing.equals("east") || n.facing.equals("west");
        boolean parts=t==Tool.PARTS;
        for(int i=-1;i<=1;i++)for(int j=parts?0:-1;j<=1;j++){
            var cell=blocks.get(new At(center.x+(xAxis?i:0),center.y+j,center.z+(xAxis?0:i)));
            if(!oriented || cell==null || !CRAFTER.equals(cell.id) || !cell.facing.equals(n.facing))
                return new Site(t.label,Level.ADJUST,center,parts?"先排成同向 3×2，再查动力":"先排成同向 3×3，再查动力");
            if(cell.power!=Power.TURNING)powered=false;
        }
        return powered?new Site(t.label,Level.VERIFY,center,parts?"核对六格的空位、传递方向与出口":"另查九格传递方向与出口"):
                new Site(t.label,Level.ADJUST,center,parts?"核对六格动力":"核对九格动力");
    }
}
