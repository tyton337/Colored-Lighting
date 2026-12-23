package com.tyton.colored_lighting.client;

import com.tyton.colored_lighting.api.ColoredLightSource;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.block.BlockState;
import net.minecraft.client.gl.ShaderProgram;
import net.minecraft.client.gl.VertexBuffer;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.Frustum;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

public final class ColoredLightSurfaces {
  private static final float MAX_TINT = 0.85f;
  private static final float TINT_FLOOR = 0.35f;
  private static final int MAX_REBUILDS_PER_FRAME = 4;
  private static final double MAX_DRAW_DISTANCE = 80.0;
  private static final int[][] CORNERS = {{-1, -1}, {1, -1}, {1, 1}, {-1, 1}};
  private static final int[][] DIRECTIONS = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
  private static final int[][] TANGENT_U = {{0, 1, 0}, {0, 1, 0}, {1, 0, 0}, {1, 0, 0}, {1, 0, 0}, {1, 0, 0}};
  private static final int[][] TANGENT_V = {{0, 0, 1}, {0, 0, 1}, {0, 0, 1}, {0, 0, 1}, {0, 1, 0}, {0, 1, 0}};

  private static final Long2ObjectOpenHashMap<Section> SECTIONS = new Long2ObjectOpenHashMap<>();
  private static final BufferBuilder BUILDER = new BufferBuilder(4096);

  private ColoredLightSurfaces() {
  }

  private static final class Section {
    VertexBuffer buffer;
    boolean dirty = true;
  }

  static void markDirty(ColoredLightVolumes.Volume volume) {
    int minX = ChunkSectionPos.getSectionCoord(volume.originX());
    int minY = ChunkSectionPos.getSectionCoord(volume.originY());
    int minZ = ChunkSectionPos.getSectionCoord(volume.originZ());
    int maxX = ChunkSectionPos.getSectionCoord(volume.originX() + ColoredLightVolumes.GRID - 1);
    int maxY = ChunkSectionPos.getSectionCoord(volume.originY() + ColoredLightVolumes.GRID - 1);
    int maxZ = ChunkSectionPos.getSectionCoord(volume.originZ() + ColoredLightVolumes.GRID - 1);
    for (int x = minX; x <= maxX; x++) {
      for (int y = minY; y <= maxY; y++) {
        for (int z = minZ; z <= maxZ; z++) {
          SECTIONS.computeIfAbsent(ChunkSectionPos.asLong(x, y, z), key -> new Section()).dirty = true;
        }
      }
    }
  }

  public static void rebuildDirty(ClientWorld world) {
    int budget = MAX_REBUILDS_PER_FRAME;
    for (Iterator<Long2ObjectMap.Entry<Section>> it = SECTIONS.long2ObjectEntrySet().iterator();
         it.hasNext() && budget > 0; ) {
      Long2ObjectMap.Entry<Section> entry = it.next();
      Section section = entry.getValue();
      if (!section.dirty) {
        continue;
      }
      budget--;
      section.dirty = false;
      if (!build(world, entry.getLongKey(), section)) {
        it.remove();
      }
    }
  }

