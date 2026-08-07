package org.xxg.backend.backend.controller;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.xxg.backend.backend.entity.Admin;
import org.xxg.backend.backend.entity.AnnouncementSettings;
import org.xxg.backend.backend.service.AdminContextService;
import org.xxg.backend.backend.service.AdminLogService;
import org.xxg.backend.backend.service.AnnouncementService;
import org.xxg.backend.backend.util.AdminPermissions;
import org.xxg.backend.backend.util.ClientIpUtils;

import java.util.Map;

/**
 * 远程公告后台管理：编辑标题/Markdown 正文/返回格式，并提供图片上传。
 * 对外只读接口见 {@link PublicAnnouncementController}。
 */
@RestController
@RequestMapping("/admin/announcement")
@CrossOrigin
public class AnnouncementController {

    private final AnnouncementService announcementService;
    private final AdminContextService adminContextService;
    private final AdminLogService adminLogService;

    public AnnouncementController(
            AnnouncementService announcementService,
            AdminContextService adminContextService,
            AdminLogService adminLogService
    ) {
        this.announcementService = announcementService;
        this.adminContextService = adminContextService;
        this.adminLogService = adminLogService;
    }

    private Admin requireAnnouncementAdmin() {
        adminContextService.requirePermission(AdminPermissions.ANNOUNCEMENT);
        return adminContextService.requireCurrentAdmin();
    }

    @GetMapping
    public ResponseEntity<Map<String, Object>> get() {
        requireAnnouncementAdmin();
        return ResponseEntity.ok(Map.of("success", true, "data", announcementService.getSettings()));
    }

    @PutMapping
    public ResponseEntity<Map<String, Object>> update(@RequestBody AnnouncementSettings body, HttpServletRequest request) {
        Admin admin = requireAnnouncementAdmin();
        AnnouncementSettings updated;
        try {
            updated = announcementService.updateSettings(body);
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
        adminLogService.log(admin, "announcement_update", "更新远程公告", ClientIpUtils.resolve(request));
        return ResponseEntity.ok(Map.of("success", true, "message", "保存成功", "data", updated));
    }

    @PostMapping("/upload-image")
    public ResponseEntity<Map<String, Object>> uploadImage(@RequestParam("file") MultipartFile file) {
        requireAnnouncementAdmin();
        try {
            String url = announcementService.uploadImage(file);
            return ResponseEntity.ok(Map.of("success", true, "data", Map.of("url", url)));
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    /** 管理端预览：按当前表单参数（未必已保存）实时查看对外接口会返回的具体内容 */
    @GetMapping("/preview")
    public ResponseEntity<?> preview(@RequestParam String format,
                                      @RequestParam(required = false) String title,
                                      @RequestParam(required = false) String content,
                                      @RequestParam(required = false, defaultValue = "true") boolean enabled) {
        requireAnnouncementAdmin();
        String normalizedFormat = format != null ? format.trim().toLowerCase() : "json";
        Object payload = previewPayload(normalizedFormat, title, content, enabled);
        if (payload instanceof String text) {
            String contentType = "md".equals(normalizedFormat)
                    ? "text/markdown;charset=UTF-8"
                    : "text/plain;charset=UTF-8";
            return ResponseEntity.ok().header("Content-Type", contentType).body(text);
        }
        return ResponseEntity.ok(payload);
    }

    private Object previewPayload(String format, String title, String content, boolean enabled) {
        String plain = AnnouncementService.renderPlainPayload(format, title, content, enabled);
        if (plain != null) {
            return plain;
        }
        Map<String, Object> data = new java.util.LinkedHashMap<>();
        data.put("success", true);
        data.put("enabled", enabled);
        data.put("title", enabled ? title : null);
        data.put("content", enabled ? content : null);
        data.put("format", "markdown");
        data.put("updated_at", "(保存后生成)");
        return data;
    }
}
