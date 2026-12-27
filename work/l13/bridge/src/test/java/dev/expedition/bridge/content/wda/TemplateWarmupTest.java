package dev.expedition.bridge.content.wda;

import java.util.*;
import java.util.concurrent.*;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TemplateWarmupTest {
    @Test void allAndOnlyFixedBodyPartsInOneSequentialJob(){
        var queue=new ArrayDeque<Runnable>();
        var seen=new ArrayList<ResourceLocation>();
        var keys=AviaryLayout.bodyTemplates();
        var future=TemplateWarmup.submit(keys,seen::add,queue::add);
        assertEquals(1,queue.size());
        assertFalse(future.isDone());
        assertTrue(seen.isEmpty());
        queue.remove().run();
        future.join();
        assertEquals(keys,seen);
        assertEquals(27,new HashSet<>(seen).size());
        for(int i=0;i<27;i++)assertEquals("dungeons_arise:aviary/aviary_part_"+i,seen.get(i).toString());
    }
    @Test void cancellationAndTimeoutPreventFurtherReads(){
        var queue=new ArrayDeque<Runnable>();
        var seen=new ArrayList<ResourceLocation>();
        var keys=AviaryLayout.bodyTemplates();
        var cancelled=TemplateWarmup.submit(keys,seen::add,queue::add);
        cancelled.cancel(false);
        queue.remove().run();
        assertTrue(seen.isEmpty());
        var timed=new java.util.concurrent.atomic.AtomicReference<CompletableFuture<Void>>();
        timed.set(TemplateWarmup.submit(keys,key->{
            seen.add(key);
            timed.get().completeExceptionally(new TimeoutException());
        },queue::add));
        queue.remove().run();
        assertEquals(keys.subList(0,1),seen);
        assertThrows(CompletionException.class,timed.get()::join);
    }
    @Test void firstFailureStopsBatchAndRejectedWorkFailsEnqueue(){
        var keys=AviaryLayout.bodyTemplates();
        var seen=new ArrayList<ResourceLocation>();
        var failure=new IllegalStateException();
        var f=TemplateWarmup.submit(keys,key->{seen.add(key);throw failure;},Runnable::run);
        assertSame(failure,assertThrows(CompletionException.class,f::join).getCause());
        assertEquals(1,seen.size());
        assertThrows(RejectedExecutionException.class,()->TemplateWarmup.submit(keys,seen::add,
                task->{throw new RejectedExecutionException();}));
        assertThrows(IllegalArgumentException.class,()->TemplateWarmup.submit(List.of(),seen::add,Runnable::run));
    }
}
