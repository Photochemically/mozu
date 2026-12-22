package dev.expedition.bridge.city;

import dev.expedition.bridge.domain.ExteriorStructure.Footprint;
import java.util.Set;

/** Lost Cities describes the planned column. These bands are evidence for L12,
 * never proof that a specific occupied block is original or safe. */
public final class CityPlan {
    private CityPlan() {}
    private static final Set<String> DIMENSIONS=Set.of("minecraft:overworld","lostcities:lostcity");
    public static boolean accepts(String dimension) {return dimension!=null&&DIMENSIONS.contains(dimension);}
    public enum Ground { UNKNOWN, STREET, PARK, OPEN }
    public enum Zone {
        EXCLUDED, UNAVAILABLE, OUTSIDE, BELOW, ABOVE, CITY_OPEN, STREET, PARK,
        RAIL, HIGHWAY, CELLAR, BUILDING, ROOF, RUIN;
        boolean urban(){
            return switch(this){
                case EXCLUDED,UNAVAILABLE,OUTSIDE,BELOW,ABOVE -> false;
                default -> true;
            };
        }
    }
    public enum Status { OK, EXCLUDED, NO_API, NO_PROFILE, UNLOADED, OUT_OF_BOUNDS, INCOMPATIBLE }
    public record Column(int chunkX,int chunkZ,boolean city,int ground,int floors,int cellars,
                         String building,Footprint footprint,Ground surface,Integer ruinY,
                         String rail,Integer railY,Integer highwayX,Integer highwayZ) {
        public Column {
            if(surface==null||floors<0||cellars<0||floors>256||cellars>256
                    ||Math.abs((long)ground)>1000000||(building==null)!=(footprint==null)
                    ||(rail==null)!=(railY==null)||rail!=null&&rail.isBlank())
                throw new IllegalArgumentException("Bad city column");
            if(building!=null&&(!city||building.isBlank()||footprint.id()==null||footprint.id().isBlank()
                    ||footprint.width()<1||footprint.depth()<1||footprint.width()>16||footprint.depth()>16
                    ||chunkX<footprint.x()||chunkZ<footprint.z()||chunkX-(long)footprint.x()>=footprint.width()
                    ||chunkZ-(long)footprint.z()>=footprint.depth()))
                throw new IllegalArgumentException("Unverified city building");
        }
        int floor(int y){return Math.floorDiv(Math.subtractExact(y,ground),6);}
        private static boolean band(Integer base,int y){return base!=null&&y>=base&&y<(long)base+6;}
        public Zone at(int feetY) {
            if(!city)return Zone.OUTSIDE;
            if(band(railY,feetY))return Zone.RAIL;
            if(band(highwayX,feetY)||band(highwayZ,feetY))return Zone.HIGHWAY;
            int floor=floor(feetY);
            if(footprint!=null) {
                if(floor< -cellars)return Zone.BELOW;
                if(floor>floors)return Zone.ABOVE;
                if(ruinY!=null&&feetY>=ruinY)return Zone.RUIN;
                if(floor<0)return Zone.CELLAR;
                return floor==floors?Zone.ROOF:Zone.BUILDING;
            }
            if(floor<0)return Zone.BELOW;
            if(floor>0)return Zone.ABOVE;
            return switch(surface) {
                case PARK -> Zone.PARK;
                case STREET -> Zone.STREET;
                case OPEN,UNKNOWN -> Zone.CITY_OPEN;
            };
        }
    }
    public record Sample(Status status,Column column) {
        public Sample {
            if(status==null||(status==Status.OK)!=(column!=null))throw new IllegalArgumentException("Missing column");
        }
        public static Sample miss(Status state){return new Sample(state,null);}
        public Zone zone(int y) {
            return column!=null?column.at(y):status==Status.EXCLUDED?Zone.EXCLUDED:Zone.UNAVAILABLE;
        }
    }

    // This preview only controls eligibility for future L12 logic. It never
    // cancels vanilla spawns, counts chests or adjusts the strength of a mob.
    public enum Priority { OUT_OF_SCOPE, UNKNOWN, BASELINE, STREET_WATCH, BUILDING_WATCH, INTERIOR_WATCH,
                           LIT_ROOM, LIVING, CONTESTED }
    public static Priority priority(Zone zone,CityRoom.Result room) {
        if(zone==Zone.UNAVAILABLE)return Priority.UNKNOWN;
        if(!zone.urban())return Priority.OUT_OF_SCOPE;
        return switch(room.state()) {
            case UNKNOWN, UNCHECKED -> Priority.UNKNOWN;
            case CONTESTED -> Priority.CONTESTED;
            case LIVING -> Priority.LIVING;
            case LIT -> Priority.LIT_ROOM;
            case DARK, OPEN, SMALL -> switch(zone) {
                case CELLAR -> Priority.INTERIOR_WATCH;
                case BUILDING -> Priority.BUILDING_WATCH;
                case STREET -> Priority.STREET_WATCH;
                default -> Priority.BASELINE;
            };
        };
    }
}
