package bank;

import bank.domain.AccountNumber;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.ArrayList;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;

public class TransferDispatcherTest {

    @Test
    void submitReturnsSuccessAndRejectedWithReason() throws Exception {
        BankService bank = ConcurrentBankApplication.createBank();
        ExecutorService executor = Executors.newFixedThreadPool(2);
        TransferDispatcher dispatcher = new TransferDispatcher(bank, executor);

        try {
            TransferOrder ok = new TransferOrder(1, new AccountNumber("0000000001"), new AccountNumber("0000000002"), 500);
            TransferOrder noMoney = new TransferOrder(2, new AccountNumber("0000000001"), new AccountNumber("0000000002"), 500_000);

            Future<TransferResult> f1 = dispatcher.submit(ok);
            Future<TransferResult> f2 = dispatcher.submit(noMoney);

            TransferResult r1 = dispatcher.collectResult(ok.id(), f1, 2000);
            TransferResult r2 = dispatcher.collectResult(noMoney.id(), f2, 2000);

            assertEquals(TransferOrderStatus.SUCCESS, r1.status());
            assertEquals(TransferOrderStatus.REJECTED, r2.status());
            assertNotNull(r2.reason());
        } finally {
            executor.shutdown();
            executor.awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    @Test
    void exceptionAndTimeoutProduceErrorStatus() throws Exception {
        BankService bank = ConcurrentBankApplication.createBank();
        ExecutorService executor = Executors.newFixedThreadPool(2);
        TransferDispatcher dispatcher = new TransferDispatcher(bank, executor);

        try {
            Future<TransferResult> failing = dispatcher.submitTask(() -> {
                throw new RuntimeException("db error");
            });
            Future<TransferResult> slow = dispatcher.submitTask(() -> {
                Thread.sleep(300);
                return new TransferResult(2, TransferOrderStatus.SUCCESS, null);
            });

            TransferResult rFail = dispatcher.collectResult(1, failing, 2000);
            TransferResult rSlow = dispatcher.collectResult(2, slow, 20);

            assertEquals(TransferOrderStatus.ERROR, rFail.status());
            assertEquals("db error", rFail.reason());
            assertEquals(TransferOrderStatus.ERROR, rSlow.status());
            assertEquals("timeout", rSlow.reason());
        } finally {
            executor.shutdownNow();
            executor.awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    @Test
    void boundedQueueCountsOverloadedSeparatelyFromBusinessRejections() throws Exception {
        BankService bank = ConcurrentBankApplication.createBank();
        ThreadPoolExecutor executor = new ThreadPoolExecutor(
                1, 2, 0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(3),
                new ThreadPoolExecutor.AbortPolicy()
        );
        TransferDispatcher dispatcher = new TransferDispatcher(bank, executor, 50);

        List<TransferOrder> accepted = new ArrayList<>();
        List<Future<TransferResult>> futures = new ArrayList<>();
        try {
            for (int i = 1; i <= 30; i++) {
                double amount = (i == 1) ? 500_000 : 10; // 1-я заявка: бизнес-отказ (нет денег)
                TransferOrder order = new TransferOrder(
                        i, new AccountNumber("0000000001"), new AccountNumber("0000000002"), amount);
                Future<TransferResult> f = dispatcher.submit(order);
                if (f != null) {
                    accepted.add(order);
                    futures.add(f);
                }
            }

            int rejectedBusiness = 0;
            for (int i = 0; i < accepted.size(); i++) {
                TransferResult r = dispatcher.collectResult(accepted.get(i).id(), futures.get(i), 2000);
                if (r.status() == TransferOrderStatus.REJECTED) {
                    rejectedBusiness++;
                }
            }

            assertTrue(dispatcher.getOverloaded() > 0);
            assertEquals(1, rejectedBusiness);
            assertEquals(30, dispatcher.getSubmitted() + dispatcher.getOverloaded());
        } finally {
            executor.shutdown();
            executor.awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    @Test
    void asyncReportCombinesStatsAndBalance() throws Exception {
        BankService bank = ConcurrentBankApplication.createBank();
        ExecutorService executor = Executors.newFixedThreadPool(2);
        AsyncBankReportService reportService = new AsyncBankReportService(executor);

        try {
            List<TransferResult> results = List.of(
                    new TransferResult(1, TransferOrderStatus.SUCCESS, null),
                    new TransferResult(2, TransferOrderStatus.REJECTED, "no money")
            );
            CompletableFuture<String> reportFuture = reportService.buildReport(results, 3, 500_000.0, bank);
            String report = reportFuture.get(2, TimeUnit.SECONDS);

            assertTrue(report.contains("=== ASYNC REPORT ==="));
            assertTrue(report.contains("success=1, rejected=1, error=0, overloaded=3"));
            assertTrue(report.contains("final=500000.0, invariant=OK"));
        } finally {
            executor.shutdown();
            executor.awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    @Test
    void asyncReportMarksIncompleteWhenBalanceFails() throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2);
        AsyncBankReportService reportService = new AsyncBankReportService(executor);

        try {
            List<TransferResult> results = List.of(
                    new TransferResult(1, TransferOrderStatus.SUCCESS, null)
            );
            CompletableFuture<String> reportFuture = reportService.buildReport(
                    results, 0, 500_000.0,
                    () -> { throw new RuntimeException("snapshot failed"); }
            );
            String report = reportFuture.get(2, TimeUnit.SECONDS);

            assertTrue(report.contains("INCOMPLETE"));
            assertTrue(report.contains("Balance: UNAVAILABLE"));
            assertFalse(report.contains("final=0.0"));
        } finally {
            executor.shutdown();
            executor.awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    @Test
    void thousandOrdersPreserveInvariantAndAccountEveryTask() throws Exception {
        BankService bank = ConcurrentBankApplication.createBank();
        double initialTotal = bank.totalBalance();
        List<TransferOrder> orders = ConcurrentBankApplication.generateOrders(1000);

        ExecutorService executor = Executors.newFixedThreadPool(4);
        TransferDispatcher dispatcher = new TransferDispatcher(bank, executor);
        ScheduledBankMonitor monitor = new ScheduledBankMonitor(bank, dispatcher, initialTotal);

        monitor.start();
        List<Future<TransferResult>> futures = new ArrayList<>();
        try {
            for (TransferOrder order : orders) {
                futures.add(dispatcher.submit(order));
            }
            executor.shutdown();

            int success = 0;
            int rejected = 0;
            int error = 0;
            for (int i = 0; i < orders.size(); i++) {
                TransferResult r = dispatcher.collectResult(orders.get(i).id(), futures.get(i), 5000);
                if (r.status() == TransferOrderStatus.SUCCESS) success++;
                else if (r.status() == TransferOrderStatus.REJECTED) rejected++;
                else error++;
            }

            assertEquals(1000, success + rejected + error);
            assertEquals(success, bank.successfulTransfers());
            assertEquals(rejected, bank.failedTransfers());
            assertEquals(initialTotal, bank.totalBalance());
        } finally {
            monitor.stop();
            executor.shutdown();
            executor.awaitTermination(5, TimeUnit.SECONDS);
        }
        assertTrue(executor.isTerminated());
    }
}