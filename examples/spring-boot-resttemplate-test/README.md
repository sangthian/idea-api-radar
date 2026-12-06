# API Radar 验证用 Spring Boot 工程

一个最小的 Spring Boot 2.7（Spring 5.3）工程，用来验证 API Radar 对 `RestTemplate` 的拦截。

## 它做什么

| 接口 | 作用 | API Radar 是否采集 |
| --- | --- | --- |
| `GET /mock/hello` | 模拟“外部接口”，返回 JSON | 否（入站请求） |
| `POST /mock/echo` | 模拟“外部接口”，回显请求体 | 否（入站请求） |
| `GET /mock/search` | 模拟“搜索接口”，回显 query 参数 | 否（入站请求） |
| `GET /mock/users/{id}` | 模拟“用户详情”，回显 path 参数 | 否（入站请求） |
| `POST /mock/secure` | 模拟“需要鉴权”的接口，回显鉴权头与 body | 否（入站请求） |
| `GET /trigger/get` | 内部用 RestTemplate 调 `/mock/hello` | ✅ |
| `GET /trigger/get-params?keyword=&page=&size=` | 带**查询参数**的 GET（URI 模板） | ✅ |
| `GET /trigger/get-path/{id}` | 带**路径参数**的 GET | ✅ |
| `POST /trigger/post` | JSON body 的 POST | ✅ |
| `POST /trigger/post-auth?source=` | 带 `Authorization` / `X-Api-Key` / `X-Trace-Id` 的 POST | ✅（可看到鉴权头） |
| `POST /trigger/post-form?username=` | **Basic Auth** + `application/x-www-form-urlencoded` 表单 POST | ✅ |
| `GET /trigger/external` | 用 RestTemplate 调 `https://httpbin.org/get`（需外网） | ✅ |

> 默认调用本机自己的 `/mock/**`，所以不需要外网也能验证。

## 运行

要求：**JDK 8+**、Maven 3.6+（本项目按 Java 8 字节码编译，已在 1.8.0_271 上验证通过）。

```bash
cd examples/spring-boot-resttemplate-test
mvn -DskipTests package
java -jar target/radar-demo-1.0.0.jar
```

或在 IDEA 里直接运行 `RadarDemoApplication`。

> 注意：改动 `pom.xml` 的 `java.version` 后要执行 `mvn clean package`，
> 否则 `target/classes` 里可能残留旧版本字节码。

## 验证步骤

1. **先打开** IDEA 底部的 `API Radar` 工具窗（顺序很重要：窗口没打开时，到达的事件不会被保存）。
2. 菜单 `Tools → Attach API Radar`，选择 `RadarDemoApplication` 那个进程。
   - 面板右上角应显示 `Port: 7777`。
   - 应用控制台应出现 `[API Radar] agent started`。
3. 浏览器或 curl 访问：

   ```bash
   # 基础 GET / POST
   curl http://127.0.0.1:8080/trigger/get
   curl -X POST http://127.0.0.1:8080/trigger/post

   # 带查询参数的 GET
   curl "http://127.0.0.1:8080/trigger/get-params?keyword=hello&page=3&size=50"

   # 带路径参数的 GET
   curl http://127.0.0.1:8080/trigger/get-path/42

   # 带鉴权头的 POST（Authorization / X-Api-Key / X-Trace-Id）
   curl -X POST "http://127.0.0.1:8080/trigger/post-auth?source=curl"

   # Basic Auth + 表单 POST
   curl -X POST "http://127.0.0.1:8080/trigger/post-form?username=bob"
   ```

4. 面板里应出现对应条数的 `RestTemplate` 事件（例如 `get-params` 会显示完整 query，`post-auth` 能看到 `Authorization: Bearer ...` 和 `X-Api-Key`）。
5. 点开事件可看到请求头、请求体、响应头、响应体；右键可复制 Headers / cURL / 导出 HAR 或 Postman Collection。

## 看不到效果时按顺序排查

1. **工具窗是否在触发请求之前就打开了？** 事件只推给已注册的监听者，窗口没开时的事件会丢。
2. **Attach 的是不是 Spring Boot 进程？** 选错成 IDEA 或 Maven 进程不会有任何数据。
3. **插件是不是最新包？** Spring 5 的兼容修复在 `api-radar-0.2.4.zip` 里，旧包在 Spring 5 下完全抓不到。另外检查工具栏的暂停采集是否被按下（暂停时 agent 会直接放行，不采集）。
4. **目标 JDK 是否 ≥ 8？** Agent 字节码是 Java 8；用 JDK 8 的旧插件包会报 `UnsupportedClassVersionError`，重装最新插件即可。
5. **端口 7777 是否被占用？** 面板显示 `Port: 0` 或没显示端口，说明监听失败（换个进程或重启 IDEA）。
6. **是不是走了不支持的客户端？** 只有 RestTemplate / Apache HttpClient 4/5 / OkHttp / JDK HttpClient 会被采集；Feign 默认的 `HttpURLConnection`、WebClient 不会。
7. **看应用控制台**：出现 `[API Radar] interceptor injected into RestTemplate@...` 说明注入成功；出现 `inject interceptor failed` 会把原因打出来。
