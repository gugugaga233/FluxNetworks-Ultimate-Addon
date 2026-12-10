# 构建 / Building

仓库不分发原版前置和第三方依赖 JAR。下载后将它们放在各自 Gradle 工程下的路径中，不要加入 Git。Windows 使用 `gradlew.bat`，Linux/macOS 使用 `./gradlew`。

This repository does not distribute the official dependency or third-party libraries. Supply the listed inputs relative to each project, and keep them out of Git.

## NeoForge · Minecraft 1.21.1

JDK 21，仓库根目录 / run in the repository root.

- 原版前置 / Official input: `local-deps/FluxNetworks-1.21.1-8.0.0.jar`（也可用 / override with `-PofficialFluxJar=<path>`）。
- SHA-256: `29E511B2D76F85BD247AA213A92BB059ECC037FCC3FED82BAFFCFF97B638D3A6`。
- 构建 / Build: `.\gradlew.bat build`（含 / includes `auditAddonJar`）。
- 产物 / Output: `build/libs/FluxNetworks-Ultimate-Addon-1.21.1-1.0.29.jar`。

`patch-source/FluxNetworks-1.21.1-8.0.1-modded.jar` 是哈希锁定的构建基线，不是要安装的模组。`neo-overlay-source/src/` 是在此基线上额外编译的源码和资源，不是完整基线源码。

The hash-pinned JAR in `patch-source/` is a build baseline, not a runtime install. `neo-overlay-source/src/` contains the compiled overlays, not the full baseline source tree.

## Forge · Minecraft 1.20.1

JDK 17，在 / run in `forge-1.20.1/`。

| Local path | Build input |
| --- | --- |
| `patch-source/FluxNetworks-1.20.1-7.2.1.15.jar` | Official Flux Networks; SHA-256 `8D24F39B6E1B2D83426A28A62AE0B65294B7E6E925E39A26B62F8AE077F54A89` |
| `optional-libs/the-one-probe-1.20.1-forge-10.0.1.jar` | The One Probe Forge 10.0.1 |
| `optional-libs/gregtechceu-modern-1.20.1-forge-1.1.3.b.jar` | GTCEu Modern Forge compile input 1.1.3.b |
| `local-deps/` | Mekanism 10.4.16.80, JEI 15.3.0.4, Curios 5.7.2+1.20.1, ModernUI Forge 3.10.1.4 (filenames in [build.gradle](../forge-1.20.1/build.gradle)) |

已有 Gradle 缓存的联动依赖可以复用；也可用 `-PforgeDependencyDir=<path>` 指定 `local-deps/` 的替代目录。联动依赖不是必装前置。

The build can reuse matching Gradle cache entries for the libraries in `local-deps/`, or load them from `-PforgeDependencyDir=<path>`. Integration libraries are not required runtime mods.

- 构建 / Build: `.\gradlew.bat build`（含 / includes `verifyAddonCoremodPayload`）。
- 产物 / Output: `build/libs/FluxNetworks-Ultimate-Addon-1.20.1-Forge-1.20.1-1.0.25-forge.jar`。
- 不要分发 / Do not distribute the `-intermediate.jar`.

## API documentation and game resources

Run `./gradlew javadoc` with the same JDK and local dependencies as the build.
The generated HTML starts at `build/docs/javadoc/index.html` in the selected
loader project. On Windows, use `gradlew.bat javadoc`.

Use the block registry namespace for loot table paths. Minecraft 1.21.1 uses
`data/<namespace>/loot_table/blocks/` and Minecraft 1.20.1 uses
`data/<namespace>/loot_tables/blocks/`. See the
[NeoForge loot table documentation](https://docs.neoforged.net/docs/1.21.1/resources/server/loottables/)
and the [Forge loot table provider documentation](https://docs.minecraftforge.net/en/1.20.1/datagen/server/loottables/).
