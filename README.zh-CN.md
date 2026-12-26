# Rick Technology Next

[English](README.md) · [下载](../../releases) · [配套主附属](https://github.com/hato521/rick-technology-next-addon)

## 1.0.4beta12 源码 · 12 月 25 日修订

本体可单装，也可搭配[主附属 1.5.4beta17](https://github.com/hato521/rick-technology-next-addon/tree/main)。BTC 0.0.2beta8 可选。客户端和服务端使用同一修订。可直接安装的 JAR 见[已发布版本](../../releases)。

- **将已有坐标点改为现在地。** 编辑坐标点时点「定位到现在地」，填入脚下位置和实际维度。是否立即保存由齿轮里的「自动保存坐标」决定。
- **看清传送门是否受干扰。** 新开的门因亚以太干扰关闭时，枪屏和动作栏会给出提示。

[历次更新](瑞克科技—本体更新日志.txt)

![实机捕获的完整绿门](cover.png)

这是ハト维护的非官方、非商业分叉，原作 [Rick Technology](https://github.com/zzydd/Rick-Technology-Mod) 由 zzydd 创作，灵感来自《瑞克与莫蒂》。

- 客户端绘制三色传送门，带动态变化的涡纹、配色和画质选项。
- 潜行触门，可先探头看出口再决定是否穿越。被收拢的门面夹住时，按设置可能受伤或死亡。
- 新版枪面板提供路径点、历史、随机坐标范围和可选长按关门。
- 改进枪身模型和枪屏，并为发射、展开、穿越和收门增加特效。
- 支持单人与独立 Forge 专用服，服务端负责目的地准备、通行及权限。
- [配套主附属](https://github.com/hato521/rick-technology-next-addon) 增加实体传送、紧急逃生、升级模块和瑞城等玩法。

适用于 Minecraft Java 1.20.1、Forge 47.4.x、Java 17。客户端与专用服使用同一套分叉本体 1.0.4beta12 的同一修订。主附属可选装。模组 ID 沿用存档兼容值，每个实例只放一份 Rick Technology 本体。

[许可证 1.1](LICENSE)

## 兼容性实测

- **小米 MIX 2S**　本体 1.0.3 和 1.0.4beta1 均在这台手机上运行过。Windows 11 和 ARM64 Java 原生运行，无需模拟器，也未修改本体 JAR。本地单人世界中，三色动态传送门均正常显示。后续同时加载本体、主附属和 BTC 时，高画质传送门也能正常渲染。
- **Distant Horizons（DH）**　本体适配了 DH 3.3.0 和 3.4.0。探头查看远端出口和拍摄路径点快照时，画面只显示实际加载的区块，主视角保留 DH 远景。
- **旅行者背包与大堆叠**　独立专服实测 Traveler’s Backpack 9.1.56 与 BiggerStacks 1.0.0。玩家从平行宇宙返程时，[主附属](https://github.com/hato521/rick-technology-next-addon)能保留背包内大堆叠物品的原有数量，只对新增部分计算衰变。

## 从源码构建

[源码目录](src/main) 对应本体 1.0.4beta12。

使用 JDK 17 和 Python 3.10 以上版本。本体与[主附属](https://github.com/hato521/rick-technology-next-addon)共用 Forge 工具链。

1. 将主附属仓库放在 `toolchain/addon/rick-technology-next-addon`，将 Forge 47.4.0 专服安装在 `toolchain/forge-server`，供本体读取打过补丁的依赖。
2. 在主附属源码目录运行 `python -X utf8 build.py --prepare-toolchain`，准备构建依赖和映射。
3. 在本体仓库运行以下命令，将路径换成已准备好的主附属目录。输出为 `dist/rick_technology-1.20.1-1.0.4beta12.jar`。

```sh
python -X utf8 build.py --addon /path/to/toolchain/addon/rick-technology-next-addon
```

## Bug 反馈

请通过[邮件联系 yufeif765@gmail.com](mailto:yufeif765@gmail.com)，或在国内版[哔哩哔哩发送私信](https://bili2233.cn/B6XkjNz)。

请附以下任一组材料：

1. **复现视频、详细文字说明和模组列表**。模组列表请带上版本，整合包也可附名称和版本。
2. **完整启动日志和文字说明**。请附同一次运行的完整日志（通常是 `logs/latest.log`），覆盖启动到问题发生。若生成了崩溃报告，也请一并附上。联机问题可同时附客户端和服务端日志。

文字说明请写上复现步骤、预期与实际结果、出现频率，以及 Minecraft、Forge 或 NeoForge、本体和附属的版本。请注明问题发生在单人、局域网联机还是独立专服。发送前可遮盖日志中的令牌和私人服务器地址，并保留报错与堆栈。
