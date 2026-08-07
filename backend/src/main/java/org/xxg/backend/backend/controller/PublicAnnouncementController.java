package org.xxg.backend.backend.controller;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.xxg.backend.backend.service.AnnouncementService;

/**
 * 远程公告对外只读接口，无需鉴权，供客户端集成弹窗/横幅公告展示。
 * 返回格式（json / 纯文本 / markdown）由后台「远程公告」页面配置决定，也可用 ?format= 临时覆盖。
 */
@RestController
@RequestMapping("/announcement")
@CrossOrigin
public class PublicAnnouncementController {

    private final AnnouncementService announcementService;

    public PublicAnnouncementController(AnnouncementService announcementService) {
        this.announcementService = announcementService;
    }

    @GetMapping("/public")
    public ResponseEntity<?> getPublicAnnouncement(@RequestParam(required = false) String format) {
        Object payload = announcementService.buildPublicPayload(format);
        if (payload instanceof String text) {
            String effectiveFormat = announcementService.resolveEffectiveFormat(
                    announcementService.getSettings().getResponseFormat(), format);
            String contentType = "md".equals(effectiveFormat)
                    ? "text/markdown;charset=UTF-8"
                    : "text/plain;charset=UTF-8";
            return ResponseEntity.ok()
                    .contentType(MediaType.valueOf(contentType))
                    .body(text);
        }
        return ResponseEntity.ok(payload);
    }
}
