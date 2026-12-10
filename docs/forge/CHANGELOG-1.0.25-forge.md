# Flux Networks Ultimate Addon 1.0.25-forge

Minecraft 1.20.1 · Forge · 对比 1.0.24-forge

## CurseForge

### 中文

- 终极接入点和终极输入点的「传输上限」现在支持科学计数法（例如 `2.5e19`），支持原版界面和 ModernUI。输入 `∞`、`无上限` 或 `unlimited` 可开启绕过上限。
- 终极节点按大数限额计算传输预算，不再把超过 `Long.MAX_VALUE` 的设置截断成长整型。实际吞吐仍受目标接口与可接收量限制；普通通量节点不变。
- 精确限额按方块保存，并支持用通量配置器复制。切换绕过上限时会保留原来的数值限额。

### English

- The Transfer Limit field for Ultimate Flux Points and Plugs now accepts scientific notation (for example, `2.5e19`) in both the standard and ModernUI screens. Enter `∞` or `unlimited` to bypass the configured limit.
- Ultimate connectors use the configured large-number budget instead of clamping settings to `Long.MAX_VALUE`. Actual throughput still depends on the receiver's API and capacity. Standard Flux connectors are unchanged.
- The exact limit is saved with the block and can be copied with a Flux Configurator. Bypassing the limit preserves the previous finite value.

## MC百科

[h1=1.0.25-forge 更新日志]

[h1=终极节点限速]
- 终极接入点和终极输入点的「传输上限」支持科学计数法，例如 2.5e19。原版界面和 ModernUI 均可编辑，也可输入「无上限」开启绕过上限。
- 终极节点按大数限额计算预算，不再把设置截断为 Long.MAX_VALUE。实际吞吐仍受目标接口和可接收量限制。普通通量节点不变。
- 精确限额可存档、可通过通量配置器复制；开启绕过上限不会清除原限额。
