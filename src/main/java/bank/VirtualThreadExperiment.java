package bank;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

// 28.11 этап 7: сравнение обычного пула и Virtual Threads на блокирующих задачах
public class VirtualThreadExperiment {

    public static void main(String[] args) throws InterruptedException {
        int tasks = 1000;
        long ioDelayMs = 20;

        long fixedMs = runPool(Executors.newFixedThreadPool(16), tasks, ioDelayMs);
        long virtualMs = runPool(Executors.newVirtualThreadPerTaskExecutor(), tasks, ioDelayMs);

        System.out.println("fixed (16):      " + fixedMs + " ms");
        System.out.println("virtual threads: " + virtualMs + " ms");
    }

    private static long runPool(ExecutorService executor, int tasks, long delayMs)
            throws InterruptedException {
        long start = System.currentTimeMillis();
        try {
            for (int i = 0; i < tasks; i++) {
                executor.execute(() -> {
                    try {
                        Thread.sleep(delayMs);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                });
            }
        } finally {
            executor.shutdown();
            executor.awaitTermination(60, TimeUnit.SECONDS);
        }
        return System.currentTimeMillis() - start;
    }
}