package org.xxg.backend.backend.entity;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.LocalDateTime;

/**
 * 测速页面单次检测记录：对固定的外部地址（Gitee/GitHub/授权站/官方网站）发起一次 HTTP 请求，
 * 记录响应耗时（作为“延迟”）与结果状态，每 10 分钟由定时任务写入一条，用于绘制持续的检测历史。
 */
public class SpeedTestRecord {

    private Long id;

    @JsonProperty("target_key")
    private String targetKey;

    @JsonProperty("target_name")
    private String targetName;

    @JsonProperty("target_url")
    private String targetUrl;

    /** 单位：毫秒；status 非 success 时为 null */
    @JsonProperty("latency_ms")
    private Integer latencyMs;

    /** success / timeout / error */
    @JsonProperty("status")
    private String status;

    @JsonProperty("check_time")
    private LocalDateTime checkTime;

    /** 非持久化字段，由 Service 按 latencyMs/status 实时计算：green / yellow / red */
    @JsonProperty("rating")
    private String rating;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getTargetKey() {
        return targetKey;
    }

    public void setTargetKey(String targetKey) {
        this.targetKey = targetKey;
    }

    public String getTargetName() {
        return targetName;
    }

    public void setTargetName(String targetName) {
        this.targetName = targetName;
    }

    public String getTargetUrl() {
        return targetUrl;
    }

    public void setTargetUrl(String targetUrl) {
        this.targetUrl = targetUrl;
    }

    public Integer getLatencyMs() {
        return latencyMs;
    }

    public void setLatencyMs(Integer latencyMs) {
        this.latencyMs = latencyMs;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public LocalDateTime getCheckTime() {
        return checkTime;
    }

    public void setCheckTime(LocalDateTime checkTime) {
        this.checkTime = checkTime;
    }

    public String getRating() {
        return rating;
    }

    public void setRating(String rating) {
        this.rating = rating;
    }
}
