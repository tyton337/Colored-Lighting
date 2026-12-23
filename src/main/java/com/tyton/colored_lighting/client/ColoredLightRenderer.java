package com.tyton.colored_lighting.client;

import com.tyton.colored_lighting.api.ColoredLightSource;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.block.BlockState;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.BufferRenderer;
import net.minecraft.client.render.Frustum;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.BlockView;
import net.minecraft.world.LightType;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class ColoredLightRenderer {
  private static final int RING_COUNT = 8;
  private static final int SEGMENTS = 16;
  private static final int PRUNE_INTERVAL_FRAMES = 40;
  private static final double MAX_DISTANCE = 64.0;
  private static final double FADE_START = 48.0;
  private static final float[] COS = new float[SEGMENTS];
  private static final float[] SIN = new float[SEGMENTS];
  private static final float DARK_LUMINANCE = 0.35f;
  private static final float MIN_OCCLUSION = 0.02f;
  private static final float MIN_VERTEX_ALPHA = 1f / 255f;
  private static final float MAX_ADDED_LUMINANCE = 0.22f;
  private static final float HALO_FADE_STEP = 0.15f;

  private static final Long2FloatOpenHashMap HALO_VISIBILITY = new Long2FloatOpenHashMap();
  private static int framesUntilPrune;

  static {
    for (int i = 0; i < SEGMENTS; i++) {
      double angle = Math.PI * 2 * i / SEGMENTS;
      COS[i] = (float) Math.cos(angle);
      SIN[i] = (float) Math.sin(angle);
    }
  }

  private ColoredLightRenderer() {
  }

  public static void register() {
    WorldRenderEvents.AFTER_TRANSLUCENT.register(ColoredLightRenderer::render);
  }

  private static void render(WorldRenderContext context) {
    ClientWorld world = context.world();
    Long2ObjectMap<LongSet> lightsByChunk = ColoredLightTracker.getLights(world);
    Vec3d cameraPos = context.camera().getPos();
    Frustum frustum = context.frustum();
    Matrix4f matrix = context.matrixStack().peek().getPositionMatrix();
    float daylight = MathHelper.clamp((world.getSkyBrightness(context.tickDelta()) - 0.2f) / 0.8f, 0f, 1f);

    ColoredLightVolumes.beginFrame();
    if (--framesUntilPrune <= 0) {
      framesUntilPrune = PRUNE_INTERVAL_FRAMES;
      ColoredLightVolumes.prune(world);
      HALO_VISIBILITY.keySet().removeIf(key -> !ColoredLightTracker.contains(world, key));
    }

    double buildDistance = MAX_DISTANCE + ColoredLightVolumes.REACH;
    BufferBuilder halos = null;
    Quaternionf rotation = context.camera().getRotation();
    Vector3f right = new Vector3f(1f, 0f, 0f).rotate(rotation);
    Vector3f up = new Vector3f(0f, 1f, 0f).rotate(rotation);
    int cameraChunkX = MathHelper.floor(cameraPos.x) >> 4;
    int cameraChunkZ = MathHelper.floor(cameraPos.z) >> 4;
    int chunkRadius = MathHelper.ceil(buildDistance / 16.0) + 1;
    BlockPos.Mutable pos = new BlockPos.Mutable();

    for (Long2ObjectMap.Entry<LongSet> entry : lightsByChunk.long2ObjectEntrySet()) {
      long chunkKey = entry.getLongKey();
      if (Math.abs(ChunkPos.getPackedX(chunkKey) - cameraChunkX) > chunkRadius
          || Math.abs(ChunkPos.getPackedZ(chunkKey) - cameraChunkZ) > chunkRadius) {
        continue;
      }
      for (LongIterator it = entry.getValue().iterator(); it.hasNext(); ) {
        pos.set(it.nextLong());
        BlockState state = world.getBlockState(pos);
        if (!(state.getBlock() instanceof ColoredLightSource source)) {
          continue;
        }
        Vec3d offset = source.getGlowCenter(state);
        double cx = pos.getX() + offset.x;
        double cy = pos.getY() + offset.y;
        double cz = pos.getZ() + offset.z;
        double distanceSq = cameraPos.squaredDistanceTo(cx, cy, cz);
        if (distanceSq > buildDistance * buildDistance) {
          continue;
        }
        float lightRadius = source.getLightRadius(state);
        if (lightRadius > 0f) {
          ColoredLightVolumes.get(world, pos, lightRadius);
        }
        float intensity = source.getGlowIntensity(state);
        float haloRadius = source.getGlowRadius(state);
        if (intensity <= 0f || haloRadius <= 0f || distanceSq > MAX_DISTANCE * MAX_DISTANCE
            || (frustum != null && !frustum.isVisible(new Box(cx - haloRadius, cy - haloRadius, cz - haloRadius,
            cx + haloRadius, cy + haloRadius, cz + haloRadius)))) {
          continue;
        }
        float visibility = updateHaloVisibility(world, pos, cameraPos, new Vec3d(cx, cy, cz));
        if (visibility <= 0f) {
          continue;
        }
        double distance = Math.sqrt(distanceSq);
        float fade = distance <= FADE_START ? 1f : (float) (1.0 - (distance - FADE_START) / (MAX_DISTANCE - FADE_START));
        float skyExposure = world.getLightLevel(LightType.SKY, pos) / 15f * daylight;
        float alpha = intensity * fade * visibility * (1f - 0.75f * skyExposure);
        if (alpha <= 0.01f) {
          continue;
        }

        int color = source.getLightColor(state, world, pos);
        float r = ((color >> 16) & 0xFF) / 255f;
        float g = ((color >> 8) & 0xFF) / 255f;
        float b = (color & 0xFF) / 255f;
        float occlusion = occlusion(r, g, b);
        float luminance = luminance(r, g, b);
        if (luminance > MAX_ADDED_LUMINANCE) {
          float scale = MAX_ADDED_LUMINANCE / luminance;
          r *= scale;
          g *= scale;
          b *= scale;
        }

        float x = (float) (cx - cameraPos.x);
        float y = (float) (cy - cameraPos.y);
        float z = (float) (cz - cameraPos.z);
        if (halos == null) {
          halos = Tessellator.getInstance().getBuffer();
          halos.begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
        }
        emitHalo(halos, matrix, right, up, x, y, z, haloRadius, r, g, b, occlusion, alpha);
      }
    }

    ColoredLightSurfaces.rebuildDirty(world);
    ColoredLightSurfaces.draw(matrix, cameraPos, frustum, 1f - 0.75f * daylight);

    if (halos != null) {
      RenderSystem.setShader(GameRenderer::getPositionColorProgram);
      RenderSystem.enableBlend();
      RenderSystem.blendFunc(GlStateManager.SrcFactor.ONE, GlStateManager.DstFactor.ONE_MINUS_SRC_ALPHA);
      RenderSystem.disableDepthTest();
      RenderSystem.depthMask(false);
      RenderSystem.disableCull();
      BufferRenderer.drawWithGlobalProgram(halos.end());
      RenderSystem.enableDepthTest();
      RenderSystem.enableCull();
      RenderSystem.depthMask(true);
      RenderSystem.defaultBlendFunc();
      RenderSystem.disableBlend();
    }
  }

  private static float updateHaloVisibility(ClientWorld world, BlockPos light, Vec3d cameraPos, Vec3d center) {
    long key = light.asLong();
    float target = isBlocked(world, light, cameraPos, center) ? 0f : 1f;
    float current = HALO_VISIBILITY.getOrDefault(key, target);
    float next = current < target ? Math.min(target, current + HALO_FADE_STEP)
        : Math.max(target, current - HALO_FADE_STEP);
    HALO_VISIBILITY.put(key, next);
    return next;
  }

  private static boolean isBlocked(ClientWorld world, BlockPos light, Vec3d from, Vec3d to) {
    Boolean blocked = BlockView.raycast(from, to, world, (view, pos) -> {
      if (pos.equals(light)) {
        return null;
      }
      return view.getBlockState(pos).isOpaqueFullCube(view, pos) ? Boolean.TRUE : null;
    }, view -> Boolean.FALSE);
    return Boolean.TRUE.equals(blocked);
  }

  private static float occlusion(float r, float g, float b) {
    return MathHelper.clamp(1f - luminance(r, g, b) / DARK_LUMINANCE, MIN_OCCLUSION, 1f);
  }

  private static float luminance(float r, float g, float b) {
    return 0.2126f * r + 0.7152f * g + 0.0722f * b;
  }

  private static void emitHalo(BufferBuilder buffer, Matrix4f matrix, Vector3f right, Vector3f up,
                               float x, float y, float z, float radius,
                               float r, float g, float b, float occlusion, float alpha) {
    for (int ring = 0; ring < RING_COUNT; ring++) {
      float innerT = (float) ring / RING_COUNT;
      float outerT = (float) (ring + 1) / RING_COUNT;
      float innerWeight = alpha * falloff(innerT);
      float outerWeight = alpha * falloff(outerT);
      for (int segment = 0; segment < SEGMENTS; segment++) {
        int next = (segment + 1) % SEGMENTS;
        ringVertex(buffer, matrix, right, up, x, y, z, radius * innerT, segment, r, g, b, occlusion, innerWeight);
        ringVertex(buffer, matrix, right, up, x, y, z, radius * outerT, segment, r, g, b, occlusion, outerWeight);
        ringVertex(buffer, matrix, right, up, x, y, z, radius * outerT, next, r, g, b, occlusion, outerWeight);
        ringVertex(buffer, matrix, right, up, x, y, z, radius * innerT, next, r, g, b, occlusion, innerWeight);
      }
    }
  }

  private static float falloff(float t) {
    float f = 1f - t * t * (3f - 2f * t);
    return f * f;
  }

  private static void ringVertex(BufferBuilder buffer, Matrix4f matrix, Vector3f right, Vector3f up,
                                 float x, float y, float z, float distance, int segment,
                                 float r, float g, float b, float occlusion, float weight) {
    float dx = COS[segment] * distance;
    float dy = SIN[segment] * distance;
    buffer.vertex(matrix,
            x + right.x() * dx + up.x() * dy,
            y + right.y() * dx + up.y() * dy,
            z + right.z() * dx + up.z() * dy)
        .color(r * weight, g * weight, b * weight, weight > 0f ? Math.max(occlusion * weight, MIN_VERTEX_ALPHA) : 0f)
        .next();
  }
}
