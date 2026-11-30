package bank;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

// 28.11 этап 3: мониторинг по расписанию через ScheduledExecutorService
public class ScheduledBankMonitor {

    private final BankService bank;
    private final TransferDispatcher dispatcher;
    private final double expectedTotal;
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
    private ScheduledFuture<?> task;

    public ScheduledBankMonitor(BankService bank, TransferDispatcher dispatcher, double expectedTotal) {
        this.bank = bank;
        this.dispatcher = dispatcher;
        this.expectedTotal = expectedTotal;
    }

    public void start() {
        // scheduleWithFixedDelay ждёт завершения прошлой проверки и потом выдерживает паузу 1 сек
        task = scheduler.scheduleWithFixedDelay(() -> {
            double total = bank.totalBalance();
            String status = Double.compare(total, expectedTotal) == 0 ? "OK" : "ERROR";

            System.out.println("[MONITOR] submitted=" + dispatcher.getSubmitted()
                    + " completed=" + dispatcher.getCompleted()
                    + " pending=" + dispatcher.getPending()
                    + " total=" + total + " " + status);
        }, 0, 1, TimeUnit.SECONDS);
    }

    public void stop() throws InterruptedException {
        if (task != null) {
            task.cancel(false);
        }
        scheduler.shutdown();
        scheduler.awaitTermination(5, TimeUnit.SECONDS);
    }
}