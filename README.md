# 小米 Watch 5 离线语音拨号（免 Root / 零联网 / 蓝牙与 eSIM 自动切换）

> **⚠️ 适用设备声明**  
> 本项目**仅在小米 Watch 5 国行 eSIM 版**（型号 `M2505W1`，代号 `grasslte`，HyperOS 3 `OS3.0.202.0.VOFAECNXM`，32 位 `armeabi-v7a` 系统）上完成实机深度调优与实测通过。**其他型号手表未测试**，不保证兼容。

---

## 为什么做这个项目？

小米 Watch 5 国行 eSIM 版原生自带的超级小爱（`com.xiaomi.miwear.voiceassist`）在语音要求拨打电话时会回复 **“抱歉，暂不支持该功能”**。经实机反编译与抓包验证：
- 手表端 `MiWearDialer` 与 `MiWearContacts` 仅向 `MiWearAICR` 注册了“打开应用 / 关闭应用”两个无参数动作，未实现拨号接口；
- 手表端超级小爱未声明 `CALL_PHONE` / `READ_CONTACTS` 权限，且云端直接拦截手表客户端的拨号请求。

因此本项目利用 Watch 5 底层为标准 Android 14（SDK 34）的特性，基于开源离线语音框架 **[k2-fsa/sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx)** 与阿里达摩院 **Paraformer-zh-small（纯普通话 int8 整句模型）**，打造了一款专为小米 Watch 5 圆形小屏定制的**纯离线语音拨号工具**。

---

## 核心特性

- **免 Root / 零联网 / 纯免费**：不申请 `INTERNET` 权限，所有语音识别与通讯录匹配均 100% 在手表本地完成，不上传任何语音或联系人信息，无需付费 API。
- **平常完全不耗电**：无后台常驻服务、无唤醒锁、无定时任务。退出后系统自动冻结进程（实测 ZRAM 缓存仅占约 `24 MB` 物理内存，CPU 占用 0%）。
- **1 秒冷启动开口即说**：采用“点开即录音 + 后台文件路径直读加载模型 + 独立线程加载通讯录”并行架构，哪怕隔几天彻底冷启动，点开约 **1 秒**即亮绿灯开始收音；热启动 **< 0.3 秒**秒开，整句解码约 **0.7~0.8 秒**。
- **蓝牙 / eSIM 智能自动路由**：
  - 手表连着手机蓝牙通话（HFP）时 → 自动走蓝牙呼叫；
  - 断开手机蓝牙独立外出时 → 自动走手表 **eSIM** 呼叫。
- **智能拨号规则**：
  - **11 位手机号**（`13~19` 开头）：识别满 11 位 **0 秒等待直接自动呼出**；
  - **常用联系人短号直拨**：通讯录中姓名以 `2~6 位数字 + 姓名` 命名的常用联系人（例如 `11 张三`、`66老婆`、`88爸爸`、`99妈妈`），无论是喊短号（如“66”）还是喊人名（支持普通话同音拼音完全一致匹配），说中后**直接自动呼出**；
  - **其他普通联系人与服务短号**（如 `10086`、`10000`）：大字显示匹配结果，**等您手动点“拨打”**防误拨；
  - **紧急号码保护**：内置拦截 `110 / 119 / 120 / 122 / 911 / 112 / 999`，避免误识别误拨。
- **专治 Watch 5 麦克风特性的双门限迟滞 VAD**：跳过开麦前 700ms 硬件 AGC 尾波；高门限触发录音（纯静音零误触发、零乱出字），一旦开口自动切换低保持门限（慢慢念 11 位号码绝不中途断开）。

---

## 直接安装使用（Releases 预编译 APK）

1. 在本仓库右侧 **[Releases](../../releases)** 下载编译好的 `Watch5-VoiceDialer-v1.2.0-armeabi-v7a.apk`。
2. 在手表打开 **设置 → 开发者选项 → 无线调试**，电脑通过无线 ADB 连接并安装：
   ```bash
   adb connect <手表IP>:<端口>
   adb install -r Watch5-VoiceDialer-v1.2.0-armeabi-v7a.apk
   ```
