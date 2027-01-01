package com.qms.module.notification.due;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class DueSourceTest {

    @Test
    void remindsBeforeOnTheDayAndThenWeekly() {
        LocalDate due = LocalDate.of(2027, 3, 10);
        int[] days = IntStream.rangeClosed(-40, 20).filter(n -> DueSource.remindsOn(due, due.plusDays(n))).toArray();
        assertThat(days).containsExactly(-7, -3, -1, 0, 1, 8, 15);
    }
}
