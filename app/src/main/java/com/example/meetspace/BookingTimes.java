package com.example.meetspace;

import java.util.Calendar;
import java.util.TimeZone;

final class BookingTimes {
    static final long INVALID = -1;

    private BookingTimes() {}

    static long onDate(TimeZone zone, int year, int month, int day, int minuteOfDay) {
        if (minuteOfDay < 0 || minuteOfDay >= 24 * 60) return INVALID;
        Calendar time = Calendar.getInstance(zone);
        time.clear();
        time.setLenient(false);
        time.set(year, month, day, minuteOfDay / 60, minuteOfDay % 60, 0);
        try {
            return time.getTimeInMillis();
        } catch (IllegalArgumentException invalidDateOrTime) {
            return INVALID;
        }
    }
}
