# 适配 IntelliJ IDEA 2023.3.2 说明

本文记录把项目从「IDEA 2026.1 / Kotlin 2.3 / Gradle 9」降到「IDEA 2023.3.2 / Kotlin 1.9.24 / Gradle 8.7」所做的修改、原因，以及仍然存在的兼容性注意事项。

## 1. 结论先行

- **不需要修改任何业务源码**：插件用到的 IntelliJ Platform API 在 2023.3 中全部存在且签名一致。
- 兼容性工作集中在 **构建脚本与工具链版本**：平台依赖、Kotlin 版本、Gradle 版本、`since-build`。
- 目标平台固定为 **IntelliJ IDEA Community 2023.3.2（build 233）**，插件产物 `since-build=233`、不设 `until-build` 上限，因此可同时安装在 2023.3.2 及之后版本。

## 2. 逐项修改

| 文件 | 修改前 | 修改后 | 原因 |
| --- | --- | --- | --- |
| `gradle/wrapper/gradle-wrapper.properties` | Gradle 9.0.0（腾讯镜像） | Gradle 8.7（官方地址） | IntelliJ Platform Gradle Plugin 2.x 与 Kotlin 1.9 均不支持 Gradle 9；且腾讯镜像对 Gradle 自带的 Java HTTP 客户端返回反爬页面，会下载到损坏 zip |
| `build.gradle.kts` | `kotlin("jvm") 2.3.0` | `kotlin("jvm") 1.9.24` | 2023.3 运行时/插件生态基于 Kotlin 1.9.x；用 1.9.24 编译出的字节码与 IDE 内置 stdlib 兼容 |
| `gradle.properties` | `platformVersion=2026.1`、`pluginSinceBuild=261` | `platformVersion=2023.3.2`、`pluginSinceBuild=233` | 编译期 API 与安装期兼容范围都对齐 2023.3.2 |
| `gradle.properties` | `kotlinVersion=2.3.0` | `kotlinVersion=1.9.24` | 与根构建脚本保持一致（文档用途） |
| `plugin/build.gradle.kts` | IntelliJ Platform Gradle Plugin `2.16.0` | `2.1.0` | 2.1.0 与 Gradle 8.7 稳定配套，且支持把目标平台固定到旧版本 |
| `plugin/build.gradle.kts` | `intellijIdea(platformVersion)`（Ultimate） | `intellijIdeaCommunity(platformVersion)` | 插件只依赖 platform + `com.intellij.java`，社区版足够；同时把需下载的平台包从 ~1.2 GB 降到 ~600 MB |
| `plugin/build.gradle.kts` | `kotlin { compilerOptions { jvmTarget = ... } }` | `tasks.withType<KotlinCompile> { kotlinOptions { jvmTarget = ... } }` | `kotlin { compilerOptions { } }` 项目级 DSL 在 Kotlin 1.9 上是实验/不稳定接口，任务级 `kotlinOptions` 是 1.9 的标准写法 |
| `plugin/build.gradle.kts` | `pluginVerification { ides { recommended() } }` | 删除 | `recommended()` 会解析到最新 IDE（2026.x），与目标平台不符；需要校验时改用本地 2023.3.2 发行版 |
| `plugin/build.gradle.kts` | `untilBuild = provider { null }` | 不设置 `untilBuild` | 2.1.0 中不设置即表示「无上限」，避免 DSL 差异导致构建失败 |
| `.gitignore` | 无 | 增加 `.gradle-home/`、`harness/` | 本地构建缓存与拦截验证工具不进入仓库 |

## 3. 为什么源码零改动

插件代码只用到以下 API，均在 2022.2～2023.1 之间就已稳定存在：

| 用法 | 引入版本 | 2023.3.2 可用 |
| --- | --- | --- |
| `ToolWindowFactory#createToolWindowContent` | 很早 | ✅ |
| `ContentFactory.getInstance()` | 2022.1 | ✅ |
| `OnePixelSplitter` / `JBTable` / `SearchTextField` | ≤2020 | ✅ |
| `ActionUpdateThread.EDT` / `AnAction#getActionUpdateThread` | 2022.3 | ✅ |
| `service<T>()`、`@Service(Service.Level.APP)` | 2021.2 / 2019 | ✅ |
| `@State` + `PersistentStateComponent` + `XmlSerializerUtil` | 很早 | ✅ |
| `com.intellij.openapi.diagnostic.thisLogger()` | 2021.2 | ✅ |
| `JBPopupFactory#createPopupChooserBuilder` | 很早 | ✅ |
| `FileChooserFactory#createSaveFileDialog` / `FileSaverDescriptor` | 很早 | ✅ |
| `ShowSettingsUtil#showSettingsDialog(Project, Class)` | 很早 | ✅ |
| `AllIcons`（Pause/GC/Error/Profile/Settings/Export/PrettyPrint/`RunConfigurations.Scroll_down`） | 2020 前后 | ✅ |
| `com.sun.tools.attach.VirtualMachine`（JDK Attach API） | JDK 6+ | ✅（IDEA 的 JBR 17 自带 `jdk.attach`） |

> 说明：`com.intellij.java` 只是 `plugin.xml` 的依赖声明与编译期 bundled plugin，代码未直接引用 Java 插件内部 API。

`plugin.xml` 也无需改：`applicationService`、`applicationConfigurable`、`toolWindow`、`actions` 语法在 2023.3 中完全一致。

## 4. 仍需要注意的点

1. **首次构建需要下载平台包**：`intellijIdeaCommunity("2023.3.2")` 约 600 MB，第一次 `buildPlugin` 会较慢，之后走缓存。
2. **Gradle Wrapper 下载**：仓库使用 `services.gradle.org` 官方地址（134 MB）。国内网络如果过慢，可手动下载 `gradle-8.7-bin.zip` 放入 `~/.gradle/wrapper/dists/gradle-8.7-bin/<hash>/` 并解压，或使用本机已安装的 Gradle 8.7+。
3. **JDK**：必须用 **JDK 17**（`JAVA_HOME` 指向 JDK，而非 JRE）；`javapath` 指向的 Oracle JRE 在 attach 场景会因缺少 `sun.tools.attach` provider 而报错。
4. **`since-build` 与验证**：产物 `plugin.xml` 中应有 `<idea-version since-build="233" .../>`。如果手动解压 zip 检查发现没有该字段，把 zip 里的 `plugin.xml` 补上即可（正常 Gradle 构建会自动写入）。
5. **JDK HttpClient 拦截**：agent 对 `jdk.internal.net.http.HttpClientImpl` 做了 retransform，目标 JVM 可能需要
   `--add-opens java.net.http/jdk.internal.net.http=ALL-UNNAMED`；
   JDK 内置类的类加载器是 bootstrap，而 agent 类在 system classloader，这部分拦截的可靠性弱于 Apache/OkHttp/RestTemplate，后续需要专项验证。
6. **插件校验（可选）**：如需在 2023.3.2 上做静态校验，可下载 2023.3.2 发行版后运行 Plugin Verifier，或执行
   `./gradlew :plugin:runIde` 直接启动 2023.3.2 沙箱验证插件加载与 UI。

## 5. 构建与安装

```bat
set JAVA_HOME=C:\Program Files\Java\jdk-17
gradlew.bat :plugin:buildPlugin
```

产物：`plugin/build/distributions/api-radar-0.2.4.zip`

安装：IDEA 2023.3.2 → `Settings → Plugins → ⚙ → Install Plugin from Disk...` → 选择 zip → 重启。
