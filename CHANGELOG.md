# 更新日志

## [Unreleased] - 2026-12-21

### 无障碍隐藏

- `getInstalledAccessibilityServiceList` 每次返回**新的空 `ParceledListSlice`**，不再复用同一个 slice，修复 AIDL 报错：
  - `Can't Parcel a ParceledListSlice more than once`
- `getEnabledAccessibilityServiceList` 返回空列表。
- `addClient` 对命中隐藏目标返回 `0`，应用侧 `AccessibilityManager` 保持“未启用”状态。
- `removeClient` 对命中隐藏目标返回 `true`，与 HMA-OSS 的行为保持一致。
- Settings 隐藏四个键：
  - `accessibility_enabled` → `"0"`
  - `enabled_accessibility_services` → `null`
  - `accessibility_shortcut_target_service` → `null`
  - `touch_exploration_enabled` → `"0"`
- `ContentProvider.Transport#call` 使用 `AttributionSource` 解析调用方包名，避免 `afterCall` 阶段 Binder calling UID 不再可靠的问题。
- **移除 `ContentProvider.Transport#query` 的安装路径**：该 hook 在 Android 16 上与 HMA-OSS 的查询 hook 叠加时会导致春秋误报 `隐藏应用列表生效(3)`。当前只保留 AccessibilityManagerService 和 `Transport#call` 两条路径。
- 保留原有开关、自动填充、白名单和模块 WebUI 行为。

### 验证

- 关闭 HMA-OSS 无障碍预设、由 DNT 隐藏春秋、未执行 HMA 同步时：
  - 仍可能出现 `隐藏应用列表生效(2)`（开机未同步导致）
  - 不再出现 `隐藏应用列表生效(3)`
- 运行日志确认 DNT 已安装：
  - `addClient`
  - `getEnabledAccessibilityServiceList`
  - `getInstalledAccessibilityServiceList`
  - `ContentProvider.Transport#call`
  - 不再安装 `ContentProvider.Transport#query`

### 文档

- README 的无障碍隐藏说明已同步更新，移除 query hook 描述。

## [v2.0.0] - 2026-11-26

- Zygisk-only 重写，去掉 LSPosed/APK 依赖。
- system_server 无障碍隐藏：
  - `addClient`
  - `getEnabledAccessibilityServiceList`
  - `getInstalledAccessibilityServiceList`
  - Settings secure 两项基础隐藏
- 明确不处理 USB/ADB 隐藏。
- 模块内置 WebUI，通过 KernelSU/APatch root 读写 `Settings.Global`。
- 增加自动填充基线与新安装应用选择逻辑。
