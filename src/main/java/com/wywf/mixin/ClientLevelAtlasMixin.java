package com.wywf.mixin;

import com.wywf.client.PlayerAtlas;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientLevel.class)
public abstract class ClientLevelAtlasMixin {
    @Inject(method = "setBlocksDirty", at = @At("RETURN"))
    private void wywf$surfaceChanged(BlockPos pos, BlockState previous, BlockState current, CallbackInfo callback) {
        if (previous != current) PlayerAtlas.blockChanged((ClientLevel) (Object) this, pos);
    }
}
