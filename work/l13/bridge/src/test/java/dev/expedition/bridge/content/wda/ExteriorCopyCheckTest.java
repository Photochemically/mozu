package dev.expedition.bridge.content.wda;

import java.io.*;
import java.util.*;
import java.util.zip.GZIPOutputStream;
import java.nio.file.*;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.bridge.content.wda.PersonalParcelTest.*;

class ExteriorCopyCheckTest {
    static CompoundTag wrap(ExteriorLedger l){
        var root=new CompoundTag();root.put("data",l.save(new CompoundTag()));return root;
    }
    static CompoundTag owner(CompoundTag data){
        var player=new CompoundTag();player.putUUID("UUID",OWNER);player.put("ForgeData",data);
        return player;
    }
    @Test void checkRealCompressedCopiesWithoutWritingOrPrintingPrivateData(@TempDir Path dir)throws Exception{
        var ledger=new ExteriorLedger();var e=packet(ledger);
        var receipt=new CompoundTag();
        ExteriorRecovery.mark(receipt,e.ticket,1);ExteriorRecovery.mark(receipt,e.ticket,2);
        var source=dir.resolve("ledger.dat");var player=dir.resolve("player.dat");
        NbtIo.writeCompressed(wrap(ledger),source.toFile());NbtIo.writeCompressed(owner(receipt),player.toFile());
        var before=Files.readAllBytes(source);var b=Files.readAllBytes(player);
        var json=ExteriorCopyCheck.inspect(ExteriorCopyCheck.read(source),ExteriorCopyCheck.read(player)).toString();
        assertTrue(json.contains("RECONCILE_ONLY") && json.contains(e.label()));
        for(var secret:List.of(OWNER.toString(),e.ticket.toString(),"not in export","ForgeData","Stacks"))
            assertFalse(json.contains(secret));
        assertArrayEquals(before,Files.readAllBytes(source));assertArrayEquals(b,Files.readAllBytes(player));
    }
    @Test void levelDataAndMissingOrStalePlayerReceipts(){
        var ledger=new ExteriorLedger();var e=packet(ledger);
        var data=new CompoundTag();var level=new CompoundTag();var player=owner(new CompoundTag());
        data.put("Player",player);level.put("Data",data);
        assertTrue(ExteriorCopyCheck.inspect(wrap(ledger),level).toString().contains("NO_STAMP"));
        e.parcel.begin(OWNER);e.parcel.finish(true);
        assertTrue(ExteriorCopyCheck.inspect(wrap(ledger),level).toString().contains("SAVE_SKEW_OR_MISSING_STAMP"));
        ExteriorRecovery.mark(player.getCompound("ForgeData"),e.ticket,1);
        assertTrue(ExteriorCopyCheck.inspect(wrap(ledger),level).toString().contains("PLAYER_WRITE_UNCERTAIN"));
        player.putUUID("UUID",UUID.randomUUID());
        assertTrue(ExteriorCopyCheck.inspect(wrap(ledger),level).toString().contains("NO_MATCHING_PLAYER_COPY"));
    }
    @Test void waitingAndWritingBackupsDoNotBecomeConfirmed(){
        var l=new ExteriorLedger();var e=OpeningGrantTest.begin(l,ExteriorLedger.Mode.SETTLE);
        l.enqueue(e,OpeningGrantTest.iron("waiting",1,60));
        l.start(e,l.enqueue(e,OpeningGrantTest.iron("writing",1,0)));
        var copy=wrap(l);var before=copy.copy();var text=ExteriorCopyCheck.inspect(copy,null).toString();
        assertTrue(text.contains("GRANT_STOPPED") && text.contains("GRANT_UNCERTAIN"));
        assertEquals(before,copy);
    }
    @Test void brokenCopiesDoNotAppearEmpty(@TempDir Path temp)throws Exception{
        var path=temp.resolve("bad.dat");
        Files.write(path,new byte[]{0,1,2});
        assertThrows(IOException.class,()->ExteriorCopyCheck.read(path));
        try(var out=new GZIPOutputStream(Files.newOutputStream(path))){
            out.write(new byte[]{10,0,0,0,5});
        }
        assertThrows(IOException.class,()->ExteriorCopyCheck.read(path));
        assertThrows(IllegalArgumentException.class,()->ExteriorCopyCheck.inspect(new CompoundTag(),null));
    }
}
