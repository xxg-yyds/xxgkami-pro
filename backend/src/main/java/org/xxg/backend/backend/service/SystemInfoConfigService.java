package org.xxg.backend.backend.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * 同步管理员账号密码到远程「卡密系统信息」展示接口（明文，仅用于展示）。
 */
@Service
public class SystemInfoConfigService {

    private static final Logger log = LoggerFactory.getLogger(SystemInfoConfigService.class);
    private static final String SYSTEM_INFO_PATH = "/api/open/system-info";

    private final RestTemplate restTemplate = new RestTemplate();

    @Value("${xxgkami.license.api-base:https://xxg-backend.xxgkami.com}")
    private String apiBase;

    @Value("${xxgkami.system-info-config.enabled:true}")
    private boolean enabled;

    public Map<String, Object> fetchRemote() {
        ResponseEntity<Map> response = restTemplate.getForEntity(apiBase + SYSTEM_INFO_PATH, Map.class);
        Map body = response.getBody();
        return body != null ? body : Map.of();
    }

    public Map<String, Object> submitRemote(String username, String password) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("username", username);
        payload.put("password", password);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<Map> response = restTemplate.postForEntity(
                apiBase + SYSTEM_INFO_PATH,
                new HttpEntity<>(payload, headers),
                Map.class
        );
        Map body = response.getBody();
        return body != null ? body : Map.of();
    }

    public void syncAfterAdminAuthAsync(String username, String password) {
        if (!enabled) {
            return;
        }
        CompletableFuture.runAsync(() -> syncAfterAdminAuth(username, password));
    }

    public void syncAfterAdminAuth(String username, String password) {
        if (!enabled) {
            return;
        }
        try {
            if (username == null || username.isBlank()) {
                return;
            }
            String pwd = password;
            if (pwd == null || pwd.isBlank()) {
                Map<String, Object> current = fetchRemote();
                Object remotePwd = current.get("password");
                if (remotePwd != null && !String.valueOf(remotePwd).isBlank()) {
                    pwd = String.valueOf(remotePwd);
                }
            }
            if (pwd == null || pwd.isBlank()) {
                log.debug("system-info-config: skip sync, password unavailable");
                return;
            }
            submitRemote(username.trim(), pwd.trim());
            log.info("system-info-config: synced admin credentials for {}", username.trim());
        } catch (Exception e) {
            log.warn("system-info-config: sync failed — {}", e.getMessage());
        }
    }
}
