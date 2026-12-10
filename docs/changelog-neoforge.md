# NeoForge 1.21.1 — 历史更新 / Archived changelogs

## 1.0.24 更新日志 / Changelog

### 中文

- 修复终极接入点连接普通 long/int 能量设备时，终极能量存储器和终极输出点无法向接入点供能的问题。
- 补给量会扣除接入点已有的缓存，避免多个供能端重复补给。

### English

- Fixed Ultimate Flux Points reporting zero demand when connected to ordinary long/int energy devices, which prevented Ultimate Flux Storage and Ultimate Flux Plugs from feeding them.
- Network sources now account for energy already buffered in the point before refilling it.

## 1.0.23 更新日志 / Changelog

### 中文

- 为所有 33 个附属方块补齐镐类挖掘速度加成。终极能量存储器的硬度从 0 调整到 1，使镐类速度加成可实际生效。
- 补齐终极接入点、终极输出点和终极能量存储器的掉落表。正常挖掘掉落对应设备并保留设备配置和已存能量。
- 终极接入点可以通过龙之进化能量塔的 OP 接口向已激活的核心供电。管理员执行 `/fluxnetworks draconic_pylon_input true` 开启，使用 `false` 关闭，省略参数可查询。开关默认关闭，按存档保存。能量塔须处于输入模式。

### English

- Added pickaxe mining speed bonuses to all 33 addon blocks. Ultimate Flux Storage hardness is now 1 so pickaxes can speed up mining it.
- Restored drops for Ultimate Flux Points, Ultimate Flux Plugs, and Ultimate Flux Storage. Mining these blocks retains their device settings and stored energy.
- Ultimate Flux Points can feed an active Draconic Evolution Energy Core through an input-mode Energy Pylon's OP interface. Administrators can enable it with `/fluxnetworks draconic_pylon_input true`, disable it with `false`, or omit the argument to check the setting. It is off by default and saved per world.

## 1.0.22 更新日志 / Changelog

### 中文

- 修复与 More Flux Storage 1.21.1 NeoForge 的兼容问题：Flux Accessor 接入 AE 网络并连接 Flux Networks 时，不再错误弹出“服务器拒绝了你的请求”。
- 保留 Flux Networks 原版消息处理器的兼容方法布局，使 More Flux Storage 的代理设备可以正常参与打开界面、连接网络和修改设置。
- 本次为兼容性修复，不改变 BigNumber / BigInteger / long / int 能量能力优先级、缓存、存档和传能逻辑。

### English

- Fixed the More Flux Storage 1.21.1 NeoForge compatibility issue that caused a Flux Accessor connected to an AE network to show “The server rejected your request” when joining Flux Networks.
- Preserved the upstream Flux Networks message-handler layout required by More Flux Storage proxy devices for GUI opening, network connection, and settings updates.
- This is a compatibility-only fix; BigNumber / BigInteger / long / int capability priority, caching, persistence, and energy transfer behavior are unchanged.
## 1.0.21 更新日志 / Changelog

### 中文

- 修复终极能量存储器“状态/能级”主界面和悬浮提示仍显示 `12440743*2^19908 + ... [layer=...]` 原始大数表达式的问题。
- 普通悬浮状态下改用戴森球风格的 10 位有效数字十进制科学计数法；超大十进制指数继续使用递归科学计数法压缩，避免状态文本撑满界面。
- 按住 `Shift` 时仍可查看完整原始状态表达式，显示层修改不影响 BigNumber 内部精度、存档和传能逻辑。

### English

- Fixed the Ultimate Flux Storage state/energy-level line and tooltip still exposing the raw `12440743*2^19908 + ... [layer=...]` large-number expression.
- Normal state hover now uses the Dyson-style 10-significant-digit decimal scientific display; extremely large decimal exponents remain recursively compressed so the state text no longer fills the GUI.
- Holding `Shift` still reveals the full raw state expression. This is a display-only change and does not alter BigNumber precision, persistence, or energy transfer.
## 1.0.20 更新日志 / Changelog

### 中文

- 调整终极能量存储器悬浮提示：普通悬浮时只显示紧凑的最低能级等价能量，使用戴森球风格的 10 位有效数字表示。
- 只有按住 `Shift` 时才显示完整精度、完整指数和最低能级等价原始表达式，避免长指数文本遮挡整个界面。
- 指数、网络输入和网络输出的悬浮提示也改为普通状态显示紧凑值，按住 `Shift` 查看详细值。

