此为实验性的溜溜梅许愿项目，不建议用于生产环境

# 裂解协议 · Schism Protocol / PLAN A

PLAN A 在 **同一个 JVM、同一个类加载器、一个窗口**里运行两个 Minecraft 客户端对象。它们各有自己的玩家、客户端世界、数据包处理器及网络连接。在没有对局域网开放的单人测试世界里，第二个离线玩家 `SchismGuest` 通过内存连接加入同一个内置服务器。不需要第二个账号，也不打开网络监听端口。

**这是本地同维度实验，不是多账号登录器。** 请用新建的测试世界。访客会以真实玩家身份改变世界、留下玩家数据，不要拿重要存档试。

## 安装与操作

在干净的 Minecraft Java 26.3 测试配置中安装 Java 25、Fabric Loader 0.20.1、Fabric API 0.166.2+26.3，并把 `build/libs/schism-plan-a-0.3.0+26.3.jar` 放进 `mods`。不与 Tandem、Native 或其他 PLAN 同时安装。新建普通单人世界，不打开局域网。

| 键位 | 用途 |
| --- | --- |
| **Ctrl+F6** | 本地玩家管理：加入或断开 SchismGuest |
| **Z** | 两个在线玩家间切换 |
| **F6** | 打开玩家选择器：点按钮或按 1/2；再次按 F6 选另一个玩家 |
| **F3+F6** | 按住 F3、按 F6，松开 F3 完成切换 |
| **WASD、空格、鼠标** | 操控当前玩家的移动、跳跃和视角；对着方块长按攻击破坏方块 |
| **1–9、滚轮、E** | 当前玩家的快捷栏槽位和原版生存物品栏 |

切换后，镜头跟随本地显示世界里同步过来的访客实体，实际控制和快捷栏、生命值、物品栏则使用访客自己的客户端状态。访客不在同一维度或不在主玩家的追踪范围内时，不能接管。失去镜头追踪时会回到主玩家，主玩家重生、切换世界或开放局域网时会结束访客连接。

目前没有验证跨维度画面、容器方块交互、右键放置、实体攻击、完整物品动作、第一人称手部动画或全套音频隔离，也没有验证任何大型整合包兼容性。两个对象共享一个渲染设备、限制在一条游戏线程，第三方 Mod 的全局状态并没有自动隔离。

## 可复现验证

在 Windows PowerShell 进入仓库根目录，使用 JDK 25。首次运行需要下载 Gradle、Fabric 和原版游戏资源。已缓存时可加 `--offline`。

```powershell
.\gradlew.bat build
.\gradlew.bat runClient -Psmoke
```

第二条启动可见的真实 Fabric 客户端，在专用的 `run-smoke/` 新建独立测试存档：普通自然地形种子 `20261214`，生存模式。脚本经过实际键盘处理路径连接两名离线玩家并交替切换。每个阶段检查摄像机、血量不同的原版 HUD、不同道具与指定槽位、真正的原版背包归属，然后走动、跳跃。破坏的是自然生成的方块，通过生存模式客户端游戏规则发送操作，服务器事件独立确认方块确实被破坏，以及是谁破坏的。不用设置方块或传送替代游戏行为。

测试只有在同一个自然世界两人同时在线超过 120 秒并完成规定的切换、UI 和方块破坏检查、最后只断开访客不影响主玩家后才算通过。查看 `run-smoke/logs/latest.log` 里的 `SOAK OK` 和 `PASS`。首次加载另计。测试行为是代码对真实游戏输入链的自动验收，不等于人工验收了每一个键盘或鼠标动作。普通发行 JAR 不会启动自动验收。

### 本轮实测（Windows，2026-12-14）

实际游戏判定通过：自然世界里两人同时在线 **126.70 秒**，切换 **17 次**，服务器推进 **2,535 tick**，两名客户端各推进 **2,534 tick**。每人 **9 次**验证 HUD 和 **9 次**验证原版背包；两人各破坏一个自然生成的雪方块，服务器分别确认执行者。主、客每轮最大横向位移分别为 **1.46** 和 **1.51 格**，包括跳跃和高低地形的观测垂直范围分别为 **1.25** 与 **3.25 格**。单独断开访客后主玩家仍在线。运行中有一次访客脚下方块补发提示，没有发生游戏崩溃。

## 指定本机服务器：5 分钟复测

