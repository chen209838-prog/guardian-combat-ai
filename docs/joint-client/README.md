# 双模组实机验收

在 Minecraft 1.21.1、NeoForge 21.1.265、Java 21 单人普通难度中，以开发客户端同时加载 thl2026 2c7ade8 的原生模块和 guardian-combat-ai 68722b9。本次通过源码联合构建，未另做发行版启动测试。

## 安装
将两个项目构建出的模组 JAR 放入对应实例的 mods 目录。给 Java 启动参数加上 `-Dtln.ci.nativeLab=true`，同实例不要安装 KubeJS，否则长夜原生逻辑不会启用。

## 观测
- [events.txt](events.txt) 为启动和游戏事件摘录。截图名数字为场景 tick。FieldCheck.java 仅用于一次性测试世界，会改变地形、时间和游戏模式，未打进 JAR。
- 铁傀儡初始 45/100，模组提高血量上限至 150 并按比例调整。只比较调整后的 tick 40 至 140，70.5 → 94.5，治疗计数 healUsed 有写入。未捕获独立的逐球命中日志。
- tick 150 以 NATURAL 原因生成四只骷髅和三只僵尸，出现 breach、assault 和 suppress，另四只职业为空。未验证自然刷新率。
- tick 176 骷髅打铁傀儡 2.0565，179 雪傀儡打骷髅 4，182 铁傀儡打骷髅 7.5。至 tick 360，观测到铁傀儡 PULL、SLAM、TAUNT、WAVE 和雪傀儡 FIELD、PRISON、SNIPER、VOLLEY 冷却记录。未逐项验证技能数值。
- NativeSquads.java 第 181 行的碰撞检查触发一次组队回滚，日志没有实体坐标，无法确定来自哪一组怪物。未确认小队完整生成。客户端请求 Mojang 公钥失败，单人世界可运行。多人、Boss、全部职业与长时间稳定性未测。

![第 220 tick 的同场交战](screenshots/field-220.png)

## 复现

并排放置 [thl2026](https://github.com/chen209838-prog/thl2026) 和 [guardian-combat-ai](https://github.com/chen209838-prog/guardian-combat-ai) 两个工作树。使用 JDK 21 和 Gradle 8.14.3，在任一仓库根目录运行下列命令。

```bash
bash docs/joint-client/run.sh runClient
```

脚本会在临时目录创建独立工程，打印目录位置。进入单人游戏，新建普通难度世界。**不要导入已有存档**，测试会自动搭平台、切换创造模式并生成生物。查看终端 FIELD 输出及临时工程的 run/screenshots。每轮重新运行脚本，职业随机分配，截图位置和数值可能变化。只编译时将 runClient 换成 classes guardianClasses。
