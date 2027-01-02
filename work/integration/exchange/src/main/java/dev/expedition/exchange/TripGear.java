package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.Departure.*;

/** One private departure projection. Adjust the target, never the carried or acquired quantity. */
record TripGear(boolean lens,Set<Mode> survey,Breathing air,boolean reliableHead) {
    static final TripGear NONE=new TripGear(false,Set.of(),null,false);
    TripGear {survey=Set.copyOf(survey);}

    static boolean healthy(RepairWatch.Wear wear){
        return wear!=null && wear.max()>0 && wear.damage()>=0 && wear.damage()<wear.max() && wear.band()==0;
    }
    boolean supplied(){
        if(!reliableHead || air==null || air.state()!=SupplyState.CONNECTED)return false;
        return half(air.worn());
    }
    static boolean half(FieldSupplies.Gauge gauge){
        return gauge.tanks()>0 && gauge.uncertain()==0 && gauge.capacity()>0 && gauge.stored()<=gauge.capacity()
            && gauge.stored()>=gauge.capacity()/2+gauge.capacity()%2;
    }
    boolean single(Mode m){return lens && survey.contains(m);}
    record Advice(Target base,Target target){
        boolean savesMeal(){return base.meals()>target.meals();}
        boolean savesPowder(){return base.powders()>target.powders();}
        String savings(Mode mode){
            var text=new StringJoiner(" · ");
            if(savesMeal())text.add("已接气且储气至少一半，少备一份水肺");
            if(savesPowder())text.add((mode==Mode.DIVE?"入水后":"")+"可单点观测，少备一份显迹粉");
            return text.toString();
        }
    }
    Advice plan(Mode m,Target base){
        int food=base.meals(),powder=base.powders();
        // Apply ONCE after choosing the route and distance. Keep one real backup even on short trips.
        if(food>1 && m==Mode.DIVE && supplied())food--;
        if(powder>1 && single(m))powder--;
        return new Advice(base,new Target(base.lights(),food,powder));
    }
    JourneyBook.Stock adjust(Mode m,JourneyBook.Stock base){
        var need=plan(m,new Target(base.lights(),base.meals(),base.powders())).target();
        return new JourneyBook.Stock(need.lights(),need.meals(),need.powders());
    }

    static final String BREATH="minecraft:respiration",DIG="minecraft:aqua_affinity",
        FALL="minecraft:feather_falling",GUARD="minecraft:protection",FIRE="minecraft:fire_protection",
        LAST="minecraft:unbreaking";
    static final Set<String> KNOWN=Set.of(BREATH,DIG,FALL,GUARD,FIRE,LAST);
    record Piece(String place,String item,boolean fragile,Map<String,Integer> ranks){
        Piece{ranks=Map.copyOf(ranks);}
        int level(String id){return ranks.getOrDefault(id,0);}
    }
    record Outfit(List<Piece> pieces,boolean uncertain){
        Outfit{pieces=List.copyOf(pieces);}
        int best(String enchantment){
            return pieces.stream().mapToInt(part->part.level(enchantment)).max().orElse(0);
        }
        boolean urgent(){return pieces.stream().anyMatch(Piece::fragile);}
        // A steel helmet can improve underwater work, but never replaces a verified air supply.
        boolean canConsiderDive(Breathing air){
            if(air==null || !air.supported() || air.worn().uncertain()!=0)return false;
            if(air.state()==SupplyState.CONNECTED)return true;
            return air.state()==SupplyState.NO_HELMET && !air.spareHelmet() &&
                pieces.stream().anyMatch(piece->piece.item().equals(Tempering.STEEL+"helmet") && !piece.fragile());
        }
        // A worn piece and the proposed next step must still describe the same slot and item.
        private boolean first(StudyUse.Choice c){
            var mark=c.quote().mark();
            return !c.held() && !c.wornOut() && mark.rank()==1 && pieces.stream().anyMatch(part->
                part.place().equals(c.place()) && part.item().equals(c.item()) && !part.fragile()
                && part.level(mark.enchantment())==0);
        }
        Optional<StudyUse.Choice> next(Mode mode,boolean longer,List<StudyUse.Choice> candidates){
            if(uncertain || urgent())return Optional.empty();
            List<String> priorities=switch(mode){
                case DIVE -> List.of(DIG,BREATH);
                case PATH -> List.of(FALL);
                case RUIN -> List.of(GUARD);
                case MINE -> List.of(LAST);
            };
            // Do not keep asking for the same specialization after the first improvement.
            var types=new ArrayList<>(priorities);
            if(longer && mode!=Mode.MINE)types.add(LAST);
            return candidates.stream().filter(this::first).filter(StudyUse.Choice::ready)
                .filter(c->types.contains(c.quote().mark().enchantment()) && best(c.quote().mark().enchantment())==0)
                .min(Comparator.<StudyUse.Choice>comparingInt(c->types.indexOf(c.quote().mark().enchantment()))
                    .thenComparing(StudyUse.ORDER));
        }
    }
    static Mode route(String id){
        return switch(id){
            case DIG,BREATH -> Mode.DIVE;
            case FALL -> Mode.PATH;
            case GUARD,FIRE -> Mode.RUIN;
            default -> Mode.MINE;
        };
    }
}
