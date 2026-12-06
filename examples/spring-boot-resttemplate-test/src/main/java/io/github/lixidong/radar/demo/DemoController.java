package io.github.lixidong.radar.demo;

import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestTemplate;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 验证用 Controller：
 * <ul>
 *   <li>入站请求（浏览器/Postman 调本工程）——API Radar 不采集</li>
 *   <li>出站请求（本工程用 RestTemplate 调外部/本机接口）——API Radar 采集</li>
 * </ul>
 *
 * 为了不依赖外网，默认让 RestTemplate 调用本服务自己的 /mock/** 接口；
 * /trigger/external 走真实外网（httpbin.org），可选。
 *
 * <p>示例覆盖：GET 查询参数、GET 路径参数、POST JSON + 鉴权头、POST 表单 + Basic Auth。
 */
@RestController
public class DemoController {

    private static final String BASE = "http://127.0.0.1:8080";

    private final RestTemplate restTemplate = new RestTemplate();

    // ===== 被调用的“外部接口” =====

    @GetMapping("/mock/hello")
    public Map<String, Object> mockHello(@RequestParam(defaultValue = "world") String name) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("message", "hello " + name);
        body.put("from", "mock-server");
        return body;
    }

    @PostMapping("/mock/echo")
    public Map<String, Object> mockEcho(@RequestBody(required = false) String body) {
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("echo", body);
        resp.put("from", "mock-server");
        return resp;
    }

    /** 模拟“搜索接口”，回显查询参数。 */
    @GetMapping("/mock/search")
    public Map<String, Object> mockSearch(@RequestParam(required = false) String keyword,
                                          @RequestParam(defaultValue = "1") int page,
                                          @RequestParam(defaultValue = "10") int size) {
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("keyword", keyword);
        resp.put("page", page);
        resp.put("size", size);
        resp.put("from", "mock-server");
        return resp;
    }

    /** 模拟“用户详情接口”，回显路径参数。 */
    @GetMapping("/mock/users/{id}")
    public Map<String, Object> mockUser(@PathVariable String id) {
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("id", id);
        resp.put("name", "user-" + id);
        resp.put("from", "mock-server");
        return resp;
    }

    /** 模拟“需要鉴权”的接口，回显收到的鉴权头与请求体。 */
    @PostMapping("/mock/secure")
    public Map<String, Object> mockSecure(@RequestParam(required = false) String source,
                                          @RequestHeader(value = "Authorization", required = false) String authorization,
                                          @RequestHeader(value = "X-Api-Key", required = false) String apiKey,
                                          @RequestHeader(value = "X-Trace-Id", required = false) String traceId,
                                          @RequestBody(required = false) String body) {
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("source", source);
        resp.put("authorization", authorization);
        resp.put("apiKey", apiKey);
        resp.put("traceId", traceId);
        resp.put("body", body);
        resp.put("from", "mock-server");
        return resp;
    }

    // ===== 触发 RestTemplate 出站请求的入口 =====

    /** 基础 GET：RestTemplate 调 /mock/hello。 */
    @GetMapping("/trigger/get")
    public String triggerGet() {
        return restTemplate.getForObject(BASE + "/mock/hello?from=resttemplate-get", String.class);
    }

    /**
     * 带查询参数的 GET：keyword / page / size 通过 URI 模板传入，
     * API Radar 里应能看到完整 URL 与 query 参数。
     */
    @GetMapping("/trigger/get-params")
    public String triggerGetWithParams(@RequestParam(defaultValue = "radar") String keyword,
                                       @RequestParam(defaultValue = "2") int page,
                                       @RequestParam(defaultValue = "20") int size) {
        String url = BASE + "/mock/search?keyword={keyword}&page={page}&size={size}&from=get-params";
        HttpHeaders headers = new HttpHeaders();
        headers.set("Accept", "application/json");
        headers.set("X-Trace-Id", "trace-get-" + page);
        HttpEntity<Void> entity = new HttpEntity<>(headers);
        return restTemplate.exchange(url, HttpMethod.GET, entity, String.class, keyword, page, size).getBody();
    }

    /**
     * 带路径参数的 GET：/mock/users/{id}，演示 path variable 采集。
     */
    @GetMapping("/trigger/get-path/{id}")
    public String triggerGetWithPath(@PathVariable String id) {
        String url = BASE + "/mock/users/{id}?from=get-path";
        HttpHeaders headers = new HttpHeaders();
        headers.set("X-Trace-Id", "trace-path-" + id);
        HttpEntity<Void> entity = new HttpEntity<>(headers);
        return restTemplate.exchange(url, HttpMethod.GET, entity, String.class, id).getBody();
    }

    /** 基础 POST：JSON body。 */
    @PostMapping("/trigger/post")
    public String triggerPost() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<String> entity = new HttpEntity<>("{\"from\":\"resttemplate-post\"}", headers);
        return restTemplate.postForObject(BASE + "/mock/echo", entity, String.class);
    }

    /**
     * 带鉴权头的 POST：Authorization / X-Api-Key / X-Trace-Id + JSON body。
     * API Radar 里应能看到这些请求头与请求体。
     */
    @PostMapping("/trigger/post-auth")
    public String triggerPostWithAuth(@RequestParam(defaultValue = "demo") String source) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Authorization", "Bearer demo-token-123456");
        headers.set("X-Api-Key", "ak-demo-abcdef");
        headers.set("X-Trace-Id", "trace-auth-" + System.currentTimeMillis());
        String body = "{\"name\":\"api-radar\",\"source\":\"" + source + "\"}";
        HttpEntity<String> entity = new HttpEntity<>(body, headers);
        return restTemplate.exchange(
                BASE + "/mock/secure?source={source}", HttpMethod.POST, entity, String.class, source
        ).getBody();
    }

    /**
     * 带 Basic Auth + 表单参数的 POST（application/x-www-form-urlencoded）。
     */
    @PostMapping("/trigger/post-form")
    public String triggerPostForm(@RequestParam(defaultValue = "alice") String username) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);
        headers.setBasicAuth("demo-user", "demo-password");
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("username", username);
        form.add("action", "login");
        form.add("remember", "true");
        HttpEntity<MultiValueMap<String, String>> entity = new HttpEntity<>(form, headers);
        return restTemplate.exchange(
                BASE + "/mock/secure?source=post-form", HttpMethod.POST, entity, String.class
        ).getBody();
    }

    /** 可选：调用真实外网接口（需要能访问 httpbin.org）。 */
    @GetMapping("/trigger/external")
    public String triggerExternal() {
        return restTemplate.getForObject("https://httpbin.org/get?from=radar-demo", String.class);
    }
}
