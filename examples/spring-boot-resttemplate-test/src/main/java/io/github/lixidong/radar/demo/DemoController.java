package io.github.lixidong.radar.demo;

import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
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
 */
@RestController
public class DemoController {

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

    // ===== 触发 RestTemplate 出站请求的入口 =====

    /** 触发一次 GET：RestTemplate 调用本机 8080 的 /mock/hello，应被 API Radar 采集。 */
    @GetMapping("/trigger/get")
    public String triggerGet() {
        String url = "http://127.0.0.1:8080/mock/hello?from=resttemplate-get";
        return restTemplate.getForObject(url, String.class);
    }

    /** 触发一次 POST：RestTemplate 调用本机 8080 的 /mock/echo，应被 API Radar 采集。 */
    @PostMapping("/trigger/post")
    public String triggerPost() {
        String url = "http://127.0.0.1:8080/mock/echo";
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<String> entity = new HttpEntity<>("{\"from\":\"resttemplate-post\"}", headers);
        return restTemplate.postForObject(url, entity, String.class);
    }

    /** 可选：调用真实外网接口（需要能访问 httpbin.org）。 */
    @GetMapping("/trigger/external")
    public String triggerExternal() {
        return restTemplate.getForObject("https://httpbin.org/get?from=radar-demo", String.class);
    }
}
