package com.tyton.colored_lighting.client;

import net.fabricmc.api.ClientModInitializer;

public class ColoredLightingClient implements ClientModInitializer {
  @Override
  public void onInitializeClient() {
    ColoredLightTracker.register();
    ColoredLightRenderer.register();
  }
}
