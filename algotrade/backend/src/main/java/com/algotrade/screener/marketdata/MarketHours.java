package com.algotrade.screener.marketdata;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/** NSE/BSE equity-derivatives session: Mon-Fri 09:15-15:30 IST. Exchange holidays are not known. */
public final class MarketHours {

    public static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final LocalTime OPEN = LocalTime.of(9, 15);
    private static final LocalTime CLOSE = LocalTime.of(15, 30);

    private MarketHours() {
    }

    public static boolean isOpen(Instant now) {
        ZonedDateTime t = now.atZone(IST);
        DayOfWeek d = t.getDayOfWeek();
        LocalTime time = t.toLocalTime();
        return d != DayOfWeek.SATURDAY && d != DayOfWeek.SUNDAY && !time.isBefore(OPEN) && time.isBefore(CLOSE);
    }

    /** Whole minutes left until the 15:30 IST close (0 or less once closed). */
    public static long minutesToClose(Instant now) {
        return java.time.Duration.between(now.atZone(IST).toLocalTime(), CLOSE).toMinutes();
    }
}
