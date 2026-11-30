package bank;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.function.Supplier;

// 28.11 этап 6: параллельный расчёт двух частей отчёта через CompletableFuture
public class AsyncBankReportService {

    private final ExecutorService executor;

    public AsyncBankReportService(ExecutorService executor) {
        this.executor = executor;
    }

    public CompletableFuture<String> buildReport(
            List<TransferResult> results,
            int overloaded,
            double expectedTotal,
            BankService bank) {
        return buildReport(results, overloaded, expectedTotal, bank::totalBalance);
    }

    public CompletableFuture<String> buildReport(
            List<TransferResult> results,
            int overloaded,
            double expectedTotal,
            Supplier<Double> balanceSupplier) {

        CompletableFuture<String> statsFuture = CompletableFuture.supplyAsync(() -> {
            int success = 0;
            int rejected = 0;
            int error = 0;
            for (TransferResult r : results) {
                if (r.status() == TransferOrderStatus.SUCCESS) success++;
                else if (r.status() == TransferOrderStatus.REJECTED) rejected++;
                else error++;
            }
            return "Stats: success=" + success
                    + ", rejected=" + rejected
                    + ", error=" + error
                    + ", overloaded=" + overloaded;
        }, executor).handle((res, ex) -> {
            if (ex != null) {
                return "Stats: UNAVAILABLE (" + rootMessage(ex) + ") [INCOMPLETE]";
            }
            return res;
        });

        CompletableFuture<String> balanceFuture = CompletableFuture.supplyAsync(() -> {
            double finalTotal = balanceSupplier.get();
            String invariant = Double.compare(expectedTotal, finalTotal) == 0 ? "OK" : "BROKEN";
            return "Balance: initial=" + expectedTotal + ", final=" + finalTotal + ", invariant=" + invariant;
        }, executor).handle((res, ex) -> {
            if (ex != null) {
                // не подменяем баланс нулём — явно помечаем источник недоступным
                return "Balance: UNAVAILABLE (" + rootMessage(ex) + ") [INCOMPLETE]";
            }
            return res;
        });

        return statsFuture.thenCombine(balanceFuture, (statsPart, balancePart) -> {
            boolean incomplete = statsPart.contains("[INCOMPLETE]") || balancePart.contains("[INCOMPLETE]");
            String header = incomplete ? "=== ASYNC REPORT (INCOMPLETE) ===" : "=== ASYNC REPORT ===";
            return header + "\n" + statsPart + "\n" + balancePart;
        });
    }

    private String rootMessage(Throwable ex) {
        Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
        return cause.getMessage() != null ? cause.getMessage() : cause.getClass().getSimpleName();
    }
}