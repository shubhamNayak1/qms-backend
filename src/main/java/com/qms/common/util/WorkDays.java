package com.qms.common.util;

import java.time.DayOfWeek;
import java.time.LocalDate;

/** Target dates given in working days, Monday to Friday. */
public final class WorkDays {

    private WorkDays() {}

    public static LocalDate after(LocalDate start, int days) {
        LocalDate d = start;
        for (int left = days; left > 0; ) {
            d = d.plusDays(1);
            if (d.getDayOfWeek() != DayOfWeek.SATURDAY && d.getDayOfWeek() != DayOfWeek.SUNDAY) left--;
        }
        return d;
    }
}
