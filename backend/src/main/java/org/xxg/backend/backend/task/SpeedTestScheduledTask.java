package org.xxg.backend.backend.task;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.xxg.backend.backend.service.SpeedTestService;

/**
 * 测速页面定时检测：默认启动 20 秒后首次检测，之后每 10 分钟检测一次 Gitee/GitHub/授权站/官方网站。
 */
@Component
public class SpeedTestScheduledTask {

    private static final Logger log = LoggerFactory.getLogger(SpeedTestScheduledTask.class);

    private final SpeedTestService speedTestService;

    public SpeedTestScheduledTask(SpeedTestService speedTestService) {
        this.speedTestService = speedTestService;
    }

    @Scheduled(
            initialDelayString = "${xxgkami.speedtest.check-initial-delay-ms:20000}",
            fixedRateString = "${xxgkami.speedtest.check-interval-ms:600000}"
    )
    public void scheduledSpeedTestCheck() {
        log.info("开始定时测速检测");
        try {
            speedTestService.performCheckAll();
        } catch (Exception e) {
            log.warn("定时测速检测异常: {}", e.getMessage());
        }
    }
}
