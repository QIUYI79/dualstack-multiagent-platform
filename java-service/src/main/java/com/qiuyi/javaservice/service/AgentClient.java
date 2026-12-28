package com.qiuyi.javaservice.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;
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

    public Map<String, Object> ingest(Long tenantId, MultipartFile file) {
        try {
            String filename = file.getOriginalFilename();
            String signBody = mapper.writeValueAsString(new TreeMap<>(Map.of(
                    "tenant_id", tenantId, "filename", filename)));
            String boundary = "----dualstack" + UUID.randomUUID();
            byte[] head = ("--" + boundary + "\r\n"
                    + "Content-Disposition: form-data; name=\"tenant_id\"\r\n\r\n"
                    + tenantId + "\r\n"
                    + "--" + boundary + "\r\n"
                    + "Content-Disposition: form-data; name=\"file\"; filename=\""
                    + filename + "\"\r\n"
                    + "Content-Type: application/octet-stream\r\n\r\n")
                    .getBytes(StandardCharsets.UTF_8);
            byte[] tail = ("\r\n--" + boundary + "--\r\n")
                    .getBytes(StandardCharsets.UTF_8);
            byte[] fileBytes = file.getBytes();
            byte[] body = new byte[head.length + fileBytes.length + tail.length];
            System.arraycopy(head, 0, body, 0, head.length);
            System.arraycopy(fileBytes, 0, body, head.length, fileBytes.length);
            System.arraycopy(tail, 0, body, head.length + fileBytes.length, tail.length);
            HttpRequest req = HttpRequest.newBuilder(URI.create(baseUrl + "/v1/kb/documents"))
                    .timeout(Duration.ofSeconds(90))
                    .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                    .header("X-Sign", sign(signBody))
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                    .build();
            HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() != 200) {
                throw new IllegalStateException("agent 调用失败: " + resp.statusCode());
            }
            return mapper.readValue(resp.body(), Map.class);
        } catch (Exception e) {
            throw new IllegalStateException("agent 调用失败", e);
        }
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