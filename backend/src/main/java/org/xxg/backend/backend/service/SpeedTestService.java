package org.xxg.backend.backend.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.xxg.backend.backend.entity.SpeedTestRecord;
import org.xxg.backend.backend.mapper.SpeedTestMapper;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * 测速页面：固定检测 Gitee/GitHub/授权站/官方网站 4 个地址的可访问性与延迟。
 * 浏览器端无法直接发起 ICMP ping，这里改用「TCP 连接握手耗时」作为延迟指标：
 * 只连接目标的 443/80 端口、完成三次握手后立即断开，不发送真正的 HTTP 请求、不下载网页内容，
 * 这样测出来的就是纯粹的网络连通延迟（更接近本地 ping/测速工具看到的数字），
 * 而不会把 TLS 握手、服务器渲染、页面下载耗时都算进去导致数值虚高。
 * 同时也不依赖服务器的 ICMP 权限（很多云厂商默认屏蔽 ICMP，但 TCP 端口通常是开放的）。
 */
@Service
public class SpeedTestService {

    private static final Logger log = LoggerFactory.getLogger(SpeedTestService.class);

    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** 延迟评级阈值（毫秒，基于纯 TCP 握手耗时）：<=150 绿色，<=400 黄色，其余（含超时/异常）红色 */
    private static final int GREEN_MAX_MS = 150;
    private static final int YELLOW_MAX_MS = 400;

    private static final int CONNECT_TIMEOUT_MS = 5000;

    /** 每个目标最多保留的历史记录条数，超出的自动删除最旧的；默认 1000 条 ≈ 6~7 天（10 分钟一条） */
    @Value("${xxgkami.speedtest.max-history-per-target:1000}")
    private int maxHistoryPerTarget;

    private record TargetConfig(String key, String name, String url) {
    }

    private static final List<TargetConfig> TARGETS = List.of(
            new TargetConfig("gitee", "Gitee", "https://gitee.com/xxg-yyds/xxgkami-pro"),
            new TargetConfig("github", "GitHub", "https://github.com/xxg-yyds/xxgkami-pro"),
            new TargetConfig("authorize", "授权站", "https://authorize.xxgkami.com/"),
            new TargetConfig("official", "官方网站", "https://www.xxgkami.com/")
    );

    @Autowired
    private SpeedTestMapper speedTestMapper;

    /** 供前端渲染 4 个目标卡片使用（即便一次检测都还没跑过） */
    public List<Map<String, Object>> listTargets() {
        List<Map<String, Object>> result = new ArrayList<>();
        for (TargetConfig t : TARGETS) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("target_key", t.key());
            m.put("target_name", t.name());
            m.put("target_url", t.url());
            result.add(m);
        }
        return result;
    }

    /** 定时任务入口：并发检测 4 个目标，各自独立超时，互不影响，检测完成后顺带清理过旧历史 */
    public void performCheckAll() {
        List<CompletableFuture<Void>> futures = new ArrayList<>();
        for (TargetConfig target : TARGETS) {
            futures.add(CompletableFuture.runAsync(() -> checkOneAndSave(target)));
        }
        for (CompletableFuture<Void> f : futures) {
            try {
                f.join();
            } catch (Exception e) {
                log.warn("测速检测任务异常: {}", e.getMessage());
            }
        }
        for (TargetConfig target : TARGETS) {
            try {
                speedTestMapper.pruneExceeding(target.key(), maxHistoryPerTarget);
            } catch (Exception e) {
                log.warn("清理测速历史记录失败 target={}: {}", target.key(), e.getMessage());
            }
        }
    }

    private void checkOneAndSave(TargetConfig target) {
        SpeedTestRecord record = checkOne(target);
        try {
            speedTestMapper.insert(record);
        } catch (Exception e) {
            log.warn("保存测速记录失败 target={}: {}", target.key(), e.getMessage());
        }
    }

    private SpeedTestRecord checkOne(TargetConfig target) {
        SpeedTestRecord record = new SpeedTestRecord();
        record.setTargetKey(target.key());
        record.setTargetName(target.name());
        record.setTargetUrl(target.url());
        record.setCheckTime(LocalDateTime.now());

        URI uri = URI.create(target.url());
        String host = uri.getHost();
        int port = uri.getPort();
        if (port == -1) {
            port = "http".equalsIgnoreCase(uri.getScheme()) ? 80 : 443;
        }

        long start = System.nanoTime();
        try (Socket socket = new Socket()) {
            // 只做 TCP 三次握手计时，不发 HTTP 请求、不读取任何响应内容，
            // 排除 TLS 握手与网页下载的耗时干扰，得到接近真实 ping 的连通延迟。
            socket.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
            int elapsedMs = (int) ((System.nanoTime() - start) / 1_000_000);
            record.setStatus("success");
            record.setLatencyMs(elapsedMs);
        } catch (SocketTimeoutException e) {
            record.setStatus("timeout");
            record.setLatencyMs(null);
        } catch (Exception e) {
            record.setStatus("error");
            record.setLatencyMs(null);
        }
        return record;
    }

    /** 4 个目标各自最近一次检测结果，供页面顶部状态卡片展示 */
    public List<Map<String, Object>> getLatestStatus() {
        List<Map<String, Object>> result = new ArrayList<>();
        for (TargetConfig target : TARGETS) {
            SpeedTestRecord latest = speedTestMapper.findLatest(target.key());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("target_key", target.key());
            m.put("target_name", target.name());
            m.put("target_url", target.url());
            if (latest == null) {
                m.put("status", "unknown");
                m.put("latency_ms", null);
                m.put("rating", "unknown");
                m.put("check_time", null);
            } else {
                m.put("status", latest.getStatus());
                m.put("latency_ms", latest.getLatencyMs());
                m.put("rating", rate(latest.getStatus(), latest.getLatencyMs()));
                m.put("check_time", latest.getCheckTime() != null ? latest.getCheckTime().format(TIME_FORMATTER) : null);
            }
            result.add(m);
        }
        return result;
    }

    /** 某个目标的历史检测记录（按时间正序），用于绘制持续的检测时间轴 */
    public List<Map<String, Object>> getHistory(String targetKey, int limit) {
        if (!isValidTargetKey(targetKey)) {
            throw new RuntimeException("未知的检测目标: " + targetKey);
        }
        int safeLimit = Math.max(1, Math.min(limit, 1000));
        List<SpeedTestRecord> records = speedTestMapper.findHistory(targetKey, safeLimit);
        List<Map<String, Object>> result = new ArrayList<>();
        for (SpeedTestRecord r : records) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("latency_ms", r.getLatencyMs());
            m.put("status", r.getStatus());
            m.put("rating", rate(r.getStatus(), r.getLatencyMs()));
            m.put("check_time", r.getCheckTime() != null ? r.getCheckTime().format(TIME_FORMATTER) : null);
            result.add(m);
        }
        return result;
    }

    /** 「立即检测」按钮：同步跑一轮检测后返回最新状态 */
    public List<Map<String, Object>> checkNowAndGetLatest() {
        performCheckAll();
        return getLatestStatus();
    }

    private boolean isValidTargetKey(String targetKey) {
        for (TargetConfig t : TARGETS) {
            if (t.key().equals(targetKey)) {
                return true;
            }
        }
        return false;
    }

    private String rate(String status, Integer latencyMs) {
        if (!"success".equals(status) || latencyMs == null) {
            return "red";
        }
        if (latencyMs <= GREEN_MAX_MS) {
            return "green";
        }
        if (latencyMs <= YELLOW_MAX_MS) {
            return "yellow";
        }
        return "red";
    }
}
