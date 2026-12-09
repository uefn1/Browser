package com.uefn1.browser.engine;

/** Result envelope shared by engine adapters; values are serialized/plain data only. */
public final class EngineResult {
    public enum Status { SUCCESS, UNSUPPORTED, CANCELLED, TIMEOUT, ERROR }

    private final Status status;
    private final String value;
    private final String error;
    private final long durationNanos;

    private EngineResult(Status status, String value, String error, long durationNanos) {
        this.status = status;
        this.value = value;
        this.error = error;
        this.durationNanos = Math.max(0, durationNanos);
    }

    public static EngineResult success(String value, long durationNanos) {
        return new EngineResult(Status.SUCCESS, value, null, durationNanos);
    }
    public static EngineResult failure(Status status, String error, long durationNanos) {
        if (status == Status.SUCCESS) throw new IllegalArgumentException("Use success()");
        return new EngineResult(status, null, error, durationNanos);
    }
    public Status getStatus() { return status; }
    public String getValue() { return value; }
    public String getError() { return error; }
    public long getDurationNanos() { return durationNanos; }
}
