# 叠幕 · Android 开发技能索引

以下技能位于 `~/.codex/skills/<名称>/SKILL.md`，按任务选用。

- **UI 以 `coui-app` 为准**：先查其 `references/` 中的组件、Scaffold、Overlay、模糊材质及字体说明。不要混用 Material 3 默认视觉样式。
- **API 核实**：Compose 或库 API 不确定时，先用 Context7 MCP（或 `context7-cli`）查文档，或通过 `kotlin-lib`、本地依赖源码核对项目所用版本的签名。外部查询只传公开库名和技术问题。
- **Android 官方**：`navigation-3`、`navigation-event`、`edge-to-edge`、`media3-cast-integration`、`jetpack-compose-performance`、`testing-setup`。
- **Chris Banes**：`compose-state-and-effects`、`compose-component-design`、`compose-animations`、`compose-performance`、`kotlin-concurrency-and-flow`、`kotlin-api-design`。
- **Superpowers**：`brainstorming`、`writing-plans`、`test-driven-development`、`systematic-debugging`、`verification-before-completion`、`requesting-code-review`。同名插件和本地技能择一使用。
- **设备调试**：`mobile-automation`。先确认 `adb devices` 有已授权目标，再执行设备操作；区分静态检查与实机验证。

独立任务有益时主动并行，最多 16 个子代理，服从当前运行时限制，避免同时修改同一文件。
