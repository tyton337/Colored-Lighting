package com.tyton.colored_lighting.api;

import net.minecraft.util.DyeColor;

public final class LightColors {
  private LightColors() {
  }

  public static int of(DyeColor color) {
    return switch (color) {
      case BLACK -> 0x080A0F;
      case BLUE -> 0x2D2F8F;
      case BROWN -> 0x603C20;
      case CYAN -> 0x157788;
      case GRAY -> 0x373A3E;
      case GREEN -> 0x495B24;
      case LIGHT_BLUE -> 0x2489C7;
      case LIGHT_GRAY -> 0x7D7D73;
      case LIME -> 0x5EA919;
      case MAGENTA -> 0xA9309F;
      case ORANGE -> 0xE06101;
      case PINK -> 0xD6658F;
      case PURPLE -> 0x64209C;
      case RED -> 0x8E2121;
      case WHITE -> 0xCFD5D6;
      case YELLOW -> 0xF1AF15;
    };
  }
}
