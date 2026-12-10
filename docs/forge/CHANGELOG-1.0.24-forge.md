# Flux Networks Ultimate Addon 1.0.24-forge

Minecraft 1.20.1 · Forge · 相比 1.0.23-forge

## CurseForge

### 中文

- 同步龙之进化能量塔的可选供电支持。启用后，终极接入点可通过能量塔的 OP 接口为已激活的能量核心供电。能量塔需处于输入模式，普通接入点不变。
- 管理员可用 `/fluxnetworks draconic_pylon_input` 查询状态，添加 `true` 开启或 `false` 关闭。三种操作均有明确反馈，开启和关闭均返回成功。开关默认关闭，按存档保存。
- Forge 版使用长整型 OP 接口分批传输，在接入点限速与能量塔容量允许时，每侧每轮最多调用 64 次，合计可超过单次 `Long.MAX_VALUE`。

### English

- Backported optional Draconic Evolution Energy Pylon support. When enabled, Ultimate Flux Points can feed an active Energy Core through an input-mode pylon using its OP interface. Standard Flux Points are unchanged.
- Operators can check the setting with `/fluxnetworks draconic_pylon_input`, enable it with `true`, or disable it with `false`. All three operations report their result, and both toggles return success. The setting is off by default and saved per world.
- The Forge port uses batched calls to the long-based OP interface. Each side can make up to 64 calls per cycle and transfer more than `Long.MAX_VALUE` in total when the configured limit and pylon capacity allow.

## MC百科

[h1=1.20.1 Forge 1.0.24 更新日志]

[h1=龙之进化能量塔兼容]
- 开启兼容后，终极接入点可通过处于输入模式的能量塔为已激活的能量核心供电，普通接入点不变。
- 在接入点限速与能量塔容量允许时，每侧每轮最多执行 64 次长整型 OP 传输，合计可超过单次 Long.MAX_VALUE。

[h1=指令反馈]
- 输入 /fluxnetworks draconic_pylon_input 查询，末尾加 true 开启、加 false 关闭。查询、开启和关闭均有明确提示，开启和关闭均返回成功。
- 默认关闭，设置按存档保存。
