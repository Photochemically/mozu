package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.Departure.*;
import static dev.expedition.exchange.ProvisionOrder.*;
import static dev.expedition.exchange.FieldMachines.*;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.FieldRation.WRAP;

class ProvisionOrderTest {
    static final String SHARD="minecraft:prismarine_shard", CRYSTAL="minecraft:prismarine_crystals",
        IRON="minecraft:iron_nugget", TORCH="minecraft:torch";
    static final Target dive=new Target(4,2,2);
    static List<FieldFind.Supply> mills(FieldFind find){
        return find.sources.stream().map(s->new FieldFind.Supply(s,0,true,1600)).toList();
    }
    static Routes active(Mode m){
        return new Routes(EnumSet.allOf(Lamp.class),Set.of(COAL,CHARCOAL),true,true,
            250,m!=Mode.PATH,mills(FieldFind.valueOf(m.name())));
    }
    @Test void finishedStockTransfersBeforeSchedulingAndNeverCreatesItems(){
        for(int i=0;i<10;i++)for(int j=0;j<10;j++)for(int k=0;k<10;k++)for(int l=0;l<10;l++){
            var amounts=List.of(i,j,k,l);
            var s=Split.of(amounts,4);
            assertEquals(0,s.transfer().stream().mapToInt(n->n).sum());
            assertEquals(s.move(),s.transfer().stream().mapToInt(n->Math.max(0,n)).sum());
            int needed=0;
            for(int p=0;p<4;p++){
                int held=amounts.get(p),after=held+s.transfer().get(p);
                assertTrue(after>=Math.min(held,4) && after<=Math.max(held,4));
                needed+=Math.max(0,4-after);
            }
            assertEquals(Math.max(0,16-i-j-k-l),needed);
            assertEquals(needed,s.produce());
        }
    }
    @Test void twoDiversDoNotSpendTheSameShardsTwice(){
        var first=new Pack(7,4,0,Map.of(SHARD,3,CRYSTAL,5));
        var second=new Pack(0,0,0,Map.of(SHARD,3,"born_in_chaos_v1:rotten_fish",1));
        var order=new ProvisionOrder(Mode.DIVE,dive,List.of(first,second),active(Mode.DIVE));
        assertEquals(List.of(-3,3),order.lights.transfer());
        assertEquals(List.of(-2,2),order.meals.transfer());
        assertEquals(0,order.food.total());
        assertEquals(4,order.lamps.reserved());
        assertEquals(6,order.used(SHARD));
        assertEquals(3,order.assigned.get(0).get(SHARD));
        assertEquals(3,order.assigned.get(1).get(SHARD));
        assertEquals(4,order.powderOutput());
        assertEquals(4800L,order.grind.stream().mapToLong(Grind::cost).sum());
    }
    @Test void onePipelineCanBridgeDifferentBackpacks(){
        var r=FieldRation.MINE;
        var one=new Pack(0,0,0,Map.of(STICK,8,r.food,2));
        var two=new Pack(0,0,4,Map.of(COAL,3,CHARCOAL,5,r.basin,1,WRAP,1));
        var order=new ProvisionOrder(Mode.MINE,new Target(16,1,2),List.of(one,two),active(Mode.MINE));
        assertEquals(8,order.lamps.batches());
        assertEquals(32,order.lamps.added(false));
        assertEquals(1,order.food.mix());
        assertEquals(0,order.food.hand());
        assertEquals(List.of(one.raw(),two.raw()),order.assigned);
        assertTrue(order.grind.isEmpty());
        assertEquals(List.of(2,-2),order.powders.transfer());
    }
    @Test void changedRecipesFallBackPerFuelAndNeverConvertDryLightsDirectly(){
        var p=new Pack(0,0,0,Map.of(TORCH,2,IRON,80,COAL,2,CHARCOAL,2,STICK,4));
        var target=new Target(10,2,2);
        var routes=new Routes(Set.of(Lamp.LANTERN),Set.of(CHARCOAL),false,false,0,false,List.of());
        var order=new ProvisionOrder(Mode.DIVE,target,List.of(p),routes);
        assertEquals(2,order.used(CHARCOAL));
        assertEquals(0,order.used(COAL));
        assertEquals(2,order.used(TORCH));
        assertEquals(80,order.used(IRON));
        assertEquals(10,order.lamps.lanterns());
        assertEquals(2,order.missingMeals);
        assertEquals(0,order.powderOutput());
        var blocked=new Routes(Set.of(),Set.of(CHARCOAL),false,false,0,false,List.of());
        var other=new ProvisionOrder(Mode.DIVE,target,List.of(p),blocked);
        assertEquals(10,other.lamps.shortfall());
        assertTrue(other.assigned.get(0).isEmpty());
    }
    @Test void singleOddServingAndOnlyOneWrapper(){
        var r=FieldRation.RUIN;
        var p=new Pack(0,0,0,Map.of(WRAP,1,r.food,3,r.hand,1,r.basin,1));
        var odd=new ProvisionOrder(Mode.RUIN,new Target(0,1,0),List.of(p),active(Mode.RUIN));
        assertEquals(1,odd.food.hand());
        assertEquals(0,odd.used(r.basin));
        var big=new ProvisionOrder(Mode.RUIN,new Target(0,3,0),List.of(p),active(Mode.RUIN));
        assertEquals(1,big.food.mix());
        assertEquals(1,big.missingMeals);
        assertEquals(1,big.used(WRAP));
        assertEquals(0,big.shortage(r.food,1));
        assertEquals(1,big.shortage(WRAP,1));
    }
    @Test void twoStagesShareFoodAndWrapsButFluidIsNeverAssumedReady(){
        var r=FieldRation.DIVE;
        var a=new Pack(0,0,0,Map.of(r.food,3,WRAP,2));
        var b=new Pack(0,0,0,Map.of(r.base().input(),5,r.basin,2));
        var order=new ProvisionOrder(Mode.DIVE,dive,List.of(a,b),active(Mode.DIVE));
        assertEquals(2,order.food.total());
        assertEquals(2,order.missingMeals);
        assertEquals(1,order.basesToProcess);
        assertEquals(1,order.conditional.mix());
        assertEquals(Map.of(r.food,1,WRAP,1),order.afterFluid.get(0));
        assertEquals(Map.of(r.base().input(),1,r.basin,1),order.afterFluid.get(1));
        assertEquals(0,order.used(r.base().input()));
        assertEquals(2,order.used(r.food));
        assertEquals(1,order.used(WRAP));
    }
    @Test void bottlerFallbackAndFluidOnlyPressObserveActualRoutes(){
        var mixerOnly=new Routes(Set.of(),Set.of(),false,true,0,true,List.of());
        var r=FieldRation.MINE;
        var raw=new Pack(0,0,0,Map.of(r.base().input(),2,r.basin,1,WRAP,1));
        var target=new Target(0,1,0);
        var bread=new ProvisionOrder(Mode.MINE,target,List.of(raw),mixerOnly);
        assertEquals(2,bread.basesToProcess);
        assertEquals(2,bread.conditional.total());
        var chocolate=new Pack(0,0,0,Map.of(FieldRation.PATH.basin,1,WRAP,1));
        var noPress=new ProvisionOrder(Mode.PATH,target,List.of(chocolate),mixerOnly);
        assertEquals(0,noPress.conditional.total());
        var press=new ProvisionOrder(Mode.PATH,target,List.of(chocolate),active(Mode.PATH));
        assertEquals(2,press.basesToProcess);
        assertEquals(0,press.food.total());
        assertEquals(chocolate.raw(),press.afterFluid.get(0));
    }
    @Test void powderOrdersMatchExhaustiveLimitedStock(){
        var routes=mills(FieldFind.PATH);
        for(int a=0;a<=4;a++)for(int b=0;b<=4;b++)for(int c=0;c<=4;c++)for(int need=0;need<=16;need++){
            var raw=Map.of(routes.get(0).source().id(),a,routes.get(1).source().id(),b,routes.get(2).source().id(),c);
            var rows=ProvisionOrder.grind(need,raw,routes);
            int best=Integer.MAX_VALUE;
            for(int x=0;x<=a;x++)for(int y=0;y<=b;y++)for(int z=0;z<=c;z++)
                best=Math.min(best,score(need,x+2*y+3*z,x+y+z));
            int output=rows.stream().mapToInt(Grind::output).sum();
            assertEquals(best,score(need,output,rows.stream().mapToInt(Grind::units).sum()));
            for(var row:rows)assertTrue(row.units()<=raw.get(row.input().id()));
        }
    }
    private static int score(int target,int output,int cost){
        return Math.max(0,target-output)*10000+Math.max(0,output-target)*100+cost;
    }
    @Test void machineAlternativesNeverDoubleOreOrEnergyAndHandleLargeStocks(){
        var src=FieldFind.PATH.sources.get(2);
        var raw=Map.of(src.id(),64*37*4);
        var machine=new FieldFind.Supply(src,0,false,Integer.MAX_VALUE);
        var rows=ProvisionOrder.grind(64,raw,List.of(machine));
        assertEquals(22,rows.get(0).units());
        assertEquals(22L*Integer.MAX_VALUE,rows.get(0).cost());
        assertTrue(ProvisionOrder.grind(4,raw,List.of(new FieldFind.Supply(src,0,false,0))).isEmpty());
        assertThrows(IllegalArgumentException.class,()->ProvisionOrder.grind(4,raw,List.of(machine,machine)));
        assertThrows(IllegalArgumentException.class,()->ProvisionOrder.grind(65,raw,List.of(machine)));
    }
    @Test void maximumInputsStayConservedForMixedFourPersonGroups(){
        var random=new Random(54);
        for(int n=0;n<1000;n++){
            var mode=Mode.values()[n%4];
            boolean wet=mode==Mode.DIVE;
            var r=FieldRation.valueOf(mode.name());
            var f=FieldFind.valueOf(mode.name());
            var packs=new ArrayList<Pack>();
            for(int j=0;j<4;j++){
                var map=new HashMap<String,Integer>();
                for(String id:List.of(STICK,TORCH,COAL,CHARCOAL,SHARD,CRYSTAL,IRON,WRAP,r.food,r.hand,r.basin,
                    "minecraft:glowstone_dust"))map.put(id,random.nextInt(24));
                for(var s:f.sources)map.put(s.id(),random.nextInt(18));
                packs.add(new Pack(wet?0:map.get(TORCH),random.nextInt(10),random.nextInt(8),map));
            }
            var order=new ProvisionOrder(mode,new Target(64,8,16),packs,active(mode));
            for(int j=0;j<4;j++)for(var e:order.assigned.get(j).entrySet())
                assertTrue(e.getValue()>0 && e.getValue()<=packs.get(j).raw().get(e.getKey()));
            for(int j=0;j<4;j++)for(var e:order.afterFluid.get(j).entrySet())
                assertTrue(e.getValue()+order.assigned.get(j).getOrDefault(e.getKey(),0)<=packs.get(j).raw().get(e.getKey()));
            assertEquals(order.lamps.batches(),order.used(COAL)+order.used(CHARCOAL));
            assertEquals(order.lamps.lanterns(),order.used(TORCH)+Math.min(4*order.lamps.batches(),
                order.lamps.lanterns()-order.used(TORCH)));
            assertEquals(order.food.total(),order.used(r.food));
            assertEquals(order.lamps.shortfall(),Math.max(0,order.lights.produce()-order.lamps.added(wet)));
        }
    }
}