  public static void draw(Matrix4f matrix, Vec3d cameraPos, Frustum frustum, float strength) {
    if (SECTIONS.isEmpty() || strength <= 0f) {
      return;
    }
    ShaderProgram shader = GameRenderer.getPositionColorProgram();
    if (shader == null) {
      return;
    }
    RenderSystem.setShader(() -> shader);
    RenderSystem.enableBlend();
    RenderSystem.blendFuncSeparate(GlStateManager.SrcFactor.DST_COLOR, GlStateManager.DstFactor.ONE_MINUS_SRC_ALPHA,
        GlStateManager.SrcFactor.ZERO, GlStateManager.DstFactor.ONE);
    RenderSystem.setShaderColor(strength, strength, strength, strength);
    RenderSystem.enableDepthTest();
    RenderSystem.depthMask(false);
    RenderSystem.disableCull();
    RenderSystem.enablePolygonOffset();
    RenderSystem.polygonOffset(-1f, -10f);

    Matrix4f projection = RenderSystem.getProjectionMatrix();
    double maxDistanceSq = MAX_DRAW_DISTANCE * MAX_DRAW_DISTANCE;
    for (Long2ObjectMap.Entry<Section> entry : SECTIONS.long2ObjectEntrySet()) {
      VertexBuffer buffer = entry.getValue().buffer;
      if (buffer == null) {
        continue;
      }
      long key = entry.getLongKey();
      double x = ChunkSectionPos.getBlockCoord(ChunkSectionPos.unpackX(key));
      double y = ChunkSectionPos.getBlockCoord(ChunkSectionPos.unpackY(key));
      double z = ChunkSectionPos.getBlockCoord(ChunkSectionPos.unpackZ(key));
      if (cameraPos.squaredDistanceTo(x + 8, y + 8, z + 8) > maxDistanceSq
          || (frustum != null && !frustum.isVisible(new Box(x, y, z, x + 16, y + 16, z + 16)))) {
        continue;
      }
      Matrix4f view = new Matrix4f(matrix).translate(
          (float) (x - cameraPos.x), (float) (y - cameraPos.y), (float) (z - cameraPos.z));
      buffer.bind();
      buffer.draw(view, projection, shader);
    }
    VertexBuffer.unbind();

    RenderSystem.polygonOffset(0f, 0f);
    RenderSystem.disablePolygonOffset();
    RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
    RenderSystem.enableCull();
    RenderSystem.depthMask(true);
    RenderSystem.defaultBlendFunc();
    RenderSystem.disableBlend();
  }

  public static void clear() {
    for (Section section : SECTIONS.values()) {
      if (section.buffer != null) {
        section.buffer.close();
      }
    }
    SECTIONS.clear();
  }

  private record Contributor(ColoredLightVolumes.Volume volume, float r, float g, float b, float strength) {
  }

  private static boolean build(ClientWorld world, long sectionKey, Section section) {
    int baseX = ChunkSectionPos.getBlockCoord(ChunkSectionPos.unpackX(sectionKey));
    int baseY = ChunkSectionPos.getBlockCoord(ChunkSectionPos.unpackY(sectionKey));
    int baseZ = ChunkSectionPos.getBlockCoord(ChunkSectionPos.unpackZ(sectionKey));

    List<Contributor> contributors = findContributors(world, baseX, baseY, baseZ);
    Int2ObjectOpenHashMap<float[]> faces = new Int2ObjectOpenHashMap<>();
    for (Contributor contributor : contributors) {
      addLight(contributor, baseX, baseY, baseZ, faces);
    }

    if (faces.isEmpty()) {
      closeBuffer(section);
      return false;
    }
    BUILDER.begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
    for (Int2ObjectOpenHashMap.Entry<float[]> face : faces.int2ObjectEntrySet()) {
      emitFace(face.getIntKey(), face.getValue());
    }
    BufferBuilder.BuiltBuffer built = BUILDER.endNullable();
    if (built == null) {
      closeBuffer(section);
      return false;
    }
    if (section.buffer == null) {
      section.buffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
    }
    section.buffer.bind();
    section.buffer.upload(built);
    VertexBuffer.unbind();
    return true;
  }

  private static List<Contributor> findContributors(ClientWorld world, int baseX, int baseY, int baseZ) {
    List<Contributor> contributors = new ArrayList<>();
    BlockPos.Mutable lightPos = new BlockPos.Mutable();
    for (Long2ObjectMap.Entry<ColoredLightVolumes.Volume> entry : ColoredLightVolumes.all().long2ObjectEntrySet()) {
      ColoredLightVolumes.Volume volume = entry.getValue();
      if (!volume.built
          || baseX + 15 < volume.originX() || baseX > volume.originX() + ColoredLightVolumes.GRID - 1
          || baseY + 15 < volume.originY() || baseY > volume.originY() + ColoredLightVolumes.GRID - 1
          || baseZ + 15 < volume.originZ() || baseZ > volume.originZ() + ColoredLightVolumes.GRID - 1) {
        continue;
      }
      lightPos.set(entry.getLongKey());
      BlockState state = world.getBlockState(lightPos);
      if (!(state.getBlock() instanceof ColoredLightSource source)) {
        continue;
      }
      float strength = source.getGlowIntensity(state);
      if (strength <= 0f) {
        continue;
      }
      int color = source.getLightColor(state, world, lightPos);
      float r = ((color >> 16) & 0xFF) / 255f;
      float g = ((color >> 8) & 0xFF) / 255f;
      float b = (color & 0xFF) / 255f;
      float scale = 1f / Math.max(Math.max(r, Math.max(g, b)), TINT_FLOOR);
      contributors.add(new Contributor(volume, r * scale, g * scale, b * scale, strength));
    }
    return contributors;
  }

