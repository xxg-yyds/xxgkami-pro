package org.xxg.backend.backend.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import org.xxg.backend.backend.entity.AnnouncementSettings;
import org.xxg.backend.backend.mapper.AnnouncementMapper;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 远程公告：标题 + Markdown 正文，供管理端编辑，并通过 /announcement/public 对外提供
 * json 或 text 两种格式的只读接口，方便客户端集成弹窗/横幅公告。
 */
@Service
public class AnnouncementService {

    private static final Set<String> ALLOWED_FORMATS = Set.of("json", "text", "md");
    private static final Set<String> ALLOWED_IMAGE_TYPES = Set.of(
            "image/png", "image/jpeg", "image/jpg", "image/gif", "image/webp");
    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @Autowired
    private AnnouncementMapper announcementMapper;

    public AnnouncementSettings getSettings() {
        AnnouncementSettings settings = announcementMapper.getSettings();
        if (settings == null) {
            settings = new AnnouncementSettings();
            settings.setResponseFormat("json");
            settings.setEnabled(false);
        }
        if (settings.getResponseFormat() == null || settings.getResponseFormat().isBlank()) {
            settings.setResponseFormat("json");
        }
        return settings;
    }

    public AnnouncementSettings updateSettings(AnnouncementSettings body) {
        if (body == null) {
            throw new RuntimeException("请求内容为空");
        }
        String format = body.getResponseFormat() != null ? body.getResponseFormat().trim().toLowerCase() : "json";
        if (!ALLOWED_FORMATS.contains(format)) {
            throw new RuntimeException("response_format 须为 json、text 或 md");
        }
        String title = body.getTitle() != null ? body.getTitle().trim() : "";
        if (title.length() > 200) {
            throw new RuntimeException("标题最多 200 个字符");
        }

        AnnouncementSettings settings = new AnnouncementSettings();
        settings.setTitle(title);
        settings.setContent(body.getContent() != null ? body.getContent() : "");
        settings.setResponseFormat(format);
        settings.setEnabled(Boolean.TRUE.equals(body.getEnabled()));
        settings.setUpdateTime(LocalDateTime.now().format(TIME_FORMATTER));

        announcementMapper.updateSettings(settings);
        return getSettings();
    }

    /** 上传公告插图，返回可直接写入 Markdown 正文的图片 URL */
    public String uploadImage(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new RuntimeException("请选择要上传的图片");
        }
        String contentType = file.getContentType();
        if (contentType == null || !ALLOWED_IMAGE_TYPES.contains(contentType.toLowerCase())) {
            throw new RuntimeException("仅支持 PNG / JPG / GIF / WEBP 格式的图片");
        }
        if (file.getSize() > 10L * 1024 * 1024) {
            throw new RuntimeException("图片大小不能超过 10MB");
        }
        try {
            String uploadsDir = System.getProperty("user.dir") + "/uploads/announcements/";
            File directory = new File(uploadsDir);
            if (!directory.exists()) {
                directory.mkdirs();
            }

            String originalFilename = file.getOriginalFilename();
            String extension = "";
            if (originalFilename != null && originalFilename.contains(".")) {
                extension = originalFilename.substring(originalFilename.lastIndexOf(".")).toLowerCase();
            }
            String filename = UUID.randomUUID().toString().replace("-", "") + extension;

            Path filePath = Paths.get(uploadsDir + filename);
            Files.write(filePath, file.getBytes());

            return ServletUriComponentsBuilder.fromCurrentContextPath()
                    .path("/uploads/announcements/")
                    .path(filename)
                    .toUriString();
        } catch (IOException e) {
            throw new RuntimeException("图片上传失败: " + e.getMessage());
        }
    }

    /** 根据 formatOverride（若合法）或已保存配置，得出最终生效的返回格式：json / text / md */
    public String resolveEffectiveFormat(String savedFormat, String formatOverride) {
        if (formatOverride != null && ALLOWED_FORMATS.contains(formatOverride.trim().toLowerCase())) {
            return formatOverride.trim().toLowerCase();
        }
        return savedFormat != null && ALLOWED_FORMATS.contains(savedFormat) ? savedFormat : "json";
    }

    /**
     * text / md 两种「非结构化」格式的纯文本内容构建逻辑，json 格式不适用（返回 null，由调用方走结构化分支）。
     * text：标题 + 空行 + 原始正文，供客户端直接展示；
     * md：标题转为 Markdown 一级标题（# 标题）+ 空行 + 原始 Markdown 正文，供客户端直接按 Markdown 渲染。
     */
    public static String renderPlainPayload(String format, String title, String content, boolean enabled) {
        if (!"text".equals(format) && !"md".equals(format)) {
            return null;
        }
        if (!enabled) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        if (title != null && !title.isBlank()) {
            sb.append("md".equals(format) ? "# " + title : title).append("\n\n");
        }
        sb.append(content != null ? content : "");
        return sb.toString();
    }

    /**
     * 对外公开接口的响应体：json 模式返回结构化 Map（由 Spring 自动序列化为 JSON），
     * text/md 模式返回纯文本字符串（由 Controller 以对应 Content-Type 输出）。
     * formatOverride 允许通过 ?format= 临时覆盖已保存的配置，便于管理端做返回示例预览。
     */
    public Object buildPublicPayload(String formatOverride) {
        AnnouncementSettings settings = getSettings();
        String format = resolveEffectiveFormat(settings.getResponseFormat(), formatOverride);
        boolean enabled = Boolean.TRUE.equals(settings.getEnabled());

        String plain = renderPlainPayload(format, settings.getTitle(), settings.getContent(), enabled);
        if (plain != null) {
            return plain;
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("success", true);
        data.put("enabled", enabled);
        data.put("title", enabled ? settings.getTitle() : null);
        data.put("content", enabled ? settings.getContent() : null);
        data.put("format", "markdown");
        data.put("updated_at", settings.getUpdateTime());
        return data;
    }
}
