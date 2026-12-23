package com.tyton.colored_lighting.api;

import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.BlockView;

public interface ColoredLightSource {

  int getLightColor(BlockState state, BlockView world, BlockPos pos);

  default float getLightRadius(BlockState state) {
    return state.getLuminance();
  }

  default float getGlowRadius(BlockState state) {
    return state.getLuminance() / 4f;
  }

  default float getGlowIntensity(BlockState state) {
    return 0.8f;
  }

  default Vec3d getGlowCenter(BlockState state) {
    return new Vec3d(0.5, 0.5, 0.5);
  }
}
