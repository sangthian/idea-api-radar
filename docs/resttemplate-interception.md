# RestTemplate 拦截：代码分析与修复记录

## 1. 拦截点：为什么 `doExecute` 可行

Spring 的 `RestTemplate` 所有公开 API（`getForObject` / `postForObject` / `exchange` / `execute` …）
最终都会汇聚到同一个受保护方法：

```java
protected <T> T doExecute(URI url, HttpMethod method,
                          RequestCallback requestCallback,
                          ResponseExtractor<T> responseExtractor)
```

因此 agent 只需要用 ByteBuddy 在 `org.springframework.web.client.RestTemplate#doExecute` 的
**方法入口**插一段 Advice，就能覆盖所有 RestTemplate 调用，且与业务调用的是哪个便捷方法无关。

Advice 只做一件事：`RestTemplateInstrumenter.ensureInjected(this)`，即往当前 RestTemplate 实例的
`interceptors` 列表里塞一个 `ClientHttpRequestInterceptor` 动态代理（`RadarInterceptorFactory`）。
之后 Spring 自己会驱动这个拦截器，采集 method / URL / 请求头 / 请求体 / 状态码 / 响应头 / 响应体 / 耗时。

## 2. 修复的两个真实缺陷

### 2.1 同一请求被上报两次

原实现除了注入 interceptor，还把 `requestFactory` 替换成
`BufferingClientHttpRequestFactory`，目的是让 response body 可重复读。

问题在于 `RestTemplate` 继承的 `InterceptingHttpAccessor#getRequestFactory()` 会在
`interceptors` 非空时**动态**再包一层 `InterceptingClientHttpRequestFactory`：

```
getRequestFactory()
  └─ InterceptingClientHttpRequestFactory(
         BufferingClientHttpRequestFactory(
             InterceptingClientHttpRequestFactory(原始 factory, [我们的拦截器])),
         [我们的拦截器])
```

于是同一个请求会走两遍我们的拦截器，产生两条事件。

**修复**：不再替换 `requestFactory`。拦截器本身已经把 response body 整段读入内存，
并用动态代理重写了 `getBody()`（每次返回新的 `ByteArrayInputStream`），业务侧照样能读，
不需要再包一层 Buffering。

另外增加幂等保护：注入前先检查 `interceptors` 里是否已有 `toString()` 为
`RadarClientHttpRequestInterceptor` 的代理，避免重复注入。

### 2.2 Spring 5 无法注入

原代码硬编码加载 `org.springframework.http.HttpStatusCode`——这是 Spring 6 才有的类型；
Spring 5 的 `getStatusCode()` 返回 `HttpStatus` 枚举，类加载直接失败，导致拦截器创建失败。

**修复**：先尝试 `HttpStatusCode`，找不到则回退 `HttpStatus`，两者都有 `public int value()`：

```java
Class<?> statusCodeCls;
try {
    statusCodeCls = cl.loadClass("org.springframework.http.HttpStatusCode"); // Spring 6
} catch (ClassNotFoundException spring5) {
    statusCodeCls = cl.loadClass("org.springframework.http.HttpStatus");     // Spring 5
}
statusCodeValue = statusCodeCls.getMethod("value");
```

## 3. 验证结果

用本地靶场（`harness/`）动态 attach agent，目标进程内用 `RestTemplate` 发 GET + POST：

| 环境 | 请求 | 采集结果 |
| --- | --- | --- |
| Spring 6.1.14 + JDK 17 | GET `/hello` | 1 条，200，响应体 `hello-world` |
| Spring 6.1.14 + JDK 17 | POST `/echo` | 1 条，201，请求体/响应体均存在 |
| Spring 5.3.39 + JDK 17 | GET `/hello` | 1 条，200 |
| Spring 5.3.39 + JDK 17 | POST `/echo` | 1 条，201，请求体/响应体均存在 |
| Spring Boot 2.7.18（Spring 5.3）+ JDK 8 | GET `/mock/hello` | 1 条，200，响应体存在 |
| Spring Boot 2.7.18（Spring 5.3）+ JDK 8 | POST `/mock/echo` | 1 条，200，请求体/响应体均存在 |

修复前 Spring 6 每个请求产生 2 条事件；修复后每个请求稳定 1 条。
最后一组是真实 Spring Boot 工程（`examples/spring-boot-resttemplate-test`）在 JDK 8 上跑出来的结果。

## 3.1 JDK 8 目标进程的 Attach 兼容

用 JDK 9+ 的 IDEA（JBR 17）去 attach JDK 8 进程时，`VirtualMachine.loadAgent` 会抛
`AgentLoadException: 0`——但 agent 实际上**已经加载成功**，这是 JDK 8 与新版 attach 客户端
返回码协议不一致导致的误报。

插件里已经对这种情况做了容错：捕获到 message 为 `"0"` 的 `AgentLoadException` 时视为成功，
避免弹出「Attach 失败」而实际功能正常。见
[AgentAttachService.kt](../plugin/src/main/kotlin/io/github/lixidong/apiradar/plugin/service/AgentAttachService.kt)。

## 4. 已知限制

1. **响应体会整体读入内存**：超过 `skipBodyOverBytes` 的响应只记录元数据，不读 body；
   大文件下载场景建议开启该阈值。
2. **只拦截标准 `RestTemplate`**：如果业务自己继承 `RestTemplate` 并重写 `doExecute` 而不调用 super，
   则不会被拦截（正常用法不会这样）。
3. **目标 JVM 需 JDK 8+**：agent 字节码版本为 8（JDK 8 + Spring Boot 2.x 已实测）。
4. `RestTemplate` 实例在 attach 之前已经创建也没关系：`doExecute` 的 Advice 在类级别生效，
   下一次调用时仍会触发懒注入。
