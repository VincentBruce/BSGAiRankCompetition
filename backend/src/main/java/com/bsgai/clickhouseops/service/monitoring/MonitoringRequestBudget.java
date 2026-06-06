package com.bsgai.clickhouseops.service.monitoring;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

final class MonitoringRequestBudget {

    private final Clock clock;
    private final Instant startedAt;
    private final Duration budget;

    MonitoringRequestBudget(Clock clock, Duration budget) {
        this.clock = clock;
        this.startedAt = clock.instant();
        this.budget = budget;
    }

    boolean hasRemaining() {
        return Duration.between(startedAt, clock.instant()).compareTo(budget) < 0;
    }
}