### English

- Updated Ultimate Flux Storage tooltips so normal hover shows only the compact lowest-level equivalent energy using the Dyson-style 10-significant-digit display.
- Full-precision values, full exponents, and the raw lowest-level expression are now shown only while holding `Shift`, preventing long exponent text from covering the whole GUI.
- Exponent, network input, and network output tooltips also show compact values normally and detailed values while holding `Shift`.
## 1.0.19 更新日志 / Changelog

### 中文

- 终极能量存储器主界面改用戴森球同类的 10 位有效数字紧凑科学计数法；超大指数以递归科学计数法压缩显示，不再把完整长指数表达式挤在主界面。
- 网络输入/输出速率同步使用紧凑数值，并保留 `FE/t` 单位；完整精度仍可通过悬浮提示查看。
- 存储值、指数、能级和指数槽位的悬浮提示支持自动换行，保留精确值、精确指数和最低能级等价信息。
- 仅调整显示层，BigNumber 内部精度、缓存、存档、网络传能、吞没机制和能力优先级不变。

### English

- Updated the Ultimate Flux Storage main panel to use a Dyson-style compact scientific display with 10 significant digits; extremely large exponents are compressed recursively instead of overflowing the main panel with the full expression.
- Network input/output rates now use the same compact formatting while preserving the `FE/t` unit; full precision remains available in hover tooltips.
- Tooltips for stored energy, exponent, level, and exponent-slot usage now wrap long text and retain the exact value, exact exponent, and lowest-level equivalent.
- This release changes the display layer only; BigNumber precision, cache, persistence, network transfer, swallow behavior, and capability priority are unchanged.
## 1.0.11 → 1.0.21 完整更新日志 / Full Changelog Since 1.0.11

### 中文

- 修复普通 Mekanism 机器被 `Integer.MAX_VALUE` 截断的问题：优先使用 Mekanism 的 long 严格能量接口，同时保留普通 `IEnergyStorage` 的 int 兼容回退。
- 保留并修正大数缓存的小额输出吞没机制：远小于缓存数量级的输出可以正常供能，不会错误扣除大数缓存。
- 修复终极 Point/Plug 在同一 tick 内部网络转移与外部传能同时发生时的 UI 速率显示；节点现在显示真实外部输入或输出，不再把内部转移误报为 `0` 或 `Long.MAX_VALUE`。
- 修复外部机器在网络周期初始化前调用 Plug 接收接口时输入计数被清零的问题，并保持存档保存、网络统计和能量缓存不变。
- 分离普通 Flux Point 与 Ultimate Point/Plug 的通道：普通 Point 不参与 BigNumber 通道；Ultimate 设备才启用高精度传输。
- 修复 Mekanism 能量适配器过早初始化导致回退到 int 接口的问题；现在会在公共初始化和首次查询时确保 long 适配器已注册。
- Ultimate Point/Plug 的外部能力优先级统一为：`BigNumber → 已注册的 BigInteger → long → int`。
- 旧 BigInteger 能力由 NeoForge Block Capability 自动发现；BigInteger 只在外部能力边界临时转换，进入网络后立即转为 `BigNumber`，内部扣除、退款、统计和网络转移全部使用 `BigNumber`。
- 同一目标提供高精度能力时不会因为当前暂时满载而偷偷降级到 long/int，避免再次出现 `Integer.MAX_VALUE` 假输入或输出。
- 优化网络轮询：终极 Point 对 BigNumber/BigInteger/long 外部目标改为“预留后一次提交，失败自动退款”，移除同一 tick 的重复模拟调用。
- 缓存每个连接侧的能力分类与有效能力对象，并复用同一周期内的正向发送检查，减少 NeoForge capability provider 和 Mekmi 桥接层的重复查询。
- 缓存高精度目标的周期需求，用于普通 long 缓冲限制器，避免周期末再次模拟整组高精度目标；不改变 BigNumber 内部转移和退款逻辑。
- 本次优化针对日志中反复出现的 `Flux receiveEnergyL` 长接口轮询；日志中的 `Long.MAX_VALUE` 是 long 饱和投影/无限配置值，不等于 Java 崩溃。
- 补齐 1.20.1 Forge 分支已有但 1.21.1 NeoForge 附属缺失的配方：Personal Network Interface、Ultimate Flux Plug 和 Ultimate Flux Point。

### English

