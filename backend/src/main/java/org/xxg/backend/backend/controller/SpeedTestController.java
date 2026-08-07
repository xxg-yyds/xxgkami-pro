package org.xxg.backend.backend.controller;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.xxg.backend.backend.entity.Admin;
import org.xxg.backend.backend.service.AdminContextService;
import org.xxg.backend.backend.service.AdminLogService;
import org.xxg.backend.backend.service.SpeedTestService;
import org.xxg.backend.backend.util.AdminPermissions;
import org.xxg.backend.backend.util.ClientIpUtils;

import java.util.Map;

/**
 * 测速页面后台接口：查看 Gitee/GitHub/授权站/官方网站 的最新状态与历史检测记录，并支持手动立即检测一次。
 */
@RestController
@RequestMapping("/admin/speedtest")
@CrossOrigin
public class SpeedTestController {

    private final SpeedTestService speedTestService;
    private final AdminContextService adminContextService;
    private final AdminLogService adminLogService;

    public SpeedTestController(
            SpeedTestService speedTestService,
            AdminContextService adminContextService,
            AdminLogService adminLogService
    ) {
        this.speedTestService = speedTestService;
        this.adminContextService = adminContextService;
        this.adminLogService = adminLogService;
    }

    private Admin requireSpeedTestAdmin() {
        adminContextService.requirePermission(AdminPermissions.SPEEDTEST);
        return adminContextService.requireCurrentAdmin();
    }

    @GetMapping("/targets")
    public ResponseEntity<Map<String, Object>> targets() {
        requireSpeedTestAdmin();
        return ResponseEntity.ok(Map.of("success", true, "data", speedTestService.listTargets()));
    }

    @GetMapping("/latest")
    public ResponseEntity<Map<String, Object>> latest() {
        requireSpeedTestAdmin();
        return ResponseEntity.ok(Map.of("success", true, "data", speedTestService.getLatestStatus()));
    }

    @GetMapping("/history")
    public ResponseEntity<Map<String, Object>> history(
            @RequestParam String targetKey,
            @RequestParam(required = false, defaultValue = "144") int limit
    ) {
        requireSpeedTestAdmin();
        try {
            return ResponseEntity.ok(Map.of("success", true, "data", speedTestService.getHistory(targetKey, limit)));
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    @PostMapping("/check-now")
    public ResponseEntity<Map<String, Object>> checkNow(HttpServletRequest request) {
        Admin admin = requireSpeedTestAdmin();
        var data = speedTestService.checkNowAndGetLatest();
        adminLogService.log(admin, "speedtest_check_now", "手动触发一次测速检测", ClientIpUtils.resolve(request));
        return ResponseEntity.ok(Map.of("success", true, "data", data));
    }
}
