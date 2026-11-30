package bank;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicInteger;

// 28.11 этап 1-2: диспетчер заявок + учёт потоков пула
public class TransferDispatcher {

    private final BankService bank;
    private final ExecutorService executor;
    private final long delayMs;
    private final AtomicInteger submitted = new AtomicInteger();
    private final AtomicInteger completed = new AtomicInteger();
    private final Set<String> workers = ConcurrentHashMap.newKeySet();

    public TransferDispatcher(BankService bank, ExecutorService executor) {
        this(bank, executor, 0);
    }

    public TransferDispatcher(BankService bank, ExecutorService executor, long delayMs) {
        this.bank = bank;
        this.executor = executor;
        this.delayMs = delayMs;
    }

    public void dispatch(TransferOrder order) {
        submitted.incrementAndGet();
        executor.execute(() -> {
            String name = Thread.currentThread().getName();
            workers.add(name);

            if (order.id() <= 5) {
                System.out.println("заявка " + order.id() + " -> " + name);
            }
            try {
                if (delayMs > 0) {
                    Thread.sleep(delayMs);
                }
                bank.transfer(order.from(), order.to(), order.amount());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (RuntimeException ignored) {
            } finally {
                completed.incrementAndGet();
            }
        });
    }

    public int getSubmitted() {
        return submitted.get();
    }

    public int getCompleted() {
        return completed.get();
    }

    public int getUniqueWorkers() {
        return workers.size();
    }

    public int getPending() {
        return submitted.get() - completed.get();
    }
}