0.3.0 新增显式启用的单端点实验：主玩家 `SchismA1` 和访客 `SchismA2` 各自通过普通离线登录连接 **`127.0.0.1:25565`**，不使用内置服替代。访客仍是同一 JVM 和同一个类加载器中的第二个 Minecraft 对象。两条游戏连接互相独立，客户端只打开一个窗口。此模式不访问其他游戏服、不跟随转服、不下载服端资源包，也不使用真实账号或凭据。只对有权限测试的本机服务器运行。

```powershell
.\gradlew.bat build
.\gradlew.bat runClient -Ploopback
```

脚本使用 `run-loopback/` 隔离配置，不修改服务端配置、白名单、权限或游戏模式，不使用命令、传送或直接改方块。测试计划：两者连续在 Overworld 在线至少 300 秒，用 Z/F6 反复交替切换并核对摄像机、原版 HUD 和真实背包；每人经过持续长按前进/后退的各自输入阶段，观察对端收到的玩家坐标与跨区块。只有在周围无其他测试角色以外的玩家、没有发现建筑迹象且目标地表符合安全条件时，才尝试各破坏一个自然方块；用另一条客户端连接收到的方块更新去验证破坏。客户端不能从这条更新独立证明服务器的破坏者记录或生成器配置。

**复测结果：真实本机服的在线、控制切换、GUI 和长按移动通过；本轮未验证挖方块。** 最早一次被服务器白名单拒绝；管理员解除限制后，第一轮两名玩家共在线约 304 秒、切换 15 次，但路径受陡峭地形阻挡，未达到移动要求。改用实际碰撞形状做安全路径判断后，第二轮通过：

| 指标 | SchismA1 | SchismA2 |
| --- | ---: | ---: |
| 连续同服／切换 | 304.41 秒／15 次 | 304.41 秒／15 次 |
| 客户端 tick | 6,088 | 6,088 |
| HUD／原版背包归属检查 | 8／8 | 8／8 |
| 最长连续前进／后退按键 | 13.43／13.47 秒 | 13.44／13.46 秒 |
| 对端观测累计横向路程／离起点最远 | 286.97／27.88 格 | 306.74／27.43 格 |
| 到访区块 | 11 | 11 |

双方均观察到上升运动，移除访客后主客户端仍在线且恢复主玩家镜头。整个第二轮没有崩溃，Gradle 退出码为 0。没有收到方块变为空气的独立服务端同步包，因此不能把破坏方块算作本机服已验证（上文内置服两分钟结果是另外一项实验）。没有修改服务端或改用其他世界。运行报告见 `run-loopback/logs/latest.log`；要点在忽略目录 `build/loopback-unlisted-run2.log`。

## 代码入口

- [PlanA.java](src/main/java/dev/schism/plana/PlanA.java)：控制权、游戏内快捷键和界面绑定。
- [LocalPeer.java](src/main/java/dev/schism/plana/LocalPeer.java)：第二个客户端、内存登录、独立游戏更新、移动与破坏方块。
- [SecondaryConstructor.java](src/main/java/dev/schism/plana/SecondaryConstructor.java)：在标准 Minecraft 类中加入单独构造器，创建真实对象，不启动第二个窗口。目标仅为 26.3。
- [Smoke.java](src/main/java/dev/schism/plana/Smoke.java)：自然世界双玩家自动验收。

渲染状态和后台更新方案参考 [Tandem](https://github.com/releaseofliability/tandem)，原作者 [MIT 声明](src/main/resources/Tandem-MIT.txt) 已保留。仓库不包含游戏文件、存档或账号资料。

## 实机日志摘录（2026-12-14）

Minecraft 26.3 / Fabric，Windows，默认 Overworld，种子 `20261214`。以下摘自本地 `build/soak-tested-game.log` 和 `build/soak-tested-gradle.log`；测试玩家 UUID 已替换为角色名，日志仅保留验收字段。

```text
04:24:20 [PLAN A] BLOCK server confirmed air, actor=host pos=(8,72,43) material=minecraft:snow
04:24:27 [PLAN A] BLOCK server confirmed air, actor=guest pos=(-6,67,35) material=minecraft:snow
04:26:24 [PLAN A] SOAK OK: seconds=126.6975275 switches=17 serverTicks=2535 hostTicks=2534 guestTicks=2534 hudChecks=9/9 inventoryChecks=9/9 two block actors verified
04:26:25 [PLAN A] PASS: host still online after guest left, camera restored
BUILD SUCCESSFUL in 2m 42s
```

期间出现一次访客的 `standing on air` 方块补发提示，未导致断线或游戏崩溃。
