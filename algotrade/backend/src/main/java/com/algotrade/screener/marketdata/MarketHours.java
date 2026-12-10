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
}
