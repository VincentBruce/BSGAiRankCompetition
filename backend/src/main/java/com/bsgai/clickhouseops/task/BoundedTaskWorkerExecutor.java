package com.bsgai.clickhouseops.task;

import com.bsgai.clickhouseops.config.task.TaskRuntimeProperties;
import jakarta.annotation.PreDestroy;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.stereotype.Component;

@Component
public class BoundedTaskWorkerExecutor implements TaskWorkerExecutor {

    private final Semaphore workers;
    private final ExecutorService executorService;

    public BoundedTaskWorkerExecutor(TaskRuntimeProperties properties) {
        int workerConcurrency = properties.getWorkerConcurrency();
        this.workers = new Semaphore(workerConcurrency);
        this.executorService = Executors.newFixedThreadPool(workerConcurrency, new TaskWorkerThreadFactory());
    }

    @Override
    public boolean tryAcquireWorker() {
        return workers.tryAcquire();
    }

    @Override
    public void executeWithAcquiredWorker(Runnable task) {
        try {
            executorService.execute(() -> {
                try {
                    task.run();
                } finally {
                    releaseAcquiredWorker();
                }
            });
        } catch (RuntimeException exception) {
            releaseAcquiredWorker();
            throw exception;
        }
    }

    @Override
    public void releaseAcquiredWorker() {
        workers.release();
    }

    @PreDestroy
    public void shutdown() {
        executorService.shutdown();
    }

    public void shutdownNow() {
        executorService.shutdownNow();
    }

    private static final class TaskWorkerThreadFactory implements ThreadFactory {
        private final AtomicInteger sequence = new AtomicInteger(1);

        @Override
        public Thread newThread(Runnable runnable) {
            return new Thread(runnable, "task-worker-" + sequence.getAndIncrement());
        }
    }
}
