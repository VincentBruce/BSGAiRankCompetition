package com.bsgai.clickhouseops.task;

import java.time.LocalDateTime;

public record TaskTransitionEffect(LocalDateTime startedAt, LocalDateTime finishedAt) {
}
