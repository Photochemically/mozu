package dev.expedition.exchange;

import java.util.*;
import com.google.gson.*;
import java.nio.file.*;
import java.util.function.BiPredicate;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.FieldKits.Mode;

class SupplyTeamsTest {
    final UUID a=UUID.randomUUID(), b=UUID.randomUUID(), c=UUID.randomUUID(), d=UUID.randomUUID(), e=UUID.randomUUID();
    final FieldLogistics policy=new FieldLogistics(4,16,5);
    final SupplyTeams teams=new SupplyTeams();
    final BiPredicate<UUID,UUID> near=(owner,id)->true;
    final SupplyTeams.Group created=teams.create(a,Mode.DIVE,true,0,policy);
    final String code=created.code();

    @Test void serverDataIsBoundedAndInvalidSettingsDoNotDisableSoloTrips()throws Exception{
        var path=Path.of(System.getProperty("modulesDir"),"field_logistics.json");
        var data=JsonParser.parseString(Files.readString(path)).getAsJsonObject()
            .getAsJsonObject("resources").getAsJsonObject("kubejs/data/expedition/expedition_exchange/logistics.json");
        assertEquals(policy,FieldLogistics.read(data));
        var trip=DepartureTest.file();
        for(String key:List.of("members","range","minutes","unexpected")){
            var invalid=data.deepCopy();
            invalid.getAsJsonArray("logistics").get(0).getAsJsonObject().addProperty(key,99);
            var load=Catalog.load(k->switch(k){
                case "logistics" -> invalid;
                case "departures" -> trip;
                default -> null;
            },k->false,(k,x)->assertEquals("logistics",k));
            assertEquals(List.of("logistics"),load.invalid());
            assertFalse(load.logistics().enabled());
            assertTrue(load.departure().enabled());
        }
        data.getAsJsonArray("logistics").get(0).getAsJsonObject().addProperty("members",1);
        assertThrows(IllegalArgumentException.class,()->FieldLogistics.read(data));
    }
    @Test void previewCannotEnrollOrRefreshAndJoinRechecksDistance(){
        assertTrue(code.matches("[0-9a-f]{12}"));
        assertEquals(new SupplyTeams.Invite(a,Mode.DIVE,true),teams.preview(b,code,1,policy,near));
        assertEquals(created,teams.current(a,1));
        assertNull(teams.current(b,2));
        assertNull(teams.refresh(b,2,near));
        assertNull(teams.join(b,code,3,policy,(owner,id)->false));
        assertNull(teams.join(b,"not-a-code",4,policy,near));
        assertNull(teams.join(b,code,5,FieldLogistics.OFF,near));
        var both=teams.join(b,code,6,policy,near);
        assertEquals(List.of(a,b),both.members());
        assertEquals(Mode.DIVE,both.mode());
        assertTrue(both.extended());
        assertEquals(List.of(a),created.members());
        assertThrows(UnsupportedOperationException.class,()->both.members().add(c));
    }
    @Test void twoGroupsCannotBorrowEachOthersMembers(){
        var other=teams.create(c,Mode.RUIN,false,1,policy);
        teams.join(b,code,2,policy,near);
        assertNull(teams.create(b,Mode.RUIN,false,3,policy));
        assertNull(teams.join(b,other.code(),4,policy,near));
        assertNull(teams.join(a,code,5,policy,near));
        assertTrue(teams.leave(a));
        assertNull(teams.current(b,5));
        assertNull(teams.join(d,code,5,policy,near));
        assertEquals(List.of(c,b),teams.join(b,other.code(),6,policy,near).members());
    }
    @Test void capIsCheckedAgainAfterPreviewAndLeaveFreesOneSlot(){
        for(var id:List.of(b,c))teams.join(id,code,0,policy,near);
        assertNotNull(teams.preview(e,code,1,policy,near));
        teams.join(d,code,2,policy,near);
        assertNull(teams.join(e,code,3,policy,near));
        teams.leave(b);
        assertEquals(List.of(a,c,d,e),teams.join(e,code,4,policy,near).members());
        assertFalse(teams.leave(b));
    }
    @Test void staleParticipantsNeverReachASnapshot(){
        teams.join(b,code,0,policy,near);
        teams.join(c,code,0,policy,near);
        assertNull(teams.refresh(b,10,(owner,id)->!b.equals(id)));
        assertNull(teams.current(b,10));
        assertEquals(List.of(a,c),teams.refresh(c,11,near).members());
        assertNull(teams.refresh(c,12,(owner,id)->!a.equals(id)));
        assertNull(teams.current(a,12));
    }
    @Test void deadlineIsAbsoluteAndReloadRevokesCodes(){
        assertNotNull(teams.preview(b,code,299999,policy,near));
        assertNull(teams.join(b,code,300000,policy,near));
        assertNull(teams.current(a,300000));
        var other=teams.create(c,Mode.PATH,false,300001,policy);
        teams.join(b,other.code(),300002,policy,near);
        teams.clear();
        assertNull(teams.current(b,300003));
        assertNull(teams.join(a,other.code(),300003,policy,near));
    }
}
