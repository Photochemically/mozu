package dev.expedition.bridge.domain;

import java.util.*;

/** Frozen locations from the first build. Observations never authorize a rebuild or a payment. */
public record FieldTrace(UUID portal, int pocket, long seed, UUID run, List<Plot> plots,
                         UUID resident, Point station) {
    public record Point(int x,int y,int z) {
        public int[] xyz(){return new int[]{x,y,z};}
        public Point offset(int dx,int dy,int dz){
            return new Point(Math.addExact(x,dx),Math.addExact(y,dy),Math.addExact(z,dz));
        }
    }
    public record Plot(String id,Point origin) {
        public Plot {
            if(!FieldTemplates.ALL.containsKey(id))throw new IllegalArgumentException("Unknown field template");
            Objects.requireNonNull(origin);
        }
        public FieldTemplates.Site template(){return FieldTemplates.ALL.get(id);}
        public BlockBounds bounds(){
            var t=template();
            var end=origin.offset(t.width()-1,t.height()-1,t.depth()-1);
            return new BlockBounds(origin.x(),origin.y(),origin.z(),end.x(),end.y(),end.z());
        }
    }
    public FieldTrace {
        Objects.requireNonNull(portal);
        Objects.requireNonNull(run);
        plots=List.copyOf(plots);
        if(plots.size()>4||(resident==null)!=(station==null))
            throw new IllegalArgumentException("Invalid field receipt");
    }
    public void validate(PortalRecord p){
        var dest=p.destination();
        var choice=p.selection();
        if(!portal.equals(p.id())||seed!=p.seed()||dest==null||pocket!=dest.nativePocketId()
                ||!"dimdoors:dungeon_pockets".equals(dest.dimension())||choice==null||choice.field().isEmpty()
                ||choice.content().provider()!=DungeonSpec.Provider.WDA||!choice.content().target().equals(p.structureId())
                ||choice.hasHouse()!=(resident!=null))
            throw new IllegalArgumentException("Foreign field receipt");
        var expected=choice.hasHouse()?FieldTemplates.house(choice.field(),seed).id():null;
        var available=FieldTemplates.graves(choice.tier(),true);
        var seen=new HashSet<String>();
        var bounds=new ArrayList<BlockBounds>();
        Integer surface=null;
        int spent=0,graves=0,houses=0;
        for(var plot:plots){
            var t=plot.template();
            var b=plot.bounds();
            int y=Math.addExact(b.minY(),t.buried());
            if(!seen.add(plot.id())||!dest.bounds().contains(b)||bounds.stream().anyMatch(b::intersects)
                    ||surface!=null&&surface!=y)throw new IllegalArgumentException("Invalid field footprint");
            surface=y;
            if(t.house()){
                if(!bounds.isEmpty()||!plot.id().equals(expected)||!b.contains(station.x(),station.y(),station.z()))
                    throw new IllegalArgumentException("Career house or station mismatch");
                houses++;
            }else{
                if(!available.contains(t.footprint())||++graves>3
                        ||(spent+=t.credits())>GrassSurvey.allowance(choice.tier()))
                    throw new IllegalArgumentException("Invalid memorial selection");
            }
            bounds.add(b);
        }
        if(houses!=(choice.hasHouse()?1:0))throw new IllegalArgumentException("Missing required house");
    }
}
