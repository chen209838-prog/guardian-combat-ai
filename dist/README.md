# 成品（dist）

本目录收录可直接分发的模组成品 jar。成品随源码一起纳入版本控制，便于下载使用。

| 文件 | 说明 | 大小 (字节) | SHA-256 |
|---|---|---|---|
| `guardian-combat-ai-neoforge-1.21.1-1.0.0-alpha.14.jar` | NeoForge 1.21.1 模组成品（铁傀儡 8 技能、雪傀儡 8 技能、雪球治疗、友伤保护、射程/几何、特效与粒子预算、跨傀儡协同、`/guardian` 调试命令；本版新增无粒子特效通道：发光描边 + HUD 预警、`BlockDisplay` 实心方块形状） | 92398 | `e95dbf28c330e80fa8e560d03fc372f7fcd328fcc5a204876c0b176d7a1194b8` |

## 使用

放入 Minecraft 1.21.1 的 `mods/` 目录，配套 NeoForge 21.1.172（21.1.x）。

## 重建

```bash
gradle --no-daemon build
```

产物位于 `build/libs/`。GitHub Actions 的 `build.yml` 工作流也会在每次推送时构建，并以 artifact `guardian-combat-ai-alpha14` 归档同一 jar。
