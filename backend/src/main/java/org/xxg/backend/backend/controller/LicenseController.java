package org.xxg.backend.backend.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.xxg.backend.backend.service.AdminContextService;
import org.xxg.backend.backend.service.LicenseService;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/license")
public class LicenseController {

    private final LicenseService licenseService;
    private final AdminContextService adminContextService;

    public LicenseController(LicenseService licenseService, AdminContextService adminContextService) {
        this.licenseService = licenseService;
        this.adminContextService = adminContextService;
    }

    @GetMapping("/status")
    public ResponseEntity<Map<String, Object>> status() {
        return ResponseEntity.ok(Map.of("success", true, "data", licenseService.getStatus()));
    }

    /** 安装向导 / 前端 Wasm 验权后写入本地状态（无需登录） */
    @PostMapping("/persist")
    public ResponseEntity<Map<String, Object>> persist(@RequestBody Map<String, Object> body) {
        try {
            Map<String, Object> data = licenseService.persistFromClient(body);
            return ResponseEntity.ok(Map.of("success", true, "data", data));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of(
                    "success", false,
                    "message", e.getMessage()
            ));
        }
    }

    /** 服务端直连远程授权 API 并解密（管理后台 / 安装向导备用） */
    @PostMapping("/verify")
    public ResponseEntity<Map<String, Object>> verify(@RequestBody Map<String, String> body) {
        try {
            adminContextService.requireCurrentAdmin();
            String serverIp = body.getOrDefault("serverIp", body.get("server_ip"));
            String code = body.get("code");
            String token = body.get("token");
            String mode = body.getOrDefault("mode", "verify");
            Map<String, Object> result = licenseService.verifyRemote(serverIp, code, token, mode);
            return ResponseEntity.ok(Map.of("success", true, "data", result));
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    /** 安装阶段验权（无需管理员登录） */
    @PostMapping("/setup-verify")
    public ResponseEntity<Map<String, Object>> setupVerify(@RequestBody Map<String, String> body) {
        try {
            String serverIp = body.getOrDefault("serverIp", body.get("server_ip"));
            String code = body.get("code");
            String token = body.get("token");
            String mode = body.getOrDefault("mode", "verify");
            Map<String, Object> result = licenseService.verifyRemote(serverIp, code, token, mode);
            return ResponseEntity.ok(Map.of("success", true, "data", result));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    /** 解绑本地产品授权（清除授权状态，可重新绑定） */
    @PostMapping("/unbind")
    public ResponseEntity<Map<String, Object>> unbind() {
        try {
            Map<String, Object> data = licenseService.clearLicense();
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("success", true);
            body.put("data", data);
            body.put("message", "授权已解绑");
            return ResponseEntity.ok(body);
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of(
                    "success", false,
                    "message", e.getMessage() != null ? e.getMessage() : "解绑失败"
            ));
        }
    }
}
