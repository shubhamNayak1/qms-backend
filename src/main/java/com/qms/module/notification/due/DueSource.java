package com.qms.module.notification.due;

import com.qms.module.user.entity.User;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.List;

/** Something with dates people have to keep. */
public interface DueSource {

    /** One date, said in one line, for everyone who has to keep it. */
    record Due(Collection<User> to, String what, LocalDate due) {}

    List<Due> due(LocalDate today);

    /** 7, 3 and 1 days before, on the day, the day after and then weekly. */
    static boolean remindsOn(LocalDate due, LocalDate today) {
        long late = ChronoUnit.DAYS.between(due, today);
        return late == -7 || late == -3 || late == -1 || late == 0 || late > 0 && (late - 1) % 7 == 0;
    }
}
