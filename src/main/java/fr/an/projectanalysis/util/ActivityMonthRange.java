package fr.an.projectanalysis.util;

/**
 * Inclusive range of calendar months ("yyyy-MM" texts, which compare correctly as strings), used to
 * keep only the activity events that occurred within a period.
 */
public final class ActivityMonthRange {

    private final String fromMonth;
    private final String toMonth;

    private ActivityMonthRange(String fromMonth, String toMonth) {
        this.fromMonth = fromMonth;
        this.toMonth = toMonth;
    }

    /** The months of the years fromYear-01 to toYear-12, both included. */
    public static ActivityMonthRange ofYears(int fromYear, int toYear) {
        return new ActivityMonthRange(fromYear + "-01", toYear + "-12");
    }

    /** Whether the month is within the range; false when the month is null (unknown date). */
    public boolean contains(String month) {
        return month != null && month.compareTo(fromMonth) >= 0 && month.compareTo(toMonth) <= 0;
    }

    /**
     * Whether the month is before the start of the range. An item last updated in such a month has no
     * event within the range, since no event is later than the last update.
     */
    public boolean isBeforeStart(String month) {
        return month != null && month.compareTo(fromMonth) < 0;
    }

}
