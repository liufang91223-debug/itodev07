package cn.iot.platform.carrier;

import cn.iot.platform.common.Api;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import static cn.iot.platform.carrier.CarrierContracts.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CarrierInfrastructureTest {
  final CmccClient.Account account = new CmccClient.Account(1, "appid_password", "app", "secret", "", "", 0, 1);
  @Test void normalizesAliasesAndRefusesUnimplementedCarriers() {
    var client = mock(CmccClient.class);
    when(client.capabilities()).thenReturn(Map.of("status", true, "pcc", false));
    when(client.endpoints()).thenReturn(List.of());
    var registry = new CarrierRegistry(client);
    assertSame(client, registry.require(" 中国移动集团 ", CmccClient.class));
    assertEquals(true, registry.describe("中国移动").get("implemented"));
    assertEquals(false, registry.describe("中国电信").get("implemented"));
    assertThrows(Api.Failure.class, () -> registry.require("电信", CmccClient.class));
    assertEquals("第三方中国业务", normalizeCarrierType("第三方中国业务"));
  }
  @Test void respectsPerEndpointAndPerAuthBatchLimits() {
    var endpoint = new Endpoint("monthly", "/query/monthly", 100, 20);
    endpoint.validate("appid_password", 100); endpoint.validate("ak_sk", 20);
    assertThrows(Api.Failure.class, () -> endpoint.validate("ak_sk", 21));
    assertThrows(Api.Failure.class, () -> endpoint.validate("appid_password", 101));
    assertThrows(Api.Failure.class, () -> endpoint.validate("ak_sk", -1));
  }
  @Test void errorSemanticsAreEndpointSpecificAndMessagesCannotLeakTokens() {
    assertEquals(CarrierResponse.Error.NONE, CarrierResponse.classify("14008", "/query/changeable-sim-date"));
    assertEquals(CarrierResponse.Error.EMPTY_RESULT, CarrierResponse.classify("14008", "/query/sim-data-usage-inpool"));
    assertEquals(CarrierResponse.Error.NOT_FOUND, CarrierResponse.classify("10001", "/query/sim-card-info/batch"));
    assertEquals(CarrierResponse.Error.UPSTREAM, CarrierResponse.classify("10001", "/query/sim-status"));
    var response = CarrierResponse.cmcc(Map.of("code", "12021", "msg", "private-token", "data", Map.of()), true, "/query/sim-status");
    assertEquals(CarrierResponse.Error.AUTH_EXPIRED, response.error());
    assertFalse(response.message().contains("private-token"));
    assertEquals(Set.of("status", "message", "result"), response.envelope().keySet());
  }
  @Test void higherPriorityWaiterRunsBeforeQueuedPollingAndAccountsAreIndependent() throws Exception {
    var gate = new CarrierCallGate(Duration.ofSeconds(3));
    var order = new CopyOnWriteArrayList<Integer>();
    var hold = gate.acquire(account, Priority.MANUAL);
    Thread polling = Thread.ofVirtual().start(() -> { try (var p = gate.acquire(account, Priority.POLLING)) { order.add(0); } });
    awaitQueued(polling);
    Thread diagnostic = Thread.ofVirtual().start(() -> { try (var p = gate.acquire(account, Priority.DIAGNOSIS)) { order.add(3); } });
    awaitQueued(diagnostic);
    var another = new CmccClient.Account(2, "ak_sk", "", "", "ak", "sk", 0, 1);
    try (var ignored = gate.acquire(another, Priority.POLLING)) { assertTrue(order.isEmpty()); }
    hold.close(); polling.join(3000); diagnostic.join(3000);
    assertFalse(polling.isAlive()); assertFalse(diagnostic.isAlive());
    assertEquals(List.of(3, 0), order);
  }
  @Test void rateBucketIsSharedAndQueueTimeoutDoesNotLeakConcurrency() throws Exception {
    var gate = new CarrierCallGate(Duration.ofMillis(150));
    try (var hold = gate.acquire(account, Priority.MANUAL)) {
      assertThrows(Api.Failure.class, () -> gate.acquire(account, Priority.MANUAL));
    }
    try (var ignored = gate.acquire(account, Priority.MANUAL)) { /* timed out waiter removed */ }
    var limited = new CmccClient.Account(3, "ak_sk", "", "", "ak", "sk", 1, 1);
    var rateGate = new CarrierCallGate(Duration.ofSeconds(3));
    try (var ignored = rateGate.acquire(limited, Priority.MANUAL)) {}
    long start = System.nanoTime();
    try (var ignored = rateGate.acquire(limited, Priority.MANUAL)) {}
    assertTrue(System.nanoTime() - start >= Duration.ofMillis(800).toNanos());
  }
  @Test void interruptedWaiterIsRemovedAndItsInterruptFlagSurvives() throws Exception {
    var gate = new CarrierCallGate();
    var interrupted = new CompletableFuture<Boolean>();
    try (var hold = gate.acquire(account, Priority.MANUAL)) {
      Thread t = Thread.ofVirtual().start(() -> {
        try { gate.acquire(account, Priority.POLLING).close(); interrupted.complete(false); }
        catch (Api.Failure failure) { interrupted.complete(Thread.currentThread().isInterrupted()); }
      });
      awaitQueued(t); t.interrupt();
      assertTrue(interrupted.get(1, TimeUnit.SECONDS));
    }
    try (var ignored = gate.acquire(account, Priority.MANUAL)) {}
  }
  @Test void fallbackCircuitStopsSystemicFailuresAllowsOneProbeAndIgnoresCardNotFound() {
    var time = new AtomicLong(1);
    var circuit = new CarrierFallbackCircuit(2, Duration.ofSeconds(1), time::get);
    for (int i = 0; i < 5; i++) complete(circuit, 1, CarrierResponse.Error.NOT_FOUND);
    long stale = circuit.acquire(1, "status");
    for (int i = 0; i < 2; i++) complete(circuit, 1, CarrierResponse.Error.TRANSPORT);
    circuit.complete(1, "status", stale, CarrierResponse.Error.NONE);
    assertThrows(Api.Failure.class, () -> circuit.acquire(1, "status"));
    complete(circuit, 2, CarrierResponse.Error.NONE);
    time.addAndGet(Duration.ofSeconds(2).toNanos()); long probe = circuit.acquire(1, "status");
    assertThrows(Api.Failure.class, () -> circuit.acquire(1, "status"));
    circuit.complete(1, "status", probe, CarrierResponse.Error.NONE);
    complete(circuit, 1, CarrierResponse.Error.RATE_LIMITED);
    assertThrows(Api.Failure.class, () -> circuit.acquire(1, "status"));
  }
  private static void complete(CarrierFallbackCircuit circuit, long id, CarrierResponse.Error error) {
    long generation = circuit.acquire(id, "status"); circuit.complete(id, "status", generation, error);
  }

  private static void awaitQueued(Thread t) throws InterruptedException {
    long end = System.nanoTime() + Duration.ofSeconds(1).toNanos();
    while (t.getState() != Thread.State.TIMED_WAITING && System.nanoTime() < end) Thread.sleep(1);
    assertEquals(Thread.State.TIMED_WAITING, t.getState());
  }
}
