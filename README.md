# API Radar

IntelliJ IDEA 插件：**零代码侵入**捕获 Java 项目中的三方 HTTP 接口请求与响应，免去手动加 log/断点的麻烦。

> 当前分支已适配 **IntelliJ IDEA 2023.3.2（build 233）**，使用 **JDK 17** 构建。

## 截图

**Tool Window（底部面板，实时展示请求列表与详情）：**

![ToolWindow](docs/screenshots/toolwindow.png)

**设置页（Tools → API Radar，可配置采集策略与过滤规则）：**

![Settings](docs/screenshots/settings.png)

## 模块结构

```
api-radar/
├── plugin/   IDEA 插件（Kotlin，目标 IDEA 2023.3.2+）
├── agent/    Java Agent（Java 11 字节码，ByteBuddy 拦截 HTTP 客户端）
└── harness/  本地拦截验证工具（不参与构建，已 gitignore）
```

## 支持的 HTTP 客户端

- [x] Spring RestTemplate（Spring 5.3 / 6.x 均已验证：注入 `ClientHttpRequestInterceptor`）
- [x] Apache HttpClient 4（拦截 `HttpRequestExecutor.execute`）
- [~] Apache HttpClient 5（代码已接入，未做端到端验证）
- [~] OkHttp 3/4（代码已接入，当前版本未成功采集，待修复）
- [~] JDK HttpClient 11+（代码已接入；受 bootstrap 类加载器限制，需要额外 JVM 参数，待验证）
- [ ] Spring WebClient（未实现）
- [ ] Feign（未实现）

> RestTemplate 的 response body 会被拦截器整段读入内存后再交还业务；如需避免大响应占用内存，
> 可在设置页配置 `skipBodyOverBytes`，超过阈值的响应只记录元数据、不读取 body。

## 构建与运行

### 前置要求

- **构建用 JDK 17**（`JAVA_HOME` 指向 JDK 17，而不是 JRE）
- **被 Attach 的业务进程支持 JDK 8+**：Agent 字节码为 Java 8，Spring Boot 2.x（Spring 5.3 + JDK 8）已实测通过
- 无需预先安装 Gradle：仓库自带 Gradle Wrapper 8.7
- 首次构建会下载 IntelliJ IDEA Community 2023.3.2 依赖（约 600 MB），请保证网络可用
- 如果本机已安装 IDEA 2023.3.2，可加 `-PplatformLocalPath=<IDE安装目录>` 直接复用，避免下载

### Windows

```bat
set JAVA_HOME=C:\Program Files\Java\jdk-17
gradlew.bat :plugin:buildPlugin
```

### macOS / Linux

```bash
export JAVA_HOME=/path/to/jdk-17
./gradlew :plugin:buildPlugin
```

产物：

```
plugin/build/distributions/api-radar-0.2.1.zip
```

### 安装到 IDEA 2023.3.2

1. 打开 IDEA 2023.3.2：`Settings/Preferences → Plugins`
2. 右上角齿轮 → **Install Plugin from Disk...**
3. 选择 `plugin/build/distributions/api-radar-0.2.1.zip`
4. 重启 IDE

### 直接启动沙箱 IDE 调试（可选）

```bash
./gradlew :plugin:runIde
```

该命令会用 IDEA Community 2023.3.2 启动一个带插件的沙箱实例。

### 单独构建 Agent（可选）

```bash
./gradlew :agent:agentJar
```

产物：`agent/build/libs/api-radar-agent-0.2.1-all.jar`（构建插件时已自动打进插件资源，无需手动处理）。

## 使用方式

1. 安装插件后重启 IDEA
2. 启动你的 Java 项目（JDK 21+ 建议加 VM 参数 `-Djdk.attach.allowAttachSelf=true`；目标进程需与 IDEA 使用同一用户运行）
3. 菜单 **Tools → Attach API Radar**，选择目标进程（也可以点工具窗工具栏的 **Attach** 按钮）
4. 打开底部 Tool Window **API Radar**，触发业务接口调用，事件会实时出现在列表

### 自动 Attach（0.2.0+）

- **Run/Debug 自动注入**：在 IDEA 里启动 Java 应用时，插件自动把 agent 注入到该进程，无需手动 Attach
- **重启自动重连**：记住最后一次 Attach 的主类，应用重启（PID 变化）后自动重新注入
- 两项都可关闭：`Settings → Tools → API Radar`
- 从命令行/外部启动的进程：仍可用工具窗的 **Attach** 按钮手动选择

### 导出到 Postman（0.2.1+）

- 表格支持多选（Ctrl / Shift）；**有选中行时只导出选中项**，无选中则导出当前过滤后可见的全部
- 右键菜单：`Export Selected as Postman Collection…`
- 工具栏 `Export ▾`：`Export as HAR` / `Export as Postman Collection`
- 导出内容只含 **URL、headers、请求体**（不含响应体，文件更小），单层平铺在 `API Radar` Collection 下，请求名形如 `POST api.example.com/v1/orders`
- 使用：Postman → `Import` → `File` → 选择生成的 `api-radar-postman-*.json`

## 通信协议

Agent 与 plugin 通过本地 TCP 通信（默认端口 7777，仅回环），单行 JSON：

```json
{"id":"...","timestamp":...,"source":"RestTemplate","method":"POST","url":"...","requestHeaders":{...},"requestBody":"...","responseCode":200,"responseHeaders":{...},"responseBody":"...","duration":156,"error":null}
```

插件建连后会下发一行 control JSON（`paused` / `maxBodyBytes` / `skipBodyOverBytes` / `includes` / `excludes`），支持运行时热更新。

## 版本与兼容性说明

| 项 | 值 |
| --- | --- |
| 目标 IDE | IntelliJ IDEA 2023.3.2（`since-build=233`，不限制上限） |
| 构建 JDK | 17 |
| Gradle | 8.7（Wrapper） |
| Kotlin | 1.9.24 |
| IntelliJ Platform Gradle Plugin | 2.1.0 |
| Agent 字节码 | Java 11 |

详细说明见 [`docs/compatibility-2023.3.2.md`](docs/compatibility-2023.3.2.md)。

## 开发说明

详细架构与设计文档见 `docs/`。
