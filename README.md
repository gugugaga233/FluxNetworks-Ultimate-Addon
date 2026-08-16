# Flux Networks Ultimate Addon

该工程把已经验收的 Flux Networks 魔改版封装为官方 Flux Networks 8.0.0 的附属模组。

## 安装

只把以下两个 JAR 放入同一个 `mods` 文件夹：

1. `FluxNetworks-1.21.1-8.0.0.jar`
2. `FluxNetworks-Ultimate-Addon-1.21.1-1.0.0.jar`

不要同时安装 `patch-source/FluxNetworks-1.21.1-8.0.1-modded.jar`。它只是构建附属时使用的已验收输入，不是交付模组。

附属严格校验官方 JAR。只有下面这个原版文件会被接受：

```text
SHA-256 29E511B2D76F85BD247AA213A92BB059ECC037FCC3FED82BAFFCFF97B638D3A6
```

## 构建

```powershell
.\gradlew.bat clean build
```

成品输出到：

```text
build/libs/FluxNetworks-Ultimate-Addon-1.21.1-1.0.0.jar
```

构建会校验官方 JAR、魔改源 JAR、55 个替换类、59 个新增类和 140 个新增或修改资源。附属通过 NeoForge 的早期模组读取服务，把内嵌 overlay 与官方 JAR 合并成单个 `fluxnetworks` 模块，因此不会产生 `sonar.fluxnetworks.*` split-package 冲突。