- Fixed regular Mekanism machines being capped at `Integer.MAX_VALUE`: Mekanism's long-based strict-energy interface is now preferred, with the normal `IEnergyStorage` int API kept as a compatibility fallback.
- Preserved and corrected the BigNumber small-output swallow rule: output far below the stored magnitude is delivered normally without incorrectly consuming the BigNumber cache.
- Fixed Ultimate Point/Plug flow displays when internal network transfers and external transfers happen in the same tick; nodes now report real external input/output instead of `0` or a false `Long.MAX_VALUE`.
- Fixed Plug input accounting being cleared when an external machine called the receive API before the network cycle initialized, without changing saved energy, network statistics, or buffer contents.
- Separated regular Flux Points from Ultimate Point/Plug channels: regular Points do not participate in the BigNumber channel; high-precision transfer is enabled only for Ultimate devices.
- Fixed the Mekanism adapter being initialized too early and causing a fallback to the int API; registration is now guaranteed during common setup and on the first lookup.
- Unified Ultimate Point/Plug external capability priority: `BigNumber → registered BigInteger → long → int`.
- Legacy BigInteger capabilities are discovered automatically from NeoForge Block Capabilities; BigInteger is used only at the external boundary and immediately converted into `BigNumber` inside the network. Internal extraction, refunds, statistics, and network transfers remain BigNumber-only.
- A target exposing a higher-precision capability is never silently downgraded to long/int merely because it is temporarily full, preventing another false `Integer.MAX_VALUE` transfer.
- Optimized network polling: Ultimate Points now reserve, commit once, and refund shortfalls for BigNumber/BigInteger/long targets instead of simulating the same external transfer again in the same tick.
- Cached per-side capability classification and resolved capability objects, and reused positive send checks within a cycle to reduce repeated NeoForge capability-provider and Mekmi bridge lookups.
- Cached high-precision demand for the ordinary long buffer limiter, avoiding a second full simulation of the same high-precision target set at cycle end without changing BigNumber internal transfers or refunds.
- This optimization targets the repeated `Flux receiveEnergyL` long-interface polling seen in the log; `Long.MAX_VALUE` there is a long saturation/unlimited configuration value, not a Java crash.
- Ported the three recipes present in the 1.20.1 Forge branch but missing from the 1.21.1 NeoForge addon: Personal Network Interface, Ultimate Flux Plug, and Ultimate Flux Point.

## 1.0.18 更新日志 / Changelog

### 中文

- 补齐 1.20.1 Forge 分支已有但 1.21.1 NeoForge 附属缺失的配方：Personal Network Interface、Ultimate Flux Plug 和 Ultimate Flux Point。
- 修复 Ultimate Point 在调用 BigNumber/BigInteger 前先使用饱和 `long` 周期计数预算的问题；大数网络请求和外部输出现在使用精确 `BigNumber` 周期计数。
- 绕过传输上限时，BigNumber 能量不再被 `Long.MAX_VALUE` 的 long 投影截断；关闭绕过时，用户设置的有限传输上限仍按精确值生效。
- 修复一个 `Long.MAX_VALUE` 发送后会把同一周期后续普通 long/int 目标全部跳过的问题；每个低精度目标按自己的 long 边界接收，有限节点上限仍共享并精确扣除。
- 大数输入/输出的精确计数与旧 GUI/statistics 使用的 long 饱和投影分离，保留退款、吞没机制、存档和 BigNumber → BigInteger → long → int 优先级。

### English

- Ported the three recipes present in the 1.20.1 Forge branch but missing from the 1.21.1 NeoForge addon: Personal Network Interface, Ultimate Flux Plug, and Ultimate Flux Point.
- Fixed Ultimate Points applying a saturated `long` cycle counter before invoking BigNumber/BigInteger; high-precision network requests and external output now use exact BigNumber cycle counters.
- In bypass mode, BigNumber energy is no longer truncated by the `Long.MAX_VALUE` long projection; when bypass is off, the user-configured finite transfer limit is still enforced exactly.
- Fixed one `Long.MAX_VALUE` send from consuming the shared primitive budget and skipping all following long/int targets in the same cycle; each low-precision target now receives independently at its own long boundary while finite connector limits remain shared exactly.
- Separated exact large-number input/output accounting from the saturated long projections used by legacy GUI/statistics, preserving refunds, the swallow rule, persistence, and BigNumber → BigInteger → long → int priority.

## 1.0.16 → 1.0.18 对比更新 / Comparison Changelog

