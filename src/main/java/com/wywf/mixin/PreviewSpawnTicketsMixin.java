package com.wywf.mixin;

import com.wywf.verify.PreviewWorld;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

@Mixin(MinecraftServer.class)
public abstract class PreviewSpawnTicketsMixin {
    // 1.20.1–1.20.4 otherwise prepare a full 21-by-21 spawn region before a single check
    // keep vanilla's spawn position and finish the normal startup with one ticking chunk
    @ModifyArg(method = "prepareLevels", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerChunkCache;addRegionTicket(Lnet/minecraft/server/level/TicketType;Lnet/minecraft/world/level/ChunkPos;ILjava/lang/Object;)V"),
            index = 2, require = 0)
    private int wywf_previewSpawnTicketRadius(int radius) {
        return PreviewWorld.quiet((MinecraftServer) (Object) this) ? 1 : radius;
    }

    @ModifyConstant(method = "prepareLevels", constant = @Constant(intValue = 441), require = 0)
    private int wywf_previewSpawnChunkCount(int chunks) {
        return PreviewWorld.quiet((MinecraftServer) (Object) this) ? 1 : chunks;
    }
}
