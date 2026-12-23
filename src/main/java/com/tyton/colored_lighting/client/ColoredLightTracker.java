package com.tyton.colored_lighting.client;

import com.tyton.colored_lighting.api.ColoredLightSource;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.minecraft.block.BlockState;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.WorldChunk;

import java.util.function.Predicate;

public final class ColoredLightTracker {
  private static final Predicate<BlockState> IS_LIGHT = state -> state.getBlock() instanceof ColoredLightSource;
  private static final Long2ObjectOpenHashMap<LongSet> LIGHTS_BY_CHUNK = new Long2ObjectOpenHashMap<>();
  private static ClientWorld trackedWorld;

  private ColoredLightTracker() {
  }

  public static void register() {
    ClientChunkEvents.CHUNK_LOAD.register(ColoredLightTracker::scanChunk);
    ClientChunkEvents.CHUNK_UNLOAD.register((world, chunk) -> {
      syncWorld(world);
      LIGHTS_BY_CHUNK.remove(chunk.getPos().toLong());
    });
  }

  public static Long2ObjectMap<LongSet> getLights(ClientWorld world) {
    syncWorld(world);
    return LIGHTS_BY_CHUNK;
  }

  public static void onBlockChanged(ClientWorld world, BlockPos pos, BlockState oldState, BlockState newState) {
    syncWorld(world);
    ColoredLightVolumes.onBlockChanged(pos, newState);
    boolean wasLight = IS_LIGHT.test(oldState);
    boolean isLight = IS_LIGHT.test(newState);
    if (wasLight == isLight) {
      return;
    }
    long chunkKey = ChunkPos.toLong(ChunkSectionPos.getSectionCoord(pos.getX()),
        ChunkSectionPos.getSectionCoord(pos.getZ()));
    if (isLight) {
      LIGHTS_BY_CHUNK.computeIfAbsent(chunkKey, key -> new LongOpenHashSet()).add(pos.asLong());
    } else {
      LongSet lights = LIGHTS_BY_CHUNK.get(chunkKey);
      if (lights != null && lights.remove(pos.asLong()) && lights.isEmpty()) {
        LIGHTS_BY_CHUNK.remove(chunkKey);
      }
    }
  }

  private static void scanChunk(ClientWorld world, WorldChunk chunk) {
    syncWorld(world);
    long chunkKey = chunk.getPos().toLong();
    LIGHTS_BY_CHUNK.remove(chunkKey);

    LongSet found = null;
    int startX = chunk.getPos().getStartX();
    int startZ = chunk.getPos().getStartZ();
    ChunkSection[] sections = chunk.getSectionArray();
    for (int index = 0; index < sections.length; index++) {
      ChunkSection section = sections[index];
      if (section.isEmpty() || !section.hasAny(IS_LIGHT)) {
        continue;
      }
      int startY = ChunkSectionPos.getBlockCoord(chunk.sectionIndexToCoord(index));
      for (int y = 0; y < 16; y++) {
        for (int z = 0; z < 16; z++) {
          for (int x = 0; x < 16; x++) {
            if (IS_LIGHT.test(section.getBlockState(x, y, z))) {
              if (found == null) {
                found = new LongOpenHashSet();
              }
              found.add(BlockPos.asLong(startX + x, startY + y, startZ + z));
            }
          }
        }
      }
    }
    if (found != null) {
      LIGHTS_BY_CHUNK.put(chunkKey, found);
    }
    ColoredLightVolumes.onChunkLoaded(startX, startZ, startX + 15, startZ + 15);
  }

  public static boolean contains(ClientWorld world, long pos) {
    syncWorld(world);
    LongSet lights = LIGHTS_BY_CHUNK.get(ChunkPos.toLong(
        ChunkSectionPos.getSectionCoord(BlockPos.unpackLongX(pos)),
        ChunkSectionPos.getSectionCoord(BlockPos.unpackLongZ(pos))));
    return lights != null && lights.contains(pos);
  }

  private static void syncWorld(ClientWorld world) {
    if (world != trackedWorld) {
      LIGHTS_BY_CHUNK.clear();
      ColoredLightVolumes.clear();
      ColoredLightSurfaces.clear();
      trackedWorld = world;
    }
  }
}
