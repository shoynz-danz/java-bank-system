package bank;

import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.RejectedExecutionException;

// 28.11 этап 1-4: диспетчер заявок через ExecutorService и Callable/Future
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

    public Future<TransferResult> submit(TransferOrder order) {
        submitted.incrementAndGet();
        try {
            return executor.submit(() -> {
                workers.add(Thread.currentThread().getName());
                try {
                    if (delayMs > 0) {
                        Thread.sleep(delayMs);
                    }
                    bank.transfer(order.from(), order.to(), order.amount());
                    return new TransferResult(order.id(), TransferOrderStatus.SUCCESS, null);
                } catch (InsufficientFundsException | IllegalArgumentException | EntityNotFoundException
                         | TransferLimitExceededException | IllegalStateException e) {
                    return new TransferResult(order.id(), TransferOrderStatus.REJECTED, e.getMessage());
                } finally {
                    completed.incrementAndGet();
                }
            });
        } catch (RejectedExecutionException e) {
            submitted.decrementAndGet();
            overloaded.incrementAndGet();
            return null;
        }
    }

    public Future<TransferResult> submitTask(Callable<TransferResult> task) {
        submitted.incrementAndGet();
        return executor.submit(() -> {
            workers.add(Thread.currentThread().getName());
            try {
                return task.call();
            } finally {
                completed.incrementAndGet();
            }
        });
    }

    public TransferResult collectResult(long orderId, Future<TransferResult> future, long timeoutMs) {
        try {
            return future.get(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            return new TransferResult(orderId, TransferOrderStatus.ERROR, "timeout");
        } catch (ExecutionException e) {
            String msg = e.getCause() != null ? e.getCause().getMessage() : e.getMessage();
            return new TransferResult(orderId, TransferOrderStatus.ERROR, msg);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new TransferResult(orderId, TransferOrderStatus.ERROR, "interrupted");
        }
    }

    public int getSubmitted() {
        return submitted.get();
    }

    public int getCompleted() {
        return completed.get();
    }

    private final AtomicInteger overloaded = new AtomicInteger();

    public int getPending() {
        return submitted.get() - completed.get();
    }

    public int getUniqueWorkers() {
        return workers.size();
    }

    public int getOverloaded() {
        return overloaded.get();
    }
}