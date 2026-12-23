package com.tyton.colored_lighting.api;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.util.DyeColor;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.BlockView;

public class ColoredLightBlock extends Block implements ColoredLightSource {
  private final int lightColor;

  public ColoredLightBlock(Settings settings, DyeColor lightColor) {
    this(settings, LightColors.of(lightColor));
  }

  public ColoredLightBlock(Settings settings, int lightColor) {
    super(settings);
    this.lightColor = lightColor;
  }

  @Override
  public int getLightColor(BlockState state, BlockView world, BlockPos pos) {
    return lightColor;
  }
}
