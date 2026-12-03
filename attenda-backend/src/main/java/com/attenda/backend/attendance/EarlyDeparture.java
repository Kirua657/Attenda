package com.attenda.backend.attendance;

import java.time.OffsetDateTime;

final class EarlyDeparture {
    private EarlyDeparture() {}

    static OffsetDateTime boundary(OffsetDateTime start, OffsetDateTime end) {
        if (start == null) return null;
        OffsetDateTime afterThirtyMinutes = start.plusMinutes(30);
        return end != null && end.isBefore(afterThirtyMinutes) ? end : afterThirtyMinutes;
    }

    static String status(String status, boolean early, OffsetDateTime leftAt, OffsetDateTime boundary) {
        if ("PRESENT".equals(status) && early && leftAt != null && boundary != null && leftAt.isBefore(boundary)) {
            return "ABSENT";
        }
        return status;
    }
}
