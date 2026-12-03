package cn.iot.platform.carrier;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/** Only a declared single-card fallback uses this circuit. No automatic batch downgrade exists. */
public final class CarrierFallbackCircuit {
  private static final class State { int failures; long blockedUntil, generation; boolean probe; }
  private final Map<String, State> states = new ConcurrentHashMap<>();
  private final int threshold;
  private final long cooldown;
  private final LongSupplier nanoTime;
  public CarrierFallbackCircuit() { this(3, Duration.ofMinutes(1), System::nanoTime); }
  CarrierFallbackCircuit(int threshold, Duration cooldown, LongSupplier nanoTime) {
    this.threshold = threshold; this.cooldown = cooldown.toNanos(); this.nanoTime = nanoTime;
  }
  private State state(long id, String channel) { return states.computeIfAbsent(id + ":" + channel, ignored -> new State()); }
  public long acquire(long id, String channel) {
    var s = state(id, channel);
    synchronized (s) {
      if (s.blockedUntil == 0) return s.generation;
      if (nanoTime.getAsLong() < s.blockedUntil || s.probe)
        throw BaseCarrierClient.failure("逐卡兜底通道熔断中，请稍后重试", "circuit_open");
      s.probe = true;
      return s.generation;
    }
  }
  public void cancel(long id, String channel, long generation) {
    var s = state(id, channel);
    synchronized (s) { if (s.generation == generation) s.probe = false; }
  }
  public void complete(long id, String channel, long generation, CarrierResponse.Error error) {
    var s = state(id, channel);
    synchronized (s) {
      if (generation != s.generation) return; // Ignore late successes from before the circuit opened.
      if (error.systemic()) {
        if (++s.failures >= threshold) { s.blockedUntil = nanoTime.getAsLong() + cooldown; s.generation++; }
      } else if (error == CarrierResponse.Error.RATE_LIMITED) {
        // Stop fallback immediately on rate limiting, regardless of the failure threshold.
        s.blockedUntil = nanoTime.getAsLong() + cooldown; s.generation++;
      } else { s.failures = 0; s.blockedUntil = 0; }
      s.probe = false;
    }
  }
}
