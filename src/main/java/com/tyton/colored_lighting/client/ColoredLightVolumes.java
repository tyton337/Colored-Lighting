package com.tyton.colored_lighting.client;

import com.tyton.colored_lighting.api.ColoredLightSource;
import it.unimi.dsi.fastutil.ints.IntArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.block.BlockState;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;

import java.util.Arrays;
import java.util.Iterator;

public final class ColoredLightVolumes {
  public static final int GRID = 32;
  public static final int REACH = 15;
  private static final int VOXELS = GRID * GRID * GRID;
  private static final int MAX_REBUILDS_PER_FRAME = 8;
  private static final int[][] DIRECTIONS = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};

  private static final Long2ObjectOpenHashMap<Volume> VOLUMES = new Long2ObjectOpenHashMap<>();
  private static final IntArrayFIFOQueue QUEUE = new IntArrayFIFOQueue();
  private static int rebuildBudget;

  private ColoredLightVolumes() {
  }

  public static final class Volume {
    final byte[] levels = new byte[VOXELS];
    final boolean[] solid = new boolean[VOXELS];
    final int originX;
    final int originY;
    final int originZ;
    int startLevel;
    boolean dirty = true;
    boolean built;

    Volume(BlockPos light) {
      originX = light.getX() - REACH;
      originY = light.getY() - REACH;
      originZ = light.getZ() - REACH;
    }

    public float level(int x, int y, int z) {
      int i = index(x - originX, y - originY, z - originZ);
      return i < 0 ? 0f : levels[i] / (float) startLevel;
    }

    public boolean isSolid(int x, int y, int z) {
      int i = index(x - originX, y - originY, z - originZ);
      return i >= 0 && solid[i];
    }

    public int originX() {
      return originX;
    }

    public int originY() {
      return originY;
    }

    public int originZ() {
      return originZ;
    }
  }

  public static void beginFrame() {
    rebuildBudget = MAX_REBUILDS_PER_FRAME;
  }

  public static Volume get(ClientWorld world, BlockPos pos, float radius) {
    Volume volume = VOLUMES.computeIfAbsent(pos.asLong(), key -> new Volume(pos));
    int startLevel = MathHelper.clamp(Math.round(radius), 1, REACH);
    if ((volume.dirty || volume.startLevel != startLevel) && rebuildBudget > 0) {
      rebuildBudget--;
      build(world, pos, startLevel, volume);
      ColoredLightSurfaces.markDirty(volume);
    }
    return volume.built ? volume : null;
  }

  public static Long2ObjectMap<Volume> all() {
    return VOLUMES;
  }

  public static void onBlockChanged(BlockPos pos, BlockState newState) {
    long key = pos.asLong();
    Volume own = VOLUMES.get(key);
    if (own != null && !(newState.getBlock() instanceof ColoredLightSource)) {
      VOLUMES.remove(key);
      ColoredLightSurfaces.markDirty(own);
    }
    markDirty(pos.getX(), pos.getY(), pos.getZ(), pos.getX(), pos.getY(), pos.getZ());
  }

  public static void onChunkLoaded(int minX, int minZ, int maxX, int maxZ) {
    markDirty(minX, Integer.MIN_VALUE / 2, minZ, maxX, Integer.MAX_VALUE / 2, maxZ);
  }

  public static void prune(ClientWorld world) {
    for (Iterator<Long2ObjectMap.Entry<Volume>> it = VOLUMES.long2ObjectEntrySet().iterator(); it.hasNext(); ) {
      Long2ObjectMap.Entry<Volume> entry = it.next();
      if (!ColoredLightTracker.contains(world, entry.getLongKey())) {
        ColoredLightSurfaces.markDirty(entry.getValue());
        it.remove();
      }
    }
  }

  public static void clear() {
    VOLUMES.clear();
  }

  private static void markDirty(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
    for (Volume volume : VOLUMES.values()) {
      if (maxX >= volume.originX && minX < volume.originX + GRID
          && maxY >= volume.originY && minY < volume.originY + GRID
          && maxZ >= volume.originZ && minZ < volume.originZ + GRID) {
        volume.dirty = true;
      }
    }
  }

  private static void build(ClientWorld world, BlockPos light, int startLevel, Volume volume) {
    byte[] levels = volume.levels;
    boolean[] solid = volume.solid;
    boolean[] checked = new boolean[VOXELS];
    Arrays.fill(levels, (byte) 0);
    Arrays.fill(solid, false);
    QUEUE.clear();
    BlockPos.Mutable cursor = new BlockPos.Mutable();
    byte[] opacity = new byte[VOXELS];

    int start = index(REACH, REACH, REACH);
    levels[start] = (byte) startLevel;
    checked[start] = true;
    QUEUE.enqueue(start);
    while (!QUEUE.isEmpty()) {
      int current = QUEUE.dequeueInt();
      int level = levels[current];
      int cx = current % GRID;
      int cy = (current / GRID) % GRID;
      int cz = current / (GRID * GRID);
      for (int[] direction : DIRECTIONS) {
        int neighbor = index(cx + direction[0], cy + direction[1], cz + direction[2]);
        if (neighbor < 0) {
          continue;
        }

        if (!checked[neighbor]) {
          checked[neighbor] = true;
          cursor.set(volume.originX + cx + direction[0], volume.originY + cy + direction[1],
              volume.originZ + cz + direction[2]);
          BlockState state = world.getBlockState(cursor);
          if (state.isOpaqueFullCube(world, cursor)) {
            solid[neighbor] = true;
          } else {
            opacity[neighbor] = (byte) Math.min(state.getOpacity(world, cursor), REACH);
          }
        }
        if (solid[neighbor] || opacity[neighbor] >= REACH) {
          continue;
        }
        int next = level - Math.max(1, opacity[neighbor]);
        if (next > levels[neighbor]) {
          levels[neighbor] = (byte) next;
          QUEUE.enqueue(neighbor);
        }
      }
    }
    volume.startLevel = startLevel;
    volume.dirty = false;
    volume.built = true;
  }

  static int index(int x, int y, int z) {
    if (x < 0 || y < 0 || z < 0 || x >= GRID || y >= GRID || z >= GRID) {
      return -1;
    }
    return x + GRID * (y + GRID * z);
  }
}
