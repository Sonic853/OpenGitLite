# OpenGitLite
<img width="360" height="640" alt="Screenshot_20261129-154955" src="https://github.com/user-attachments/assets/7df527a8-a7a2-4429-a16f-42be47566a11" />
<img width="360" height="640" alt="Screenshot_20261129-154403" src="https://github.com/user-attachments/assets/cf815964-7413-4a4a-8e58-2138aa9c0153" />


OpenGitLite 是独立的 Android Git 客户端。保留Roboto 字体和自定义对话框。仓库和工作区、提交历史与差异、逐行追溯、分支与远程仓库管理、设置、Git 操作通知及[离线帮助](app/src/main/assets/help/index.html)均提供简体中文。提交说明、引用名称及服务器返回的诊断保留原文。原界面汉化：Sonic853。

Git 核心和 SSH 模块从 Maven Central 引入，版本在 [`app/build.gradle`](app/build.gradle) 的 `jgitVersion` 统一指定：**7.8.1.202611041320-r**（[发布记录](https://repo.maven.apache.org/maven2/org/eclipse/jgit/org.eclipse.jgit/maven-metadata.xml)）。安装包 ID 为 `com.Sonic853.OpenGit.Lite`；Java 命名空间为 `com.Sonic853.OpenGit`，[应用源码](app/src/main/java/Sonic853/OpenGit)和[设备测试](app/src/androidTest/java/Sonic853/OpenGit)都放在各自的 `java/Sonic853/OpenGit/` 目录下。仓库列表和设置各自独立；已有的共享存储仓库可以按本地路径重新导入。

## 构建

用 Android Studio 打开本目录，或准备 JDK 21、Android SDK Platform 36 和 Build Tools 36.0.0，在仓库根目录执行：

```powershell
.\gradlew.bat :app:assembleDebug
```

调试包可直接安装：`app/build/outputs/apk/debug/app-debug.apk`。macOS / Linux 上使用 `sh ./gradlew :app:assembleDebug`。首次构建需要联网解析依赖，不需要原 APK 或工程。

Windows 本地发布：在仓库根目录的 `local.properties` 中设置 `opengitlite.signingDir` 为签名目录（路径可用 `/`）。目录内使用 `opengit-release.p12` 和当前 Windows 用户的 PowerShell DPAPI 密码文件 `opengit-release.password.dpapi`。运行 `.\gradlew.bat :app:assembleRelease` 即会签名、验签，并生成可安装的 `app/build/outputs/apk/release/OpenGitLite-<版本>.apk`。未配置本地签名目录时，仍生成 `app-release-unsigned.apk`。

Release 默认保留类名和成员名：[R8 规则](app/proguard-rules.pro) 使用 `-dontobfuscate`，同时启用代码缩减、优化和未使用资源裁剪，保留所有语言。[Gradle 配置](gradle.properties) 关闭 AAPT2 的资源路径缩短，保留 APK 内 `res/` 的目录和文件名。菜单的 `case R.id` 依赖固定资源 ID，因此在 AGP 9 上使用独立资源缩减器。R8 仍会内联方法，还原崩溃栈行号和内联调用时，请使用同一次构建的 `app/build/outputs/mapping/release/mapping.txt`。

用同一份源码构建 `2026.11.28` 的未签名 APK：不缩减为 9,470,310 字节，缩减并混淆为 4,020,817 字节，缩减且保留名称为 4,105,095 字节（比混淆版多 82.3 KiB，约 2.1%）。

版本按北京时间使用 `yyyy.MM.dd`，同日再次发布时追加 `p1`、`p2` 等。`versionCode` 为 `10000000 + 距 2020-01-01 的天数 × 65536 + 当日补丁号`。本地默认用当天日期，也可通过 `-PopengitliteVersion=2026.11.28p1` 指定版本。

手动运行 [Android build](.github/workflows/android-build.yml) 默认上传未签名 Release APK。勾选 `publish` 后，工作流会根据已有标签和 Releases 分配下一版本，用仓库的 `ANDROID_KEYSTORE_BASE64`、`ANDROID_STORE_PASSWORD`、`ANDROID_KEY_ALIAS`、`ANDROID_KEY_PASSWORD` 签名，并发布 `OpenGitLite-<版本>.apk`。

最低系统为 **Android 6.0（API 23）**。Android 6/7 使用系统的 `stat`、`lstat`、独占创建与原子重命名处理 Git 文件和锁；Android 8.0 起使用原生 NIO。共享存储不一定支持符号链接或可执行位，新克隆的仓库沿用 JGit 的探测结果。`targetSdk` 为 28，直接安装 APK 后，授予存储权限即可使用原有目录选择器。

界面依赖已迁移到 AndroidX（AppCompat `1.8.0`）。对话框使用 Material Dialogs `3.3.0`，沿用原表单、列表和中文标签。提交头像使用 Coil `3.4.0` 与 OkHttp 网络模块，仍由“显示 Gravatar 头像”设置控制。设备测试使用 `androidx.test:runner:1.7.0`。

在「设置 → 外观」可分别选择主题模式（浅色、夜间、跟随系统）和界面配色（经典、海蓝、松绿）。默认使用经典浅色；对话框和离线帮助随所选外观切换。

JGit 除了通过 `Repository.getFS()` 访问磁盘，也会直接调用 Java NIO 写入松散对象和锁文件。[构建适配](buildSrc/src/main/java/Sonic853/OpenGit/gradle/JGitAndroidCalls.java) 在打包时将这些调用和 POSIX 属性读取接到 [AndroidFileAccess](app/src/main/java/Sonic853/OpenGit/compat/AndroidFileAccess.java)，同时适配旧系统缺少的流读取和并发 API。升级 JGit 时应重新运行下面的设备测试。

连接 API 23 或以上的模拟器或设备后，运行 `.\gradlew.bat :app:connectedDebugAndroidTest`。设备测试在私有目录和共享存储各建一个临时工作区，验证克隆、fetch、pull、暂存、提交、diff、push，以及远端收到的提交和文件内容。另有锁冲突、锁文件中断、符号链接和 512 个文件的工作区扫描测试。测试无需外网或 Git 凭据。

另外三项回归测试验证：安装包能按 Java 类名打开设置页并加载自定义控件；JGit 和 SSH 的提示使用中文且仓库名中的 `%` 原样显示；远程拒绝非快进推送时，服务发出中文失败通知且远程引用未被覆盖。

头像测试通过设备内的临时 HTTP 服务验证 Coil 能读取并解码图片，无需访问 Gravatar。[ECDSA 回归测试](app/src/androidTest/java/Sonic853/OpenGit/SshEcdsaTest.java) 通过 JSch 分别对 P-256、P-384 和 P-521 签名、验签，并确认消息被更改后无法通过验证。

新增 ECDSA 测试前的 9 项设备测试已在 Android 6.0、7.0、7.1.1 和 8.0（API 23–26）的 x86 模拟器通过；临时签名的 Release 在 Android 7.1.1 上也全部通过。

启用 R8 和资源裁剪后的 Release 已在 Android 6.0、7.0 的 ARM 模拟器上验证：通过使用 RSA 主机密钥的 SSH 服务克隆、抓取、拉取和推送，在共享存储暂存并提交修改，服务端读回了新提交和文件。两台设备均验证了设置、提交详情、HTTPS 头像及离线帮助的 17 节内容和 33 个图标。

SSH 的 ECDSA 主机验签和客户端私钥签名均优先使用系统的 `EC` 算法参数。部分 Android 6.0 系统支持 ECDSA 却未提供 `AlgorithmParameters.EC`；在这种情况下，[兼容代码](app/src/main/java/Sonic853/OpenGit/compat/SshEcParameters.java) 从系统为同名曲线生成的临时公钥读取曲线参数。实际签名和验签仍使用原密钥，也仍检查已记录的主机密钥。

在 Android 6.0 上，使用 P-256、P-384、P-521 主机密钥及相应的 ECDSA 客户端私钥，缩减版 Release 均完成了 SSH 克隆、抓取、拉取和推送，服务端读回了提交及文件；替换已记录的主机密钥后，连接在认证前被拒绝。混淆版和保留名称版都在 Android 6.0、7.0 通过了 ECDSA Git 传输验证，两个系统的 Debug 设备测试各通过 10 项。

Android 7.0 的界面实测覆盖分享导入、创建和合并分支、标签的单选与多选、应用储藏，以及进入提交详情和差异页。

迁移前曾用原界面在 Android 6.0 通过 HTTP、在 Android 7.0 通过 SSH 克隆到共享存储，暂存、提交、查看历史和差异后推送；宿主机 Git 读回了两个提交和对应的文件内容。Android 6.0 也验证过 HTTPS 自签名证书的“仅本次忽略”重试，仓库配置未写入 TLS 例外。

离线帮助共 17 节，使用的 33 个图标在构建时直接取自原界面资源。Android 6.0、7.0 和 8.0 的系统 WebView 已验证能从目录跳到“暂存更改”，并显示相应的操作与文件状态图标。

旧版 Android 7.0 ARM 模拟器启用 JIT 时，迁移后的共享存储工作区测试复现了 ART 即时编译代码中的 `SIGSEGV`。在同一模拟器关闭 JIT，待系统完全启动后，用同一 APK 复测，9 项均通过。迁移前该镜像也曾出现 `j$.util.stream` 类型转换异常和 ART 崩溃；真机尚未验证。

此次 ECDSA 复测中，该模拟器启用 JIT 时的 Git 传输通过，但打开工作区菜单时出现过系统 `MenuInflater` 崩溃。关闭 JIT 后，混淆版和保留名称版都通过了工作区暂存、提交、ECDSA 推送、提交详情、HTTPS 头像和离线帮助复测。
