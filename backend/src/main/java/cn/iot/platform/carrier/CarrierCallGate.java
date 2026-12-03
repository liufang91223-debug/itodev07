package cn.iot.platform.carrier;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import static cn.iot.platform.carrier.CarrierContracts.*;

/** One process-wide account bucket; a slot and rate permit are granted together. */
public final class CarrierCallGate {
  private static final class Bucket {
    double permits;
    int rate, inFlight;
    long refilled = System.nanoTime(), sequence;
    final PriorityQueue<Waiter> waiting = new PriorityQueue<>(Comparator
        .comparingInt((Waiter w) -> -w.priority).thenComparingLong(w -> w.sequence));
    Bucket(int rate) { this.rate = rate; permits = rate; }
  }
  private record Waiter(int priority, long sequence) {}
  private final Map<Long, Bucket> buckets = new ConcurrentHashMap<>();
  private final long timeout;
  public CarrierCallGate() { this(Duration.ofSeconds(30)); }
  CarrierCallGate(Duration timeout) { this.timeout = timeout.toNanos(); }
  public Permit acquire(Account account, Priority priority) {
    var b = buckets.computeIfAbsent(account.id(), ignored -> new Bucket(account.rate()));
    synchronized (b) {
      var waiter = new Waiter(priority.value, b.sequence++);
      b.waiting.add(waiter);
      long deadline = System.nanoTime() + timeout;
      try {
        while (true) {
          long now = System.nanoTime();
          b.permits = Math.min(account.rate(), b.permits + (now - b.refilled) / 1e9 * b.rate);
          b.rate = account.rate(); b.refilled = now;
          if (b.waiting.peek() == waiter && b.inFlight < Math.max(1, account.concurrency())
              && (account.rate() == 0 || b.permits >= 1)) {
            if (account.rate() != 0) b.permits--;
            b.inFlight++;
            b.waiting.remove(); b.notifyAll();
            return new Permit(b);
          }
          long remaining = deadline - now;
          if (remaining <= 0) throw BaseCarrierClient.failure("运营商请求排队超时", "rate_wait_timeout");
          TimeUnit.NANOSECONDS.timedWait(b, Math.min(remaining, TimeUnit.MILLISECONDS.toNanos(25)));
        }
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw BaseCarrierClient.failure("运营商请求已中断", "interrupted");
      } finally { b.waiting.remove(waiter); b.notifyAll(); }
    }
  }
  public static final class Permit implements AutoCloseable {
    private final Bucket bucket;
    private boolean closed;
    private Permit(Bucket bucket) { this.bucket = bucket; }
    public void close() {
      synchronized (bucket) {
        if (!closed) { closed = true; bucket.inFlight--; bucket.notifyAll(); }
      }
    }
  }
}
