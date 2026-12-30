package com.qms.common.util;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.TimeZone;

import static org.assertj.core.api.Assertions.assertThat;

class ZoneIdsTest {

    @Test
    void aDayAtTheSiteIsFoundWhateverTheClockOfTheServer() {
        TimeZone before = TimeZone.getDefault();
        LocalDateTime midnight = LocalDateTime.of(2026, 12, 30, 0, 0);
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
            assertThat(ZoneIds.toServer(midnight)).isEqualTo(LocalDateTime.of(2026, 12, 29, 18, 30));
            assertThat(ZoneIds.atSite(ZoneIds.toServer(midnight))).hasToString("2026-12-30T00:00+05:30");
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Kolkata"));
            assertThat(ZoneIds.toServer(midnight)).isEqualTo(midnight);
            assertThat(ZoneIds.atSite(midnight)).hasToString("2026-12-30T00:00+05:30");
        } finally {
            TimeZone.setDefault(before);
        }
    }
}
