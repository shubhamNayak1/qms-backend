package com.qms.common.util;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;
import java.time.LocalDateTime;
import java.time.ZoneId;

/**
 * Block #23 — single source of truth for the application's business timezone.
 *
 * Schedulers that need "now" to mean "7:00 AM at the operating site" should
 * read from {@link #app()} rather than LocalDateTime.now(), which otherwise
 * picks up the JVM's default zone (Render's hosts default to UTC, Neon's
 * default is UTC too, but the operating site is Asia/Kolkata — the mismatch
 * previously silently shifted every cron fire by 5½ hours).
 *
 * @Scheduled attributes still read {@code zone="${app.timezone}"} directly
 * so Spring's own cron evaluator aligns with the same zone.
 */
@Component
public class ZoneIds {

    @Value("${app.timezone:Asia/Kolkata}")
    private String appZoneId;

    private static ZoneId APP_ZONE = ZoneId.of("Asia/Kolkata");

    @PostConstruct
    void init() {
        APP_ZONE = ZoneId.of(appZoneId);
    }

    /** The business timezone, resolved after Spring reads app.timezone. */
    public static ZoneId app() {
        return APP_ZONE;
    }

    /** A time at the site as the server's own clock shows it, for rows written with LocalDateTime.now(). */
    public static LocalDateTime toServer(LocalDateTime atSite) {
        return atSite == null ? null : atSite.atZone(APP_ZONE).withZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime();
    }

    /** The reverse: a row written with LocalDateTime.now(), at the site and with its offset. */
    public static java.time.OffsetDateTime atSite(LocalDateTime onServer) {
        return onServer == null ? null : onServer.atZone(ZoneId.systemDefault()).withZoneSameInstant(APP_ZONE).toOffsetDateTime();
    }

    /** Zone-aware wall-clock now — safe for cron bodies and reminders. */
    public static LocalDateTime nowApp() {
        return LocalDateTime.now(APP_ZONE);
    }
}
