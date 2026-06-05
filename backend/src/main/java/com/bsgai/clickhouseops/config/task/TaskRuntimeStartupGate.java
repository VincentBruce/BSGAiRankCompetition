package com.bsgai.clickhouseops.config.task;

import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.stereotype.Component;

@Component
public class TaskRuntimeStartupGate {

    private final AtomicBoolean reconciled = new AtomicBoolean(false);

    public boolean isReconciled() {
        return reconciled.get();
    }

    public void markReconciled() {
        reconciled.set(true);
    }
}