3. 授予必要权限（或首次在手表打开时手动点允许）：
   ```bash
   adb shell pm grant com.watch5.voicedialer android.permission.RECORD_AUDIO
   adb shell pm grant com.watch5.voicedialer android.permission.CALL_PHONE
   adb shell pm grant com.watch5.voicedialer android.permission.READ_PHONE_STATE
   adb shell pm grant com.watch5.voicedialer android.permission.READ_CONTACTS
   ```
4. 安装完成后记得关闭手表的“无线调试”以省电。可在手表应用列表点击绿色电话图标 **“语音拨号”** 使用，或绑定到表盘快捷入口 / 手表手势。

---

## 调参手册（不满意如何自行微调）

如果您在不同环境（例如户外大风、车内噪音、说话语速快慢或地方口音）下想微调手感，只需修改以下两处代码重新编译即可：

### 1. 录音灵敏度与停顿时间（`app/src/main/java/com/watch5/voicedialer/MainActivity.java`）

| 参数位置 | 当前值 | 作用说明 | 调整建议 |
| :--- | :--- | :--- | :--- |
| 开麦跳过时长 `elapsedMs > 700` | `700` ms | 跳过 Watch 5 麦克风硬件 AGC 稳定期，避免静音误触发 | 若安静时仍有极偶尔误触发可调至 `800~900` |
| 启动门限 `startThresh` & `chunkPeakAbs` | `rms >= 55.0` 且 `chunkPeakAbs >= 140` | 判定“开始说话”的高门限 | **安静时误触发/吵闹环境乱触发**：调高到 `70~90` / `180`<br>**说话特别轻经常没反应**：调低到 `40~45` / `110` |
| 保持门限 `keepAliveThresh` | `Math.max(baseFloor * 1.8, 20.0)` | 开口后维持录音的低门限 | **念 11 位中途断开**：调低到 `15.0`<br>**说完后老是不结束**：调高到 `28~35` |
| 尾部静音停顿 `silentMs >= 1800` | `1800` ms（1.8 秒） | 说完停顿多久自动停止并识别 | **嫌短号反应慢**：调小到 `1200~1400`<br>**念 11 位习惯分段停顿很久**：调大到 `2200~2500` |
| 自动增益上限 `gain` | `Math.min(25.0f, 14000.0f / peakAbs)` | 放大 Watch 5 轻声麦克风电平 | **嘈杂环境识别变乱**：最大倍数降到 `10~15.0f` |

### 2. 通话路由与拨号规则（`MainActivity.java` & `DialCommandParser.java`）

- **强制永远走 eSIM**：在 `MainActivity.java` 的 `pickAutoPhoneAccount()` 中，将 `return btHandle != null ? btHandle : esimHandle;` 改为 `return esimHandle != null ? esimHandle : btHandle;`。
- **自定义口音数字映射**：在 `DialCommandParser.java` 的 `CN_DIGIT_MAP` 中，将经常被误识别的同音字加入对应数字数组即可（例如已内置 `幺/妖→1`、`两/呃/额→2`、`洞/灵→0` 等）。
- **全部改成手动确认拨打**：在 `MainActivity.java` 的 `onRecognitionComplete()` 中注释掉 `if (parsed.autoDial) { executeCallNow(...); return; }` 即可。

---

## 从源码自行编译

仓库本身不含大型第三方二进制文件，编译前运行一键拉取脚本下载开源库与模型：

```powershell
# 1. 下载 sherpa-onnx-1.13.8.aar 与 Paraformer-zh-small int8 中文模型
.\download_assets.ps1

# 2. 使用 JDK 17 + Android SDK 34 + Gradle 8.7 编译
gradle :app:assembleDebug
```

编译产物位于 `app/build/outputs/apk/debug/app-debug.apk`。

---

## 开源致谢

- [k2-fsa/sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx)（Apache-2.0）
- 阿里达摩院 FunASR `Paraformer-zh-small` 开源中文语音识别模型
- [pinyin4j](https://github.com/belerweb/pinyin4j)（用于联系人纯本地普通话拼音匹配）
