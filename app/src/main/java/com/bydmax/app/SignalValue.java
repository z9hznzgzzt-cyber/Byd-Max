package com.bydmax.app;

final class SignalValue {
    enum Status { VALID, STALE, RESTRICTED, UNAVAILABLE }
    enum Source { PUSH, LEGACY, POLL, DEMO }
    final Double value;
    final Source source;
    final Status status;
    final long startNanos,endNanos,connectionGenerationId;
    SignalValue(Double value, Source source, Status status,long start,long end,long generation){
        this.value=value;this.source=source;this.status=status;
        startNanos=start;endNanos=end;connectionGenerationId=generation;
    }
    SignalValue stale(){
        return new SignalValue(value,source,Status.STALE,startNanos,endNanos,connectionGenerationId);
    }
}