  private static void addLight(Contributor light, int baseX, int baseY, int baseZ, Int2ObjectOpenHashMap<float[]> faces) {
    ColoredLightVolumes.Volume volume = light.volume();
    for (int ly = 0; ly < 16; ly++) {
      for (int lz = 0; lz < 16; lz++) {
        for (int lx = 0; lx < 16; lx++) {
          int x = baseX + lx;
          int y = baseY + ly;
          int z = baseZ + lz;
          if (volume.level(x, y, z) <= 0f || volume.isSolid(x, y, z)) {
            continue;
          }
          for (int direction = 0; direction < 6; direction++) {
            int[] d = DIRECTIONS[direction];
            if (!volume.isSolid(x + d[0], y + d[1], z + d[2])) {
              continue;
            }
            int[] u = TANGENT_U[direction];
            int[] v = TANGENT_V[direction];
            int key = (lx | (ly << 4) | (lz << 8)) << 3 | direction;
            float[] sums = faces.computeIfAbsent(key, k -> new float[16]);
            for (int corner = 0; corner < 4; corner++) {
              int su = CORNERS[corner][0];
              int sv = CORNERS[corner][1];
              float weight = cornerLevel(volume, x, y, z, u, v, su, sv) * light.strength();
              sums[corner * 4] += weight;
              sums[corner * 4 + 1] += weight * light.r();
              sums[corner * 4 + 2] += weight * light.g();
              sums[corner * 4 + 3] += weight * light.b();
            }
          }
        }
      }
    }
  }

  private static float cornerLevel(ColoredLightVolumes.Volume volume, int x, int y, int z,
                                   int[] u, int[] v, int su, int sv) {
    float total = volume.level(x, y, z);
    int count = 1;
    int[][] offsets = {{su, 0}, {0, sv}, {su, sv}};
    for (int[] offset : offsets) {
      int cx = x + u[0] * offset[0] + v[0] * offset[1];
      int cy = y + u[1] * offset[0] + v[1] * offset[1];
      int cz = z + u[2] * offset[0] + v[2] * offset[1];
      if (!volume.isSolid(cx, cy, cz)) {
        total += volume.level(cx, cy, cz);
        count++;
      }
    }
    return total / count;
  }

  private static void emitFace(int key, float[] sums) {
    int direction = key & 7;
    int cell = key >> 3;
    int lx = cell & 15;
    int ly = (cell >> 4) & 15;
    int lz = (cell >> 8) & 15;
    int[] d = DIRECTIONS[direction];
    int[] u = TANGENT_U[direction];
    int[] v = TANGENT_V[direction];
    float px = lx + (d[0] > 0 ? 1 : 0);
    float py = ly + (d[1] > 0 ? 1 : 0);
    float pz = lz + (d[2] > 0 ? 1 : 0);
    for (int corner = 0; corner < 4; corner++) {
      float weight = sums[corner * 4];
      float alpha = Math.min(weight, 1f) * MAX_TINT;
      float r = weight > 0f ? sums[corner * 4 + 1] / weight : 1f;
      float g = weight > 0f ? sums[corner * 4 + 2] / weight : 1f;
      float b = weight > 0f ? sums[corner * 4 + 3] / weight : 1f;
      float cu = CORNERS[corner][0] > 0 ? 1 : 0;
      float cv = CORNERS[corner][1] > 0 ? 1 : 0;
      BUILDER.vertex(px + u[0] * cu + v[0] * cv, py + u[1] * cu + v[1] * cv, pz + u[2] * cu + v[2] * cv)
          .color(r * alpha, g * alpha, b * alpha, alpha)
          .next();
    }
  }

  private static void closeBuffer(Section section) {
    if (section.buffer != null) {
      section.buffer.close();
      section.buffer = null;
    }
  }
}
