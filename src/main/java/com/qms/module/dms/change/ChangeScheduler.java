package com.qms.module.dms.change;

import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Every morning: requests that were put off until today wait for a decision again. */
@Component
@RequiredArgsConstructor
public class ChangeScheduler {

    private final ChangeRules rules;

    @Scheduled(cron = "${dms.change.resume-cron:0 25 8 * * *}", zone = "${app.timezone:Asia/Kolkata}")
    public void resume() { rules.resumeDeferred(); }
}
