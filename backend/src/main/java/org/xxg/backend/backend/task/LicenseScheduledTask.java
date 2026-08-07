package org.xxg.backend.backend.task;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.xxg.backend.backend.service.LicenseService;

@Component
public class LicenseScheduledTask {

    private static final Logger log = LoggerFactory.getLogger(LicenseScheduledTask.class);

    private final LicenseService licenseService;

    public LicenseScheduledTask(LicenseService licenseService) {
        this.licenseService = licenseService;
    }

    @Scheduled(
            initialDelayString = "${xxgkami.license.check-initial-delay-ms:60000}",
            fixedRateString = "${xxgkami.license.check-interval-ms:86400000}"
    )
    public void scheduledLicenseCheck() {
        log.info("开始定时产品授权检查");
        licenseService.scheduledRemoteCheck();
    }
}
