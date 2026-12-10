package com.algotrade.screener.marketdata;

import com.algotrade.screener.model.Underlying;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.time.temporal.TemporalAdjusters;

/**
 * Nearest live expiry for each index. Weekly: next {@code expiryDay}; monthly (Bank Nifty): last
 * {@code expiryDay} of the month. An expiry is treated as gone after 15:15 IST on the day.
 * Exchange holiday shifts are NOT modelled - verify against the exchange calendar.
 */
public final class ExpiryCalendar {

    private ExpiryCalendar() {
    }

    public static LocalDate nearest(Underlying u, ZonedDateTime nowIst) {
        LocalDate today = nowIst.toLocalDate();
        LocalDate candidate = candidate(u, today);
        if (candidate.equals(today) && nowIst.toLocalTime().isAfter(LocalTime.of(15, 15))) {
            candidate = candidate(u, today.plusDays(1));
        }
        return candidate;
    }

    private static LocalDate candidate(Underlying u, LocalDate from) {
        if (!u.monthlyExpiry) {
            return from.with(TemporalAdjusters.nextOrSame(u.expiryDay));
        }
        LocalDate last = from.with(TemporalAdjusters.lastInMonth(u.expiryDay));
        return last.isBefore(from)
                ? from.plusMonths(1).with(TemporalAdjusters.lastInMonth(u.expiryDay))
                : last;
    }
}
