# Colored Lighting

A Fabric library for that gives blocks a colored glow. The light doesn't pass through walls.
The library draws everything itself. Your mod only has to create the blocks.

## 1. Add it to your mod

**Publish the library to your computer.** In the Colored Lighting folder, run:

```
./gradlew publishToMavenLocal
```

**In your mod's `gradle.properties`:**

```properties
colored_lighting_version=1.0.0+1.20.1
```

**In your mod's `build.gradle`:**

```groovy
repositories {
	mavenLocal {
		content { includeGroup "com.tyton.colored_lighting" }
	}
}

dependencies {
	include(modImplementation("com.tyton.colored_lighting:colored_lighting:${project.colored_lighting_version}"))
}
```

`include` bundles the library in your mod's jar, so players don't have to download it.

**In your mod's `fabric.mod.json`,** under `depends`:

```json
"colored_lighting": ">=1.0.0"
```

Then reload the Gradle project in IntelliJ.

## 2. Create a glowing block

The library adds no blocks of its own. It gives you the following, in `com.tyton.colored_lighting.api`:

**`ColoredLightBlock`** is a block class that can be extended to add a glow to your block. 
It can be created with a dye color or a hex code:

```java
// Dye color
new ColoredLightBlock(FabricBlockSettings.create().luminance(state -> 15), DyeColor.BLUE)

// Hex code
new ColoredLightBlock(FabricBlockSettings.create().luminance(state -> 15), 0xFFAA33)
```

**`ColoredLightSource`** is an interface you can put on any block class. 
This can be used if your block class needs functionality from extending another. Only `getLightColor` is required:

```java
public class ColoredLanternBlock extends LanternBlock implements ColoredLightSource {
  private final int lightColor;

  // Dye color
  public ColoredLanternBlock(Settings settings, DyeColor lightColor) {
    this(settings, LightColors.of(lightColor));
  }

  // Hex code
  public ColoredLanternBlock(Settings settings, int lightColor) {
    super(settings);
    this.lightColor = lightColor;
  }

  @Override
  public int getLightColor(BlockState state, BlockView world, BlockPos pos) {
    return lightColor;
  }
}
```

## 3. Customize the glow

You can override any of the following in your block class to change the glow on your block:

| Method | Controls | Default |
|---|---|---|
| `getLightColor` | Color, as `0xRRGGBB` | The color you passed in |
| `getLightRadius` | How far surfaces are tinted, in blocks (15 at most) | The block's luminance |
| `getGlowRadius` | Size of the halo, in blocks | A quarter of the luminance |
| `getGlowIntensity` | Strength, from 0 (off) to 1 | `0.8` |
| `getGlowCenter` | Center of the glow within the block, 0 to 1 on each axis | The middle of the block |

## Good to know

- The glow is visual only. Mob spawning and crop growth use the block's normal luminance.
- The glow fades in daylight, so test at night or indoors.
- Halos fade out between 48 and 64 blocks away.

## Changing the library

1. Run `./gradlew publishToMavenLocal`.
2. In each mod, delete the folder `.gradle/loom-cache/remapped_mods/remapped/com/tyton/colored_lighting`.
   Otherwise the mod keeps using its cached copy of the old 1.0.0.
3. Reload each mod's Gradle project.

**After it has been released,** use a new version for every change:

1. Raise `mod_version` in this project's `gradle.properties`.
2. Run `./gradlew publishToMavenLocal`.
3. Set `colored_lighting_version` to the same version in each mod's `gradle.properties`.
4. Reload each mod's Gradle project.
