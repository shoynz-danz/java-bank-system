package bank;

import bank.domain.AccountNumber;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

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
}