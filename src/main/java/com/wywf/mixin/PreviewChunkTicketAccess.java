package com.wywf.mixin;

import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ChunkResult;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import java.util.concurrent.CompletableFuture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(ServerChunkCache.class)
public interface PreviewChunkTicketAccess {
    @Invoker("runDistanceManagerUpdates")
    boolean wywf_updateChunkTickets();

    @Invoker("getChunkFutureMainThread")
    CompletableFuture<ChunkResult<ChunkAccess>> wywf_requestChunk(int x, int z, ChunkStatus status, boolean create);
}