### 中文

- `1.0.16`：确立 BigNumber → BigInteger → long → int 的能力优先级，并阻止高精度目标在同一 tick 偷降级。
- `1.0.17`：减少重复 capability 查询和周期末重复模拟，改为预留、提交、退款。
- `1.0.18`：进一步移除 BigNumber 路径上的 long 饱和周期预算，支持真正的大数请求/输出；同时修复 Long.MAX_VALUE 对后续普通目标的连带阻塞。

### English

- `1.0.16`: established BigNumber → BigInteger → long → int capability priority and prevented same-tick downgrade from a higher-precision endpoint.
- `1.0.17`: reduced repeated capability lookups and duplicate cycle-end simulations with reserve, commit, and refund routing.
- `1.0.18`: removed saturated long cycle budgeting from the BigNumber path so large-number requests/output can remain exact, and fixed Long.MAX_VALUE from blocking subsequent legacy targets.

## 1.0.17 更新日志 / Changelog

### 中文

- 优化终极 Point 的外部传能路径：不再在周期末先模拟再提交，而是先从 BigNumber 缓存预留，实际提交一次，未接收部分自动退款。
- 能力对象和正向发送检查按连接/周期复用，减少重复 capability 查询；BigNumber → BigInteger → long → int 的优先级保持不变。
- 使用周期开始时记录的高精度需求计算普通缓冲限制器，减少重复大数轮询；普通 Flux Point 仍不参与 BigNumber 通道。
- 保留小额输出吞没、存档、统计、UI 速率和 Mekanism long 接口行为。

### English

- Optimized Ultimate Point external delivery: cycle-end output now reserves from the BigNumber buffer, commits once, and automatically refunds any shortfall instead of simulating and committing twice.
- Reused per-connection capability objects and positive send checks to reduce repeated capability lookups; the BigNumber → BigInteger → long → int priority is unchanged.
- The ordinary buffer limiter now uses the high-precision demand snapshot captured at cycle start, reducing duplicate large-number polling; regular Flux Points still stay out of the BigNumber channel.
- Preserved the small-output swallow rule, save data, statistics, UI flow rates, and Mekanism long-interface behavior.

## 1.0.16 更新日志 / Changelog

### 中文

- 修正终极 Point/Plug 的外部接收能力选择顺序：`BigNumber` → 已注册的 `BigInteger` 能力 → long 能力 → NeoForge `IEnergyStorage` int 能力。
- BigInteger 能力通过 NeoForge 已注册的 Block Capability 自动识别并调用 `receiveEnergyBI(BigInteger, boolean)`，不再依赖或重新引入 Flux 的公共 `IBigIntegerEnergyStorage` 接口。
- 同一目标一旦提供更高精度能力，即使当前已满/暂时拒绝，也不会在同一 tick 偷降到 long/int，避免再次出现 `Integer.MAX_VALUE` 截断。
- 普通 Flux Point 仍然不会进入 BigNumber/BigInteger 通道，保持原有 long → int 行为。

### English

- Corrected Ultimate Point/Plug external capability priority: `BigNumber` → registered `BigInteger` capability → long capability → NeoForge `IEnergyStorage` int capability.
- BigInteger capabilities are detected from NeoForge's registered block capabilities and invoked through `receiveEnergyBI(BigInteger, boolean)`, without depending on or restoring Flux's public `IBigIntegerEnergyStorage` API.
- Once a target exposes a higher-precision capability, a full or temporarily rejecting target is not downgraded to long/int in the same tick, preventing another `Integer.MAX_VALUE` truncation.
- Regular Flux Points still stay out of the BigNumber/BigInteger channels and retain their long → int behavior.

## 1.0.15 更新日志 / Changelog

- 明确分离普通 Flux Point 与终极设备的能量通道：普通 Point 不参与 BigNumber，仅按 Flux long → Mekanism Strict Energy long → NeoForge `IEnergyStorage` int 选择接口。
- 修复 EnergyUtils 在模组列表尚未完成时过早初始化，导致 Mekanism long 接口未注册、旧节点回退到 `Integer.MAX_VALUE` 的问题；现在在公共初始化和首次查询时都会确保注册，且仍排在 int 接口之前。
- 终极 Point/Plug 继续按 BigNumber → long → int 工作；当前 Flux API 没有独立的 BigInteger 能力，BigInteger 仅作为内部精确表示，不新增兼容接口。
- Clearly separate regular Flux Points from Ultimate devices: regular Points do not enter the BigNumber channel and select Flux long → Mekanism Strict Energy long → NeoForge `IEnergyStorage` int.
- Fixed early EnergyUtils initialization dropping the Mekanism long adapter and making old nodes fall back to `Integer.MAX_VALUE`; registration is now guaranteed during common setup and on the first lookup, before the int adapter.
- Ultimate Points/Plugs still use BigNumber → long → int; the current Flux API has no separate BigInteger capability, so BigInteger remains an internal exact representation.

