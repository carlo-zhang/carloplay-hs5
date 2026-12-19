# CarloPlay HS5

红旗 HS5 安卓车机 CarPlay 项目，针对 Qisi 车机服务及 Android 9 适配。

## v0.2.3 车机测试

- 「音频通道」中的「导航播报时压低音乐」默认开启。导航音道有声时，CarPlay 音乐在 120 毫秒内降至原来的 30%，可改为 10%、50% 或 70%。播报间隔短于 450 毫秒时保持低音量，结束后用 400 毫秒恢复。开关和比例即时生效。
- 音乐、导航仍使用各自的输出设置。导航音道上的其他提示也可能触发降音。若车机已自动压低音乐，可关闭此项。停车测试时可在音频报告里查看 navMusicPercent 和 navigation duck。
- 方控电话键短按接听。CarPlay 电话音频已开启且系统未响铃时，短按与长按都发送挂断指令，避免切换通话保持。长按始终发送挂断指令。按键记录中 selector=1 表示接听键，selector=3 表示挂断。
- 连接时检查 Opus 编解码能力，双向语音不满足条件时声明单声道 PCM。通话优先内置麦克风，创建或读取失败时最多重试一次标准麦克风输入。
- 音乐使用设定的固定缓冲，导航播放和电话上行分别协商格式。挂断时按手机指定的音频类型或连接编号关闭对应音频流。耳机键仅在系统响铃或 CarPlay 通话音频活跃时作为电话键使用。
- 停车后接听一次来电，双方各说话至少 5 秒，挂断后检查音乐恢复。可在诊断页选择「通话专项及前后各50行」导出报告。重点查看 telephony setup、routedDeviceType、allSilent、udpSent 和按键记录。全零帧不等同于麦克风故障，发包计数也不能证明手机已收到声音。
- 音乐断音时导出「音频相关及前后各50行」，首页显示最新日志中的收包、写入和播放进度。先测试刚连接时的音乐和导航，再对比挂断后的状态。实际效果需车机测试。

## 当前功能

- 车机热点、Wi-Fi Direct 和 USB CarPlay 连接。
- 独立的媒体、导航和电话音道设置。
- 红旗方向盘上一曲、下一曲、接听／结束、长按挂断和语音按键。
- HS5 仪表地图、HUD 导航及可选音乐信息和氛围灯联动。
- 本地诊断日志筛选、错误前后各 50 行和分页查看。
- 电脑 ADB 连接引导及车机调试服务检测。

导航、通话、方向盘与仪表行为依赖车机固件。代码包含前期修正，通话双方无声、偶发断音及接听键的最终效果仍待实车确认。导航未保存设置时在识别到的红旗车机优先尝试 14，电话默认 0。可在音频路由设置分别调整。

## 项目结构

- mobile/ — HS5 车机 APK 入口。
- common/ — 设置界面、连接流程、诊断、方向盘与仪表适配。
- shared/ — CarPlay 协议、音视频、网络、ADB 和原生库。
- tools/docker-build-android.sh — 本地车机测试包构建。
- docs/HONGQI-HS5-TEST.md — HS5 测试记录。

构建入口仅包含这三个模块。共享代码仍保留 HS5 功能依赖的上游兼容实现，设置界面固定使用红旗配置。

## 构建

需要 JDK 25、Android SDK 36、Build Tools 36.0.0 和 NDK 28.2.13676358。

    git clone https://github.com/carlo-zhang/carloplay-hs5.git
    cd carloplay-hs5
    ./gradlew :mobile:assembleDebug

普通源码构建用于检查界面和安装兼容性。可连接 iPhone 的独立车机包需在本机提供认证素材及安装签名，具体见 [构建说明](docs/BUILD.md)。

Android 包名沿用 com.shihab.diplay，以便用同一签名覆盖车机原安装、继承设置。车机测试包安装后显示 **CarloCar**。内部类名、协议标识及偏好键保留兼容。

签名密钥、认证素材、APK、构建缓存和诊断日志均不提交到源码仓库。

## 来源与许可证

项目基于 [DiPlay](https://github.com/shihabal3amri/DiPlay) 和 [xcertplay](https://github.com/shilapi/xcertplay)，本次迁移来源提交为 36302e05f4bb4f06592ea5f910e4a41c3702d0fb，并包含本地 HS5 改动。

接收器沿用 GPL-3.0，相关界面改编部分按原声明使用 AGPL-3.0。原始版权、许可证及第三方说明保留在 [LICENSE](LICENSE) 和 [第三方声明](docs/THIRD_PARTY_NOTICES.md)。CarPlay 为 Apple 商标。
