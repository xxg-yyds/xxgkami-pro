package org.xxg.backend.backend.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import org.xxg.backend.backend.exception.LicenseRequiredException;
import org.xxg.backend.backend.util.XxgkamiLicenseCrypto;

import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class LicenseService {

    public static final String LICENSE_DENIED_MESSAGE =
            "当前系统未授权，请前往 authorize.xxgkami.com 进行免费授权";

    public static final String KEY_VALID = "license.valid";
    public static final String KEY_CODE = "license.code";
    public static final String KEY_SERVER_IP = "license.server_ip";
    public static final String KEY_EXPIRES_AT = "license.expires_at";
    public static final String KEY_MESSAGE = "license.message";
    public static final String KEY_USERNAME = "license.username";
    public static final String KEY_VERIFIED_AT = "license.verified_at";
    public static final String KEY_LAST_REMOTE_CHECK = "license.last_remote_check";

    private static final Logger log = LoggerFactory.getLogger(LicenseService.class);

    private final SettingsService settingsService;
    private final RestTemplate restTemplate = new RestTemplate();
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Value("${xxgkami.license.api-base:https://xxg-backend.xxgkami.com}")
    private String apiBase;

    @Value("${xxgkami.license.aes-key-hex:ecd63a84fba26da8d4de9c29bf654eff2aa3806104aeea458e11fce84ba49a07}")
    private String aesKeyHex;

    @Value("${xxgkami.license.rsa-public-key-pem:-----BEGIN PUBLIC KEY-----\\nMIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEAq3/In2LrHyxmq0Vxx486\\n5kjGRDZmXK1Mr63eGQeGAlLAtH3VUkM9JhzQCauleluMEJqb2KycExg51MU4EADQ\\ni6I7N4QzCP8DujdZhMd0V3W8sx7hRwL6im6BVuwySuAxBBYN7kCkCzHXoYSmw6EE\\noJ4IBK6Hx/W7JWFdw8CwgUeD3YS+uhHLEtBy9oHZ1kyyU+1svDFfalycPZT0ijXQ\\nh9T0sPKEoHjlDgYf6XdMb7B7wWt/CNSEv17MB3zO51T5QJPvjsdOiLHWm18k4i84\\nYh72Y3hTnkYSjCAjnFQNPIbpgNUV4lR8gXpnc8AAc0Ms0cULBbN8jdUYbTXF6N3A\\nJwIDAQAB\\n-----END PUBLIC KEY-----}")
    private String rsaPublicKeyPem;

    @Value("${xxgkami.license.timestamp-skew-seconds:300}")
    private int timestampSkewSeconds;

    public LicenseService(SettingsService settingsService) {
        this.settingsService = settingsService;
    }

    public Map<String, Object> getStatus() {
        Map<String, Object> status = new LinkedHashMap<>();
        boolean valid = isValid();
        status.put("valid", valid);
        status.put("serverIp", settingsService.getSetting(KEY_SERVER_IP));
        status.put("expiresAt", settingsService.getSetting(KEY_EXPIRES_AT));
        status.put("message", settingsService.getSetting(KEY_MESSAGE));
        status.put("username", settingsService.getSetting(KEY_USERNAME));
        status.put("verifiedAt", settingsService.getSetting(KEY_VERIFIED_AT));
        status.put("lastRemoteCheck", settingsService.getSetting(KEY_LAST_REMOTE_CHECK));
        status.put("codeMasked", maskCode(settingsService.getSetting(KEY_CODE)));
        status.put("requiresLicense", true);
        if (!valid) {
            String message = settingsService.getSetting(KEY_MESSAGE);
            status.put("deniedMessage", message != null && !message.isBlank()
                    ? message
                    : LICENSE_DENIED_MESSAGE);
        }
        return status;
    }

    public boolean isValid() {
        String valid = settingsService.getSetting(KEY_VALID);
        if (!"true".equalsIgnoreCase(valid)) {
            return false;
        }
        String expiresAt = settingsService.getSetting(KEY_EXPIRES_AT);
        if (expiresAt != null && !expiresAt.isBlank()) {
            try {
                if (Instant.parse(expiresAt).isBefore(Instant.now())) {
                    if ("true".equalsIgnoreCase(settingsService.getSetting(KEY_VALID))) {
                        invalidateLicense(LICENSE_DENIED_MESSAGE);
                    }
                    return false;
                }
            } catch (Exception ignored) {
            }
        }
        return true;
    }

    public void requireValidLicense() {
        if (!isValid()) {
            throw new LicenseRequiredException(LICENSE_DENIED_MESSAGE);
        }
    }

    public void invalidateLicense(String message) {
        Map<String, String> updates = new HashMap<>();
        updates.put(KEY_VALID, "false");
        if (message != null && !message.isBlank()) {
            updates.put(KEY_MESSAGE, message);
        }
        settingsService.saveSettings(updates);
    }

    public void scheduledRemoteCheck() {
        String code = settingsService.getSetting(KEY_CODE);
        String serverIp = settingsService.getSetting(KEY_SERVER_IP);
        if (code == null || code.isBlank() || serverIp == null || serverIp.isBlank()) {
            if ("true".equalsIgnoreCase(settingsService.getSetting(KEY_VALID))) {
                invalidateLicense(LICENSE_DENIED_MESSAGE);
                log.warn("定时授权检查：未配置授权码或服务器 IP，已停用卡密功能");
            }
            touchLastRemoteCheck();
            return;
        }

        try {
            Map<String, Object> result = verifyRemote(serverIp, code, null, "private-check");
            boolean remoteValid = Boolean.TRUE.equals(result.get("valid"));
            if (!remoteValid) {
                log.warn("定时授权检查：远程校验未通过，已停用卡密功能");
            } else {
                log.info("定时授权检查：授权有效");
            }
        } catch (Exception e) {
            log.warn("定时授权检查：远程请求失败，保留本地授权状态（{}）", e.getMessage());
        } finally {
            touchLastRemoteCheck();
        }
    }

    private void touchLastRemoteCheck() {
        settingsService.saveSettings(Map.of(KEY_LAST_REMOTE_CHECK, Instant.now().toString()));
    }

    public Map<String, Object> persistFromClient(Map<String, Object> payload) {
        Map<String, String> updates = new HashMap<>();
        updates.put(KEY_VALID, String.valueOf(parseValidFlag(payload.get("valid"))));
        if (payload.get("code") != null) {
            updates.put(KEY_CODE, String.valueOf(payload.get("code")));
        }
        if (payload.get("serverIp") != null) {
            updates.put(KEY_SERVER_IP, String.valueOf(payload.get("serverIp")));
        }
        if (payload.get("expiresAt") != null) {
            updates.put(KEY_EXPIRES_AT, String.valueOf(payload.get("expiresAt")));
        }
        if (payload.get("message") != null) {
            updates.put(KEY_MESSAGE, String.valueOf(payload.get("message")));
        }
        if (payload.get("username") != null) {
            updates.put(KEY_USERNAME, String.valueOf(payload.get("username")));
        }
        updates.put(KEY_VERIFIED_AT, payload.get("verifiedAt") != null
                ? String.valueOf(payload.get("verifiedAt"))
                : Instant.now().toString());
        settingsService.saveSettings(updates);
        return getStatus();
    }

    public Map<String, Object> verifyRemote(String serverIp, String code, String token, String mode) throws Exception {
        String path = "private-check".equalsIgnoreCase(mode)
                ? "/api/open/private-check"
                : "/api/open/verify";
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("server_ip", serverIp);
        req.put("code", code);
        req.put("time", System.currentTimeMillis() / 1000);
        if (!"private-check".equalsIgnoreCase(mode)) {
            if (token == null || token.isBlank()) {
                throw new IllegalArgumentException("verify 模式需要 API Token");
            }
            req.put("token", token);
        }

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<Map> response = restTemplate.postForEntity(
                apiBase + path,
                new HttpEntity<>(req, headers),
                Map.class
        );
        Map body = response.getBody();
        if (body == null) {
            throw new IllegalStateException("授权接口无响应");
        }
        String pem = rsaPublicKeyPem.replace("\\n", "\n");
        JsonNode decrypted = XxgkamiLicenseCrypto.decryptApiResponse(body, aesKeyHex, pem, timestampSkewSeconds);
        Map<String, Object> result = objectMapper.convertValue(decrypted, Map.class);
        persistFromClient(Map.of(
                "valid", Boolean.TRUE.equals(result.get("valid")),
                "code", code,
                "serverIp", serverIp,
                "expiresAt", result.get("expires_at"),
                "message", result.get("message"),
                "username", result.get("username"),
                "verifiedAt", Instant.now().toString()
        ));
        result.put("status", getStatus());
        return result;
    }

    public Map<String, Object> clearLicense() {
        Map<String, String> updates = new HashMap<>();
        updates.put(KEY_VALID, "false");
        updates.put(KEY_CODE, "");
        updates.put(KEY_SERVER_IP, "");
        updates.put(KEY_EXPIRES_AT, "");
        updates.put(KEY_MESSAGE, "已解绑");
        updates.put(KEY_USERNAME, "");
        updates.put(KEY_VERIFIED_AT, "");
        updates.put(KEY_LAST_REMOTE_CHECK, "");
        settingsService.saveSettings(updates);
        return getStatus();
    }

    private static String maskCode(String code) {
        if (code == null || code.length() < 8) return code;
        return code.substring(0, 4) + "-****-****-" + code.substring(code.length() - 4);
    }

    private static boolean parseValidFlag(Object value) {
        if (value == null) {
            return false;
        }
        if (value instanceof Boolean bool) {
            return bool;
        }
        if (value instanceof Number number) {
            return number.intValue() != 0;
        }
        String text = String.valueOf(value).trim();
        return "true".equalsIgnoreCase(text) || "1".equals(text);
    }
}
