package com.qiuyi.javaservice.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

@Component
public class AgentClient {

    @Value("${app.agent.base-url:http://127.0.0.1:8000}")
    private String baseUrl;

    @Value("${app.agent.internal-secret:dev-internal-secret}")
    private String secret;

    private final ObjectMapper mapper = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(5)).build();

    public Map<String, Object> chat(String question, Long tenantId, Long userId) {
        return post("/v1/agent/chat", Map.of(
                "question", question, "tenant_id", tenantId, "user_id", userId));
    }

    public Map<String, Object> ingest(Long tenantId, String title, String text) {
        return post("/v1/kb/documents", Map.of(
                "tenant_id", tenantId, "title", title, "text", text));
    }

    private Map<String, Object> post(String path, Map<String, Object> payload) {
        try {
            String body = mapper.writeValueAsString(new TreeMap<>(payload));
            String traceId = UUID.randomUUID().toString();
            HttpRequest req = HttpRequest.newBuilder(URI.create(baseUrl + path))
                    .timeout(Duration.ofSeconds(90))
                    .header("Content-Type", "application/json")
                    .header("X-Sign", sign(body))
                    .header("X-Trace-Id", traceId)
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() != 200) {
                throw new IllegalStateException("agent 调用失败: " + resp.statusCode());
            }
            Map<String, Object> result = mapper.readValue(resp.body(), Map.class);
            result.put("traceId", traceId);
            return result;
        } catch (Exception e) {
            throw new IllegalStateException("agent 调用失败", e);
        }
    }

    private String sign(String body) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
    }
}