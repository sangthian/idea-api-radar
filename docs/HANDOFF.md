# API Radar 交接文档（2026-12-06）

> 用于开启新对话时快速恢复上下文。当前版本 **0.2.4**，tag `v0.2.4`，HEAD `399d3bf`。

## 1. 项目与仓库

| 项 | 值 |
| --- | --- |
| 本地路径 | `D:\Code\AI工作区\idea-api-radar` |
| 目标仓库 | https://github.com/sangthian/idea-api-radar （origin，SSH key 已认证 sangthian） |
| 上游仓库 | `upstream` = https://github.com/lixidong/idea-api-radar（原项目） |
| 目标 IDE | IntelliJ IDEA 2023.3.2（portable：`C:\portapps\intellij-idea-community-portable\app`，build IC-233.13135.103） |
| 业务侧环境 | 用户真实环境：**JDK 8 + Spring Boot 2.x（Spring 5.3）**，主要用 RestTemplate，Postman 为主 |
| 版本 tags | `v0.1.3`、`v0.2.0`、`v0.2.1`、`v0.2.2`、`v0.2.3`、`v0.2.4` |

## 2. 构建与安装（当前唯一可用方式）

本机网络下载 IDEA 平台包很慢且会截断，**统一用本地 IDE 作为编译平台**：

```powershell
$env:JAVA_HOME="C:\Program Files\Java\jdk-17"
$env:GRADLE_USER_HOME="D:\Code\AI工作区\idea-api-radar\.gradle-home"
cd "D:\Code\AI工作区\idea-api-radar"
.\gradlew.bat :plugin:buildPlugin -PplatformLocalPath=C:/portapps/intellij-idea-community-portable/app --console=plain
```

产物：`plugin/build/distributions/api-radar-<version>.zip`

安装：IDEA → Settings → Plugins → 卸载旧版 → ⚙ → Install Plugin from Disk → 选 zip → 重启。

要点：

- 构建 JDK 17；`gradle.properties` 里 `platformLocalPath` 留空（用 `-P` 传入，避免把本机路径提交进仓库）
- `.gradle-home/` 是工作区内的 Gradle 缓存（已 gitignore），Gradle 8.7 发行版已 seed 好
- 若 Gradle wrapper 需要重下：用 curl 从腾讯镜像下载后放进 `.gradle-home/wrapper/dists/...`

## 3. 已完成的功能

### 3.1 agent（`agent/`，Java 8 字节码）

- 通过 ByteBuddy 动态 attach 到目标 JVM，TCP(7777, loopback) 上报事件
- 支持：
  - **RestTemplate**：拦截 `doExecute`，注入 `ClientHttpRequestInterceptor`；**Spring 5.3 / 6.x 均实测通过**
  - **Apache HttpClient 4**：实测通过
  - Apache HttpClient 5：代码已接，未端到端验证
  - OkHttp：**当前采集不到（待修）**
  - JDK HttpClient：**当前采集不到**（bootstrap 类加载器限制，需 `--add-reads/--add-opens`，待决策）
- 关键修复（历史）：
  - agent 从 Java 11 改为 `--release 8`，否则 JDK 8 目标 `UnsupportedClassVersionError`
  - RestTemplate 不再包 `BufferingClientHttpRequestFactory`（会双层拦截导致每个请求上报 2 次）
  - Spring 5 兼容：`HttpStatusCode` 不存在时回退 `HttpStatus`
  - JDK 8 attach 的 `AgentLoadException("0")` 视为成功（agent 实际已加载）

### 3.2 plugin（`plugin/`，Kotlin 1.9.24，IDEA 2023.3.2）

- Tool Window：请求列表 + 详情（请求/响应 Headers 表格、Body、错误）
- 过滤：搜索（URL/Method/Status）、仅错误、仅慢请求、URL includes/excludes、暂停采集（**paused 不跨重启持久化**）
- 自动 Attach：
  - Run/Debug 启动时自动注入（`ExecutionListener.processStarted` + PID）
  - 按“最后 Attach 的主类”监视新 PID，应用重启自动重连
  - 手动：Tools 菜单或工具栏 Attach 按钮；列表自动过滤 IDEA 的 Maven server / Kotlin daemon / Gradle daemon / JPS
