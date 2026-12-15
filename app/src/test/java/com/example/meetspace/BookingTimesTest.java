package com.example.meetspace;

import org.junit.Test;

import java.util.Calendar;
import java.util.TimeZone;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class BookingTimesTest {
    private final TimeZone london = TimeZone.getTimeZone("Europe/London");

    @Test
    public void rejectsInvalidDatesAndClockInputs() {
        assertEquals(BookingTimes.INVALID, BookingTimes.onDate(london, 2027, Calendar.FEBRUARY, 29, 540));
        assertEquals(BookingTimes.INVALID, BookingTimes.onDate(london, 2027, Calendar.MARCH, 28, -1));
        assertEquals(BookingTimes.INVALID, BookingTimes.onDate(london, 2027, Calendar.MARCH, 28, 1440));
        assertTrue(BookingTimes.onDate(london, 2028, Calendar.FEBRUARY, 29, 540) > 0L);
    }

    @Test
    public void rejectsTimeInDaylightSavingGap() {
        assertEquals(BookingTimes.INVALID, BookingTimes.onDate(london, 2027, Calendar.MARCH, 28, 90));
        long before = BookingTimes.onDate(london, 2027, Calendar.MARCH, 28, 59);
        long after = BookingTimes.onDate(london, 2027, Calendar.MARCH, 28, 120);
        assertEquals(60_000L, after - before);
    }
}
