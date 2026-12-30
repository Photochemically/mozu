package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.CrewPlan.*;
import static dev.expedition.exchange.CrewPlan.Job.*;
import static dev.expedition.exchange.CrewBill.*;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.SupplyTeams.Group;

class CrewBillTest {
    final UUID a=UUID.randomUUID(),b=UUID.randomUUID(),c=UUID.randomUUID(),d=UUID.randomUUID();
    final Set<Job> all=EnumSet.allOf(Job.class);
    final Departure.Target target=new Departure.Target(4,2,2);
    final List<UUID> ids=List.of(a,b,c,d);
    final Stock none=new Stock(0,0,0);
    final ProvisionOrder.Routes routes=new ProvisionOrder.Routes(Set.of(),Set.of(),false,false,0,false,List.of());
    static Group group(List<UUID> team,CrewPlan plan){
        return new Group("team",Mode.DIVE,false,300000,team,plan);
    }
    @Test void neverAssignStrangersOrTreatAJobAsStock(){
        var g=group(List.of(a,b),CrewPlan.fresh());
        var stock=Map.of(a,new Stock(7,0,4),b,none);
        var order=read(g,a,target,stock,all);
        var l=order.lines().get(LIGHTS);
        assertEquals(1,l.unclaimed());
        assertTrue(l.toMake().isEmpty());
        assertEquals(-3,l.personalTransfer());
        assertEquals(2,order.lines().get(POWDERS).move());
        assertEquals(0,order.lines().get(POWDERS).produce());
        assertThrows(IllegalArgumentException.class,()->read(g,c,target,stock,all));
        assertThrows(IllegalArgumentException.class,()->read(g,a,target,Map.of(a,none,c,none),all));
        assertThrows(IllegalArgumentException.class,()->read(g,a,target,Map.of(a,none,b,none,c,none),all));
        assertThrows(IllegalArgumentException.class,()->new Stock(-1,0,0));
        assertThrows(IllegalArgumentException.class,()->new Stock(0,0,2369));
    }
    @Test void noDoubleCountingAcrossTradingCraftingAndBackingOut(){
        var plan=CrewPlan.fresh().edit(b,Edit.duty(LIGHTS,true));
        var g=group(List.of(a,b),plan);
        var first=read(g,b,target,Map.of(a,new Stock(7,0,0),b,none),all).lines().get(LIGHTS);
        assertEquals(3,first.personalTransfer());
        assertEquals(Map.of(b,1),first.toMake());
        var balanced=Map.of(a,new Stock(4,0,0),b,new Stock(3,0,0));
        var moved=read(g,b,target,balanced,all).lines().get(LIGHTS);
        assertEquals(0,moved.personalTransfer());
        assertEquals(first.toMake(),moved.toMake());
        var released=group(g.members(),plan.edit(b,Edit.clear()));
        assertEquals(1,read(released,a,target,balanced,all).lines().get(LIGHTS).unclaimed());
        var full=Map.of(a,new Stock(4,0,0),b,new Stock(4,0,0));
        assertEquals(Map.of(b,0),read(g,a,target,full,all).lines().get(LIGHTS).toMake());
        assertEquals(Map.of(b,1),first.toMake());
        assertThrows(UnsupportedOperationException.class,()->first.toMake().clear());
    }
    @Test void preferASecondVolunteerBeforeLoadingOnePersonWithAllThreeRemainders(){
        var plan=CrewPlan.fresh();
        for(var job:List.of(LIGHTS,MEALS,POWDERS))for(var id:List.of(c,a,b))plan=plan.edit(id,Edit.duty(job,true));
        var bill=read(group(List.of(a,b,c),plan),a,target,Map.of(a,new Stock(11,5,5),b,none,c,none),all);
        assertEquals(1,bill.lines().get(LIGHTS).toMake().get(c));
        assertEquals(1,bill.lines().get(MEALS).toMake().get(a));
        assertEquals(1,bill.lines().get(POWDERS).toMake().get(b));
        assertThrows(UnsupportedOperationException.class,()->bill.lines().clear());
    }
    @Test void volunteersLeavingChangeBothTheHeadcountAndTheSplit(){
        var teams=new SupplyTeams();
        var rules=new FieldLogistics(4,16,5);
        var g=teams.create(a,Mode.DIVE,false,0,rules);
        g=teams.join(b,g.code(),1,rules,(x,y)->true);
        var options=new CrewRules(true,true,true).options(Mode.DIVE,true,true,true);
        for(var id:List.of(a,b))g=teams.change(id,g.plan().revision(),Edit.duty(LIGHTS,true),options,2,(x,y)->true);
        assertEquals(Map.of(a,3,b,3),read(g,a,target,Map.of(a,none,b,new Stock(2,0,0)),all).lines().get(LIGHTS).toMake());
        var reduced=teams.refresh(a,3,(x,y)->!b.equals(y));
        var after=read(reduced,a,target,Map.of(a,none),all).lines().get(LIGHTS);
        assertEquals(4,after.target());
        assertEquals(Map.of(a,4),after.toMake());
    }
    @Test void disabledCategoriesNeverEnterTheList(){
        var g=group(List.of(a),CrewPlan.fresh());
        assertTrue(read(g,a,target,Map.of(a,none),Set.of(BRUSH,BOOK)).lines().isEmpty());
        assertEquals(Set.of(LIGHTS,MEALS),read(g,a,target,Map.of(a,none),Set.of(LIGHTS,MEALS,GLASS)).lines().keySet());
    }
    @Test void allDestinationsAgreeWithProductionAndAnIndependentDeficitCalculation()throws Exception{
        var departure=Departure.read(DepartureTest.file());
        var random=new Random(60001);
        for(var mode:Mode.values())for(boolean longer:List.of(true,false))for(int n=1;n<=4;n++)for(int k=0;k<48;k++){
            var each=departure.target(mode,longer);
            var team=ids.subList(0,n);
            var stock=new HashMap<UUID,Stock>();
            var packs=new ArrayList<ProvisionOrder.Pack>();
            var plan=CrewPlan.fresh();
            for(var id:team){
                var s=new Stock(random.nextInt(each.lights()*2+1),random.nextInt(each.meals()*2+1),random.nextInt(each.powders()*2+1));
                stock.put(id,s);
                packs.add(new ProvisionOrder.Pack(s.lights(),s.meals(),s.powders(),Map.of()));
                for(var job:List.of(LIGHTS,MEALS,POWDERS))if(random.nextBoolean())plan=plan.edit(id,Edit.duty(job,true));
            }
            var g=new Group("team",mode,longer,9000,team,plan);
            var full=new ProvisionOrder(mode,each,packs,routes);
            var byGood=Map.of(LIGHTS,full.lights,MEALS,full.meals,POWDERS,full.powders);
            var views=team.stream().map(id->read(g,id,each,stock,all)).toList();
            for(var job:byGood.keySet()){
                var before=byGood.get(job);
                var line=views.get(0).lines().get(job);
                assertEquals(before.target(),line.target());
                assertEquals(before.packed(),line.packed());
                assertEquals(before.move(),line.move());
                assertEquals(before.produce(),line.produce());
                int sent=0,received=0;
                for(int j=0;j<n;j++){
                    var row=views.get(j).lines().get(job);
                    int delta=row.personalTransfer();
                    assertEquals(before.transfer().get(j),delta);
                    assertEquals(line.toMake(),row.toMake());
                    sent+=Math.max(0,-delta);
                    received+=Math.max(0,delta);
                }
                assertEquals(sent,received);
                assertEquals(sent,line.move());
                assertEquals(new HashSet<>(plan.volunteers(job)),line.toMake().keySet());
                assertEquals(Math.max(0,line.target()-line.packed()),line.unclaimed()+line.toMake().values().stream().mapToInt(x->x).sum());
                if(!line.toMake().isEmpty()){
                    assertEquals(0,line.unclaimed());
                    assertTrue(Collections.max(line.toMake().values())-Collections.min(line.toMake().values())<=1);
                }
            }
        }
    }
}
