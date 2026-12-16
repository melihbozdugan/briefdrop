package com.example.briefdrop.conversion;

/**
 * Raised when the monthly AI file conversion quota for the user's plan is used up.
 */
public class ConversionQuotaExceededException extends RuntimeException {

    private final long used;
    private final int limit;

    public ConversionQuotaExceededException(long used, int limit) {
        super("Monthly AI conversion quota exceeded (" + used + "/" + limit
            + "). Upgrade your plan or try again next month.");
        this.used = used;
        this.limit = limit;
    }

    public long getUsed() {
        return used;
    }

    public int getLimit() {
        return limit;
    }
}
