package org.xxg.backend.backend.entity;

/**
 * 远程公告配置：标题 + Markdown 正文 + 对外接口返回格式（json / text / md）
 */
public class AnnouncementSettings {
    private Integer id;
    private String title;
    private String content;
    /** json、text 或 md，决定 /announcement/public 接口的返回格式 */
    private String responseFormat;
    private Boolean enabled;
    private String updateTime;

    public AnnouncementSettings() {
    }

    public Integer getId() {
        return id;
    }

    public void setId(Integer id) {
        this.id = id;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public String getResponseFormat() {
        return responseFormat;
    }

    public void setResponseFormat(String responseFormat) {
        this.responseFormat = responseFormat;
    }

    public Boolean getEnabled() {
        return enabled;
    }

    public void setEnabled(Boolean enabled) {
        this.enabled = enabled;
    }

    public String getUpdateTime() {
        return updateTime;
    }

    public void setUpdateTime(String updateTime) {
        this.updateTime = updateTime;
    }
}
