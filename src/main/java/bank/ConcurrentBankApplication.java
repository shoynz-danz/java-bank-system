package bank;

import bank.domain.AccountNumber;
import bank.domain.BankAccount;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.Future;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;

// 28.11 этап 2: сравнение single, fixed и cached на одинаковой нагрузке
public class ConcurrentBankApplication {

    public static void main(String[] args) throws InterruptedException {
        if (args.length > 0 && "overload".equals(args[0])) {
            runOverloadDemo();
            return;
        }

        List<TransferOrder> orders = generateOrders(1000);
        BankService bank = createBank();
        double initialTotal = bank.totalBalance();

        ExecutorService executor = Executors.newFixedThreadPool(4);
        TransferDispatcher dispatcher = new TransferDispatcher(bank, executor, 5);
        ScheduledBankMonitor monitor = new ScheduledBankMonitor(bank, dispatcher, initialTotal);

        List<Future<TransferResult>> futures = new ArrayList<>();
        List<TransferResult> results = new ArrayList<>();

        monitor.start();
        try {
            for (TransferOrder order : orders) {
                futures.add(dispatcher.submit(order));
            }
            for (int i = 0; i < orders.size(); i++) {
                results.add(dispatcher.collectResult(orders.get(i).id(), futures.get(i), 5000));
            }
        } finally {
            executor.shutdown();
            executor.awaitTermination(30, TimeUnit.SECONDS);
            monitor.stop();
        }

        int success = 0;
        int rejected = 0;
        int error = 0;
        for (TransferResult r : results) {
            if (r.status() == TransferOrderStatus.SUCCESS) success++;
            else if (r.status() == TransferOrderStatus.REJECTED) rejected++;
            else error++;
        }

        double finalTotal = bank.totalBalance();
        System.out.println("RESULTS: SUCCESS=" + success + ", REJECTED=" + rejected + ", ERROR=" + error);
        System.out.println("total: " + initialTotal + " -> " + finalTotal);
    }

    static void runExperiment(String mode, List<TransferOrder> orders, long delayMs)
            throws InterruptedException {
        BankService bank = createBank();
        double initialTotal = bank.totalBalance();

        ExecutorService executor = switch (mode) {
            case "single" -> Executors.newSingleThreadExecutor();
            case "fixed" -> Executors.newFixedThreadPool(4);
            case "cached" -> Executors.newCachedThreadPool();
            default -> throw new IllegalArgumentException("неизвестный режим: " + mode);
        };

        TransferDispatcher dispatcher = new TransferDispatcher(bank, executor, delayMs);
        long start = System.currentTimeMillis();

        try {
            for (TransferOrder order : orders) {
                dispatcher.dispatch(order);
            }
        } finally {
            executor.shutdown();
            executor.awaitTermination(60, TimeUnit.SECONDS);
        }

        long elapsed = System.currentTimeMillis() - start;
        double finalTotal = bank.totalBalance();

        System.out.println("=== режим: " + mode + " ===");
        System.out.println("время: " + elapsed + " ms");
        System.out.println("потоков: " + dispatcher.getUniqueWorkers());
        System.out.println("completed: " + dispatcher.getCompleted() + "/" + dispatcher.getSubmitted());
        System.out.println("total: " + initialTotal + " -> " + finalTotal);
        System.out.println();
    }

    static BankService createBank() {
        Repository<AccountNumber, BankAccount> repo = new InMemoryRepository<>();
        TransferService transferService = new TransferService(new NoCommission(), msg -> {});
        BankService bank = new BankService(repo, transferService);

        bank.openAccount(new DebitAccount("0000000001", "Ivan", 100_000));
        bank.openAccount(new DebitAccount("0000000002", "Anna", 100_000));
        bank.openAccount(new DebitAccount("0000000003", "Petr", 100_000));
        bank.openAccount(new DebitAccount("0000000004", "Maria", 100_000));
        bank.openAccount(new DebitAccount("0000000005", "Alex", 100_000));
        return bank;
    }

    static List<TransferOrder> generateOrders(int count) {
        AccountNumber[] accs = {
                new AccountNumber("0000000001"),
                new AccountNumber("0000000002"),
                new AccountNumber("0000000003"),
                new AccountNumber("0000000004"),
                new AccountNumber("0000000005")
        };
        AccountNumber badAcc = new AccountNumber("9999999999");

        List<TransferOrder> list = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            AccountNumber from = accs[i % accs.length];
            AccountNumber to = accs[(i + 1) % accs.length];

            if (i % 50 == 0) {
                list.add(new TransferOrder(i, from, to, -100));
            } else if (i % 50 == 1) {
                list.add(new TransferOrder(i, from, badAcc, 50));
            } else if (i % 50 == 2) {
                list.add(new TransferOrder(i, from, to, 200_000));
            } else {
                list.add(new TransferOrder(i, from, to, 10));
            }
        }
        return list;
    }

    static void runOverloadDemo() throws InterruptedException {
        BankService bank = createBank();
        List<TransferOrder> orders = generateOrders(200);

        ThreadPoolExecutor executor = new ThreadPoolExecutor(
                2,
                4,
                0L,
                TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(10),
                new ThreadPoolExecutor.AbortPolicy()
        );
        TransferDispatcher dispatcher = new TransferDispatcher(bank, executor, 20);

        List<TransferOrder> accepted = new ArrayList<>();
        List<Future<TransferResult>> futures = new ArrayList<>();

        try {
            for (TransferOrder order : orders) {
                Future<TransferResult> f = dispatcher.submit(order);
                if (f != null) {
                    accepted.add(order);
                    futures.add(f);
                }
            }
            for (int i = 0; i < accepted.size(); i++) {
                dispatcher.collectResult(accepted.get(i).id(), futures.get(i), 5000);
            }
        } finally {
            executor.shutdown();
            executor.awaitTermination(30, TimeUnit.SECONDS);
        }

        System.out.println("=== OVERLOAD DEMO ===");
        System.out.println("total orders: " + orders.size());
        System.out.println("accepted:     " + dispatcher.getSubmitted());
        System.out.println("overloaded:   " + dispatcher.getOverloaded());
        System.out.println("completed:    " + dispatcher.getCompleted());
    }
}