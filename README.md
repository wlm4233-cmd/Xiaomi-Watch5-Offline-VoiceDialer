# 小米 Watch 5 离线语音拨号 & 百度语音导航（免 Root / 1.5 秒极速冷启动 / 蓝牙与 eSIM 自动切换）

> **⚠️ 适用设备声明**  
> 本项目**仅在小米 Watch 5 国行 eSIM 版**（型号 `M2505W1`，代号 `grasslte`，HyperOS 3 `OS3.0.202.0.VOFAECNXM`，32 位 `armeabi-v7a` 系统）上完成实机深度调优与实测通过。**其他型号手表未测试**，不保证兼容。

<p align="center">
  <img src="docs/watch5-ui-rainbow.png" alt="小米 Watch 5 实机彩虹极光表盘界面预览" width="240" />
</p>

---

## v2.3.0 语音拨号、手表应用启动与可选米家控制

- 最长录音时间从 6 秒缩短到 **4.5 秒**。长号码请在时限内说完，也可以点「念完了」提前结束。
- 联系人支持数字短号、同音和近音匹配。多个同分候选会显示姓名与号码尾号，点选后拨打。**完整手机号、唯一匹配的短号联系人或部分同音匹配会直接拨号**，请留意识别结果。
- 说「打开微信」「打开支付宝」「骑行模式」可启动已安装的应用。骑行模式打开运动应用，具体运动项目由你选择。「骑行导航去西湖」仍走百度地图导航。
- 支持「打开客厅大灯」「厨房灯关掉」「客厅空调调到二十六度」等指令。**米家需要自行搭建兼容的 HTTPS 中继**，未配置时仍可使用拨号、应用启动和已配置的导航。

适用于小米 Watch 5 国行 eSIM 版（armeabi-v7a）。与 v2.2.0 签名一致，可覆盖安装。沿用可调试构建以便通过 ADB 写入私有配置，配置完成后建议关闭无线调试。

### 可选米家配置（请先安装下方 APK）

识别和指令匹配在手表本地完成。控制家电需要联网。公开包不含服务端、中继账号、密钥、通讯录或百度地图 AK。

自建服务需接受 HTTPS GET `/mijia`，参数为 `target`、`action`（`on`、`off`、`temp`、`status`）和 `temp`（16–30，其他操作为 0）。请求头 `X-Watch-Token` 仅应授权米家白名单。返回 JSON，例如 `{"result":"已打开客厅大灯"}` 或 `{"status":{"大灯":true,"小灯":false}}`。设备名称和分组请按 `VoiceCommand.java` 调整。

在电脑创建私有文件 `mijia.properties`，每行一项。示例值需要替换。

```properties
host=relay.example.org
port=443
token=REPLACE_WITH_64_HEX_CHARACTERS
cert_sha256=REPLACE_WITH_64_HEX_CHARACTERS
```

`host` 只填证书对应的域名。证书指纹为服务端叶证书 DER 的 SHA-256 十六进制值，去除冒号。可选填 `lan_ip` 为局域网服务器 IPv4 地址。手表 Wi-Fi 地址与它的前三段相同时直连该地址，仍校验证书及原域名。省略则始终走域名。

在电脑上使用以下命令写入应用私有目录（Windows 请用 cmd），不要将配置文件提交到仓库。

```sh
adb shell -T "run-as com.watch5.voicedialer sh -c 'umask 077; cat > files/mijia.properties && chmod 600 files/mijia.properties'" < mijia.properties
```

## v2.2.0 / v2.1.0 / v2.0.0 重大升级说明（为什么强烈建议升级？）

- **`v2.2.0` 新增百度地图手表版语音导航（拨号 + 导航二合一）**：
  - 支持直接喊 **“骑行导航去 XXX / 导航去 XXX”**（默认骑行）、**“步行导航去 XXX”**、**“开车导航去 XXX”**；
  - 自动按当前定位搜索附近前 5 个匹配候选地点（如 `华贸大厦-1座` / `2座` / `3号楼`）及距离，在手表圆屏清晰列出供您点选；
  - 点选目标后自动传入精准 BD-09 坐标，**一步直达百度地图手表版（`com.baidu.BaiduMap.watch`）实时路线指引**，无需再手动点“开始导航”；
  - 语音识别、电话拨号与通讯录匹配依然 **100% 本地离线**，仅在触发“导航”指令时按需联网查地点坐标（不配置百度 AK 时仍可作为纯离线语音拨号正常使用）。
- **`v2.1.0` 全新极光表盘 UI + 6 秒录音硬上限**：
  - 全新原生 60fps 圆形 AMOLED **羽化极光光环**：收音时高亮天蓝光环向圆心柔和渐暗（随音量轻柔脉动），进入识别时 320ms 平滑渐变过渡为**七彩流光彩虹圈**；
  - 顶部无框直观显示当前通话路由（`● 蓝牙` / `● eSIM`），底部改为精巧蓝色圆角按钮，去掉黄色提醒态；
  - 最长录音硬上限从 `14 秒` 缩短至 **`6.0 秒`**，彻底避免念完 11 位号码后旁边有微弱杂音拖到十几秒才开始拨号。
- **`v2.0.0` 底层推理引擎彻底重构**：

上一版（`v1.2.0`）使用的是 `sherpa-onnx`（ONNX Runtime）+ 78 MB Paraformer 模型，虽然识别准，但在 Watch 5 的 32 位 CPU 上**彻底冷启动（划掉后台或隔几天再用）加载模型需要 `16.5 秒`**，念完号码后还要干等十几秒，非常影响体验。

**`v2.0.0` 彻底重构了底层推理引擎与通讯录缓存机制**：
- 推理引擎从 ONNX Runtime 更换为 **[VoxNexus-sherpa-mnn](https://github.com/VoxNexusAI/VoxNexus-sherpa-mnn)（基于阿里 MNN 3.6.2，Apache-2.0）**，通过 POSIX `mmap` 直接映射 `.mnn` 模型，彻底跳过 ONNX 的重型图优化；
- 模型升级为全上下文离线中文模型 **[VoxNexus-ASR-zh-28M-v1](https://huggingface.co/voxnexusai/VoxNexus-ASR-zh-28M-v1)（`mnn-offline/`）**，开启官方中文防吞字参数（`modified_beam_search` + `blank_penalty=0.6`）；
- 新增**通讯录拼音本地缓存**（`contacts_cache_v1.tsv`），冷启动读取通讯录从 `6.06 秒` 降到 **`0.068 秒`**，不再和语音模型抢 CPU。

### 真机彻底冷启动（`am force-stop`）实测对比

| 对比项 | 上一版 `v1.2.0` (ONNX + Paraformer) | 新版 **`v2.0.0` (MNN 3.6.2 + VoxNexus-28M)** | 提升 |
| :--- | :---: | :---: | :---: |
| 点开界面直接说话 | `1.04 秒` | **`0.93 秒`** | 秒开 |
| **彻底冷启动模型就绪** | **`16.50 秒`（加载太慢）** | **`1.52 秒`（3 轮实测均值）** | **快近 11 倍（砍掉 15 秒！）** |
| 通讯录加载（95 条） | `6.06 秒` | **`0.068 秒`** | 快近 90 倍 |
| 运行内存占用（PSS） | `153 MB` | **`99.7 MB`** | 减少 35% |
| 安装包体积 | `115 MB` | **`39.8 MB`** | 缩小近 3 倍 |
| 纯静音防误触 | 0 误触发 | **0 误触发** | 保持 |

---

## 为什么做这个项目？

小米 Watch 5 国行 eSIM 版原生自带的超级小爱（`com.xiaomi.miwear.voiceassist`）在语音要求拨打电话时会回复 **“抱歉，暂不支持该功能”**。经实机反编译与抓包验证：
- 手表端 `MiWearDialer` 与 `MiWearContacts` 仅向 `MiWearAICR` 注册了“打开应用 / 关闭应用”两个无参数动作，未实现拨号接口；
- 手表端超级小爱未声明 `CALL_PHONE` / `READ_CONTACTS` 权限，且云端直接拦截手表客户端的拨号请求。

因此本项目基于开源端侧语音推理框架，打造了一款专为小米 Watch 5 圆形小屏定制的**纯离线语音拨号工具**。

---

## 核心特性

- **免 Root / 零联网 / 零隐私上传**：不申请 `INTERNET` 权限，所有语音识别与通讯录匹配均 100% 在手表本地完成。
- **平常完全不耗电**：无后台常驻服务、无唤醒锁、无定时任务。退出后系统自动冻结进程，CPU 占用 0%。
- **1.5 秒极速冷启动**：哪怕隔几天或手动划掉后台彻底冷启动，点开 `0.93 秒` 亮绿灯开始收音，刚念出前两个字时后台模型（`1.52 秒`）就已经完全就绪，彻底告别干等。
- **蓝牙 / eSIM 智能自动路由**：
  - 手表连着手机蓝牙通话（HFP）时 → 自动走蓝牙呼叫；
  - 断开手机蓝牙独立外出时 → 自动走手表 **eSIM** 呼叫。
- **智能拨号规则**：
  - **11 位手机号**（`13~19` 开头）：识别满 11 位 **0 秒等待直接自动呼出**；
  - **常用联系人短号直拨**：通讯录中姓名以 `2~6 位数字 + 姓名` 命名的常用联系人（例如 `11 张三`、`66老婆`、`88爸爸`、`99妈妈`），无论是喊短号（如“66”）还是喊人名（支持普通话同音拼音完全一致匹配），说中后**直接自动呼出**；
  - **其他普通联系人与服务短号**（如 `10086`、`10000`）：大字显示匹配结果，**等您手动点“拨打”**防误拨；
  - **紧急号码保护**：内置拦截 `110 / 119 / 120 / 122 / 911 / 112 / 999`，避免误识别误拨。
- **专治 Watch 5 麦克风特性的双门限迟滞 VAD**：跳过开麦前 700ms 硬件 AGC 尾波；高门限触发录音（纯静音零误触发、零乱出字），一旦开口自动切换低保持门限（请在 4.5 秒内说完号码）。

---

## 直接安装使用（Releases 预编译 APK）

1. 在本仓库右侧 **[Releases](../../releases)** 下载最新的 **`Watch5-VoiceDialer-v2.3.0-armeabi-v7a.apk`**。
2. 在手表打开 **设置 → 开发者选项 → 无线调试**，电脑通过无线 ADB 连接并安装：
   ```bash
   adb connect <手表IP>:<端口>
   adb install -r Watch5-VoiceDialer-v2.3.0-armeabi-v7a.apk
   ```
3. 授予必要权限（或首次在手表打开时手动点允许）：
   ```bash
   adb shell pm grant com.watch5.voicedialer android.permission.RECORD_AUDIO
   adb shell pm grant com.watch5.voicedialer android.permission.CALL_PHONE
   adb shell pm grant com.watch5.voicedialer android.permission.READ_PHONE_STATE
   adb shell pm grant com.watch5.voicedialer android.permission.READ_CONTACTS
   ```
4. **（可选）开启百度地图手表版语音导航**：
   - 如只需纯离线语音拨号，跳过此步即可；
   - 如需使用“骑行导航去… / 步行导航去… / 开车导航去…”，请确保手表已安装 **百度地图手表版（`com.baidu.BaiduMap.watch`）**，然后按下方步骤免费申请一个个人百度地图服务端 AK 并写入手表私有目录：
     1. 打开百度地图开放平台控制台：[https://lbsyun.baidu.com/apiconsole/key#/home](https://lbsyun.baidu.com/apiconsole/key#/home)（个人免费认证，每天有数千次免费额度）；
     2. 进入 **应用管理 → 我的应用 → 创建应用**；
     3. **应用名称**随便填（如 `Watch5Nav`），**应用类型**务必选择 **`服务端`**，**启用服务**保持默认全选（需包含「地点检索」与「普通IP定位」）；
     4. 往下滚动找到 **IP 白名单**，填写 **`0.0.0.0/0`**（避免手表外出切 eSIM / Wi-Fi 换 IP 后被拦），点击提交即可获得一串 **`访问应用（AK）`**；
     5. 通过 ADB 一条命令把您的个人 AK 写入手表应用私有目录（仅保存在手表本地）：
        ```bash
        adb shell "run-as com.watch5.voicedialer sh -c 'printf <你的百度AK> > files/baidu_ak.txt'"
        ```
5. 安装完成后记得关闭手表的“无线调试”以省电。可在手表应用列表点击绿色电话图标 **“语音拨号”** 使用，或绑定到表盘快捷入口 / 手表手势。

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
| 最长录音硬上限 `elapsedMs >= 4500` | `4500` ms（4.5 秒） | 防止杂音一直续录导致迟迟不拨号 | 语速特别慢可调大到 `7000~8000` |
| 自动增益上限 `gain` | `Math.min(25.0f, 14000.0f / peakAbs)` | 放大 Watch 5 轻声麦克风电平 | **嘈杂环境识别变乱**：最大倍数降到 `10~15.0f` |

### 2. 通话路由与拨号规则（`MainActivity.java` & `DialCommandParser.java`）

- **强制永远走 eSIM**：在 `MainActivity.java` 的 `pickAutoPhoneAccount()` 中，将 `return btHandle != null ? btHandle : esimHandle;` 改为 `return esimHandle != null ? esimHandle : btHandle;`。
- **自定义口音数字映射**：在 `DialCommandParser.java` 的 `CN_DIGIT_MAP` 中，将经常被误识别的同音字加入对应数字数组即可（例如已内置 `幺/妖→1`、`两/呃/额→2`、`洞/灵→0` 等）。
- **全部改成手动确认拨打**：在 `MainActivity.java` 的 `onRecognitionComplete()` 中注释掉 `if (parsed.autoDial) { executeCallNow(...); return; }` 即可。

---

## 从源码自行编译

仓库本身不含大型第三方二进制与模型权重，自行编译步骤：

1. 从 [VoxNexus-sherpa-mnn Releases (v0.1.1)](https://github.com/VoxNexusAI/VoxNexus-sherpa-mnn/releases) 下载 `VoxNexus-sherpa-mnn-v0.1.1-android-armeabi-v7a.tar.gz`，将其中的 `lib/libMNN.so` 与 `lib/libsherpa-mnn-c-api.so` 放入 `app/src/main/jniLibs/armeabi-v7a/`；
2. 前往 Hugging Face [voxnexusai/VoxNexus-ASR-zh-28M-v1](https://huggingface.co/voxnexusai/VoxNexus-ASR-zh-28M-v1) 同意协议后，下载 `mnn-offline/` 下的 `encoder.mnn`、`decoder.mnn`、`joiner.mnn`、`tokens.txt`（以及协议文件 `LICENSE`、`NOTICE`）放入 `app/src/main/assets/model/`；
3. 使用 JDK 17 + Android SDK 34 + Gradle 8.7 执行编译：
   ```powershell
   gradle :app:assembleDebug
   ```

编译产物位于 `app/build/outputs/apk/debug/app-debug.apk`。

---

## 开源协议与合规声明（Licenses & Attribution）

- **本项目应用源码**：基于 **[MIT License](LICENSE)** 开源。
- **底层推理引擎**：**[VoxNexus-sherpa-mnn](https://github.com/VoxNexusAI/VoxNexus-sherpa-mnn)**（基于阿里巴巴 **[MNN 3.6.2](https://github.com/alibaba/MNN)** 与 **[k2-fsa/sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx)**），遵循 **Apache License 2.0**（详见 [LICENSES/VOXNEXUS-SHERPA-MNN-LICENSE.txt](LICENSES/VOXNEXUS-SHERPA-MNN-LICENSE.txt) 与 [LICENSES/VOXNEXUS-SHERPA-MNN-NOTICE.txt](LICENSES/VOXNEXUS-SHERPA-MNN-NOTICE.txt)）。
- **预编译 APK 内置语音模型**：**[VoxNexus-ASR-zh-28M-v1](https://huggingface.co/voxnexusai/VoxNexus-ASR-zh-28M-v1)**（**Powered by VoxNexus**），遵循 **[VoxNexus ASR Community License 1.0](LICENSES/VOXNEXUS-ASR-COMMUNITY-LICENSE-1.0.md)**，并已原样随模型附带官方 **[NOTICE](LICENSES/VOXNEXUS-MODEL-NOTICE.txt)** 文件（同步内置于 APK `assets/model/` 目录中）。
  - **个人 / 学术 / 非商用与终端用户**：免费使用，**无需注册**（详见协议第 3.4 条）。
  - **商业实体提示（协议第 3 条 & 第 4.1(c) 条）**：如果您是商业实体并计划将本模型或包含本模型的产物用于任何商业用途，根据 VoxNexus ASR Community License 1.0 第 3 条要求，您必须在首次商用前前往 [https://voxnexus.ai/community-license/register](https://voxnexus.ai/community-license/register)（或通过 Hugging Face 模型仓库表单）完成免费商用登记，并在相关产品/文档中按第 4.2 条标注 `Powered by VoxNexus`。
- **中文拼音匹配库**：[pinyin4j](https://github.com/belerweb/pinyin4j)（用于联系人纯本地普通话拼音匹配）。
