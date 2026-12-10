# Flux Networks Ultimate Addon Forge 1.0.23

Minecraft 1.20.1 · Forge

## CurseForge

### 中文

- 修复与 Clean Swing 同时安装时，左键方块事件可能因 `receiveCanceled` 注解解析异常而崩溃的问题。
- 改用 Forge 类型化事件监听 API 接收已取消事件，保留 Flux 配方在相关左键事件被其他模组取消后的处理逻辑。

### English

- Fixed a possible crash in the left-click-block event when Clean Swing is installed, caused by `receiveCanceled` annotation parsing.
- Switched to Forge's typed event-listener API while continuing to receive canceled events, preserving Flux recipe handling when another mod cancels the event.

## MC百科

[h1=1.20.1 Forge 1.0.23 更新日志]

[h1=兼容性修复]
- 修复与 Clean Swing 同时安装时，左键方块事件可能因 `receiveCanceled` 注解解析异常而崩溃的问题。
- 改用 Forge 类型化事件监听 API 接收已取消事件，保留 Flux 配方对相关左键方块事件的处理。
