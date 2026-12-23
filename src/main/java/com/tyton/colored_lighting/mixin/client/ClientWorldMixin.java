package com.tyton.colored_lighting.mixin.client;

import com.tyton.colored_lighting.client.ColoredLightTracker;
import net.minecraft.block.BlockState;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientWorld.class)
public abstract class ClientWorldMixin {
  @Inject(method = "updateListeners", at = @At("HEAD"))
  private void colored_lighting$trackColoredLights(BlockPos pos, BlockState oldState, BlockState newState, int flags,
                                                   CallbackInfo ci) {
    ColoredLightTracker.onBlockChanged((ClientWorld) (Object) this, pos, oldState, newState);
  }
}
