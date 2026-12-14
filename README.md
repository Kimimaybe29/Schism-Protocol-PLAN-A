# Schism Protocol · 裂解协议 / PLAN A

> 切走一个正在跳跃的角色，能让它自己落地吗？

这是 Minecraft Java **26.3** 的 Fabric 客户端实验。在未向局域网开放的单人测试世界里，主客户端和本地访客各有一个真正的 `Minecraft` 对象。它们运行在同一 JVM、同一个类加载器和同一条游戏线程中，共用一个窗口。访客叫 `SchismGuest`，通过游戏内置服务器的内存连接加入，不需要第二个账号，也不会把世界开放给网络。

**这是本地双角色原型，不是多账号登录器。** 不支持连接外部服务器、跨维度画面接管或为任意第三方 Mod 隔离静态变量。

## 用起来

1. 新建一个干净的 Minecraft 26.3 测试实例，安装 Java 25、Fabric Loader 0.20.1 和 Fabric API 0.166.2+26.3。将 `build/libs/schism-plan-a-0.1.0+26.3.jar` 放进这个实例的 `mods`。不要同时装 Native、Tandem、其他 PLAN 或整合包。
2. 新建一个临时单人世界，保持未向局域网开放。**不要用重要存档**：访客是正常加入的玩家，会写入玩家数据，也可能改变世界。
3. 在游戏内按 **F8** 加入访客。等到提示连接完成，再按 **F9** 切换移动和视角。两人必须在同一维度、彼此可见范围内。切换时会释放已按住的键，松开后重新按下即可。
4. 操作访客跳起来，在空中再按 **F9**，从主角色视角观察它落地。按 **F8** 断开访客。主角色离开世界时也会停止访客。

当前只转移走动、跳跃和视角。镜头跟随主世界里收到的访客实体，可能有插值延迟。HUD、背包和音频仍属于主客户端。访客控制期间会拦住主角色的常规交互按键，不支持访客使用物品、打开容器或挖方块。访客超出主世界的追踪范围会自动交还控制；主角色更换世界、重生或开放局域网时，本轮访客连接会结束。

## 在 Windows 复现

在仓库根目录用 PowerShell 运行，使用 JDK 25。首次构建需下载 Gradle、Fabric 与游戏资源。

```powershell
.\gradlew.bat build
.\gradlew.bat runClient -Psmoke
```

第二条会打开开发客户端，在独立的 `run-smoke/` 下新建一个随机命名的平坦测试世界，自动完成验证并退出。不会加载以前的存档。测试世界留在本地，日志在 `run-smoke/logs/latest.log`。不带 `-Psmoke` 的 `runClient` 用 `run/` 手动运行。普通玩家安装的 JAR 不会启动自动测试。

### 验证什么

- 验证两个对象确实不同，类加载器和窗口相同，作用域出栈后单例查询恢复原对象。
- 验证内置服务器同时有两个玩家，双方的网络连接、玩家、游戏模式和客户端世界不是同一个引用。
- 确认切换镜头、转向及跳跃不带动主玩家，空中切回后继续读取服务端高度，等到服务端和访客客户端都判定已着地。
- 单独断开访客，确认主客户端仍然在线，镜头已恢复。Gradle 检查本轮游戏日志中的 `[PLAN A] Physics OK` 和 `[PLAN A] PASS`，提前关窗不算通过。

### 实测记录

2026-12-14 在 Windows、JDK 25、Minecraft 26.3 的 Fabric 开发客户端中执行了 `build runClient -Psmoke`，退出码 0。主机与访客同时进入同一个内置服务器。访客从 Y=4.00 跳起，服务端读到 Y=4.42 时切回主机，随后采样最高 Y=5.25、落地 Y=4.00。访客单独离开后，主机仍在线且镜头恢复。

这是开发环境的真实游戏运行结果。跳跃键、转向和控制切换由测试代码触发，不等于已手工实测实体键盘、鼠标或完整整合包。没有测帧率或内存。

## 从哪里读代码

| 文件 | 做什么 |
| --- | --- |
| [SecondaryConstructor.java](src/main/java/dev/schism/plana/SecondaryConstructor.java) | 通过 Mixin 插件添加一个构造器；正常调用父类构造器，创建独立任务队列，不再初始化 SDL 窗口和 GPU。 |
| [WorkerResources.java](src/main/java/dev/schism/plana/WorkerResources.java) | 创建访客的包处理器、GUI、区块渲染与提取对象；窗口、资源管理器、选项和部分服务共用。 |
| [Scope.java](src/main/java/dev/schism/plana/Scope.java) | 仅在当前游戏线程处理访客工作时，让 `Minecraft.getInstance()` 指向访客；结束后恢复。 |
| [LocalPeer.java](src/main/java/dev/schism/plana/LocalPeer.java) | 让访客登录、处理数据包、更新实体和发送移动状态。切换时不会交换两个客户端的玩家或世界字段。 |
| [PlanA.java](src/main/java/dev/schism/plana/PlanA.java) | Fabric 入口、快捷键和生命周期。 |
| [Smoke.java](src/main/java/dev/schism/plana/Smoke.java) | 可重复执行的内置服集成测试。 |

依赖 26.3 的字段和构造器，升级游戏版本前必须重新验证。这里没有为访客启动完整的第二条渲染循环，后台逻辑也不是另一个进程。共享类的其他静态字段、异步任务以及第三方 Mod 的缓存仍可能相互影响。目前未验证 Baritone、Xaero、动态光源或 XPlus 兼容性。

参考 [Tandem](https://github.com/releaseofliability/tandem) 的渲染状态和后台更新方案，见 [MIT 声明](src/main/resources/Tandem-MIT.txt)。仓库不包含 Minecraft 游戏文件或账号资料。