- 复制：请求列表右键复制请求 Headers；Headers 表右键复制值/名称值/全部；Body 右键复制选中/全部
- 导出：HAR、**Postman Collection v2.1（单层平铺、Collection 名固定 "API Radar"、只含 URL/headers/请求体、不含响应体）**
- Body 区：只读 Editor 渲染，**JSON 语法高亮 + 折叠**，搜索高亮取 IDE 配色方案（0.2.4）
- 汉化：`ApiRadarBundle` + `messages/ApiRadarBundle{,_en,_zh_CN}.properties`，跟随 IDE 语言；Attach/Headers/Body/URL/JSON/HAR/Postman 等保留英文

## 4. 验证与测试资产（均在 `harness/`，已 gitignore）

| 文件 | 用途 |
| --- | --- |
| `Probe.java` | 模拟插件 TCP 端，收事件写 jsonl |
| `Target.java` | 4 种客户端靶场（本地 HTTP server） |
| `Attacher.java` | 动态 attach（含 JDK8 "0" 容错） |
| `VmList.java` | 打印 JVM displayName |
| `TestPostmanExport.java` | 用真实 exporter 生成 Collection 校验 JSON |
| `TestBundle.java` | 校验中英文资源包 |
| `run-test.ps1` / `run-spring5.ps1` | 端到端拦截验证 |
| `maven-settings.xml` | Maven 指向中央仓库（本机默认 aliyun 镜像不可用） |
| `libs/`、`libs-spring5/` | 测试依赖 jar |

测试工程：`examples/spring-boot-resttemplate-test/`（Spring Boot 2.7.18，Java 8 编译）

- `/trigger/get`、`/trigger/post`
- `/trigger/get-params?keyword=&page=&size=`（查询参数）
- `/trigger/get-path/{id}`（路径参数）
- `/trigger/post-auth?source=`（Bearer + X-Api-Key + X-Trace-Id）
- `/trigger/post-form?username=`（Basic Auth + 表单）
- mock 端：`/mock/hello`、`/mock/echo`、`/mock/search`、`/mock/users/{id}`、`/mock/secure`

实测（JDK 8 + Spring 5.3 + agent 0.2.4）：以上出站请求全部被采集，headers/body 完整。

## 5. 已知问题 / 待办（按优先级）

1. **OkHttp 采集不到** —— 需调试 `Builder.build()` Advice 是否触发、注入列表是否只读
2. **JDK HttpClient 采集不到** —— bootstrap 类加载器，需要 Boot-Class-Path + `--add-reads`，可靠性差，考虑降级为“不支持”
3. **Apache HttpClient 5 未实测**
4. **事件无 PID/主类** —— 多应用 attach 会混流；建议协议加 `pid`/`mainClass`，UI 支持按进程过滤
5. **事件不持久化** —— 重启 IDEA/清空即丢；建议落盘 `.jsonl` + 会话保存
6. **Postman 导入即新建 Collection**（Postman 行为）；插件暂不支持“合并到已有 json”
7. 端口 7777 被占用时无随机端口兜底
8. 无单测/CI；exporter 目前靠 `Harness` 手工验证

## 6. 排障经验（重要）

- 没记录先查三件事：① 工具窗是否先打开 ② 是否 Attach 到正确进程（列表里应只有业务进程）③ **是否处于暂停采集**（工具栏 PAUSED 角标）
- 日志：`Help → Show Log in Explorer` 里的 `idea.log`，关键字 `AutoAttachService` / `Attaching agent` / `agent connected` / `AgentAttachService`
- 诊断脚本：`scripts/diagnose-api-radar.ps1`（端口、连接、Java 进程、idea.log）
- 本机 PowerShell 是 5.1：**脚本里不要写中文（会乱码），用 ASCII**；`Set-Content -Encoding UTF8` 会写 BOM
- Maven 构建示例工程需 `-s harness/maven-settings.xml`
- 示例工程改 `java.version` 后必须 `mvn clean package`，否则 `target/classes` 残留旧字节码

## 7. 用户偏好（沟通/交付）

- 中文沟通；先给方案/分析，确认后再写代码
- 版本按特性递增（0.2.x），每次交付给 zip 路径 + tag
- 关注“是否真的能拦截”，要求实测而非推断
- 主要用 RestTemplate + Postman；深色主题
