package dev.expedition.bridge.content.wda;

import java.util.List;
import java.util.concurrent.*;
import java.util.function.Consumer;
import net.minecraft.resources.ResourceLocation;

/** One sequential reader. Cancellation does not interrupt a cache fill already in progress. */
final class TemplateWarmup {
    private TemplateWarmup() {}

    static CompletableFuture<Void> submit(List<ResourceLocation> keys, Consumer<ResourceLocation> read, Executor worker){
        var batch=List.copyOf(keys);
        if(batch.isEmpty())throw new IllegalArgumentException("Empty template batch");
        var result=new CompletableFuture<Void>();
        worker.execute(()->{
            try {
                for(var key:batch){
                    if(result.isDone())return;
                    read.accept(key);
                }
                result.complete(null);
            } catch(Throwable failure){
                result.completeExceptionally(failure);
                if(failure instanceof Error fatal)throw fatal;
            }
        });
        return result.orTimeout(120,TimeUnit.SECONDS);
    }
}
