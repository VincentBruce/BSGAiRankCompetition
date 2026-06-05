package com.bsgai.clickhouseops.task;

public interface TaskWorkerExecutor {

    boolean tryAcquireWorker();

    void executeWithAcquiredWorker(Runnable task);

    void releaseAcquiredWorker();
}