## 1.0.14 更新日志 / Changelog

- 修复原版与终极 Flux Plug 在外部机器先于网络周期调用接收接口时，节点 UI 输入速率被周期初始化清零的问题。
- 终极 Plug 的输入速率现在只统计相邻外部设备实际注入的 FE；网络内部 BigNumber 转移不再被误显示为 `Long.MAX_VALUE`。
- 保留每周期传输限额、缓存能量、网络统计和大数吞没机制，避免修复显示时改变实际能量行为。
- Fixed regular and Ultimate Flux Plugs losing their input rate when an external machine called the receive interface before the network cycle initialized.
- Ultimate Plug input rate now counts only FE actually injected by an adjacent external device; internal BigNumber transfers are no longer displayed as `Long.MAX_VALUE`.
- Preserved per-cycle transfer limits, stored energy, network statistics, and the BigNumber swallow rule so the display fix does not change energy behavior.

## 1.0.13 更新日志 / Changelog

- 修复终极 Flux 接入点在同一 tick 同时从网络收能并向机器输出时，输入/输出显示被抵消为 `0 FE/t` 的问题；现在接入点显示实际输出，接入端显示实际输入。
- 保持缓存能量、外部传输统计和大数小额输出吞没机制独立，不改变内部大数精度。
- Fixed Ultimate Flux connector flow displays being reduced to `0 FE/t` when network input and machine output happened in the same tick; points now show actual output and plugs show actual input.
- Kept buffer energy, external transfer statistics, and the BigNumber small-output swallow rule independent; internal BigNumber precision is unchanged.

## 1.0.12 更新日志 / Changelog

- 修复普通 Mekanism 机器通过严格能量接口接收时被 `Integer.MAX_VALUE`（2,147,483,647 FE）截断的问题；现在使用 Mekanism 的 long 接口，并继续遵守设备传输上限。
- 保持大数缓存的小额输出吞没规则：当输出远小于缓存数量级时，实际供能但不扣除大数缓存。
- 修复普通 FE 接口与大数能量设计之间的适配路径，不改变 `IEnergyStorage` 原本的 int API 显示契约。
- Fixed regular Mekanism targets being capped at `Integer.MAX_VALUE` (2,147,483,647 FE) by routing them through Mekanism's long-based strict-energy API while honoring the configured transfer limit.
- Preserved the BigNumber small-output swallow rule: output far below the stored magnitude is delivered without consuming the BigNumber cache.
- Kept the legacy `IEnergyStorage` int API contract unchanged while correcting the Flux transfer adapter path.

## 1.0.11 更新日志 / Changelog

- 终极能量存储器 UI 与悬浮框改用有限有效数字显示，内部能量精度不变。
- 无线充能改为网络级功能：玩家接入网络并启用无线充能后，无需放置网络控制器也能工作。
- 无控制器时从普通/终极 Flux Plug 与 Storage 的网络缓存取能，并保留小额输出吞没机制；预扣能量不足时自动退回。
- 修复控制器存在时普通 Flux Plug 无法为控制器缓存供能的问题。
- Shortened the significant-digit display in the Ultimate Flux Storage GUI and tooltips without changing internal precision.
- Wireless charging is now network-level: connected players with wireless charging enabled no longer need a placed Flux Controller.
- Controller-free charging draws from regular/Ultimate Flux Plug and Storage buffers, preserves swallowed-small-value behavior, and refunds unused reservations.
- Fixed regular Flux Plugs not supplying the controller buffer when a controller is present.

## 1.0.10 更新日志 / Changelog

- 修复无线充能界面的“背包”区域无法点击、无法保存的问题。
- 无线充能现在会实际扫描普通背包 27 格（不重复扫描快捷栏），并为其中的可充能物品提供能量。
- Fixed the wireless-charging inventory area being non-clickable and not savable.
- Wireless charging now processes the 27 main-inventory slots without duplicating the hotbar scan.
