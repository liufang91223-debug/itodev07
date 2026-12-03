package cn.iot.platform.carrier;

import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import static cn.iot.platform.carrier.CarrierContracts.*;

/** Shared transport governance, deliberately without dozens of unsupported abstract methods. */
public abstract class BaseCarrierClient {
  private final CarrierCallGate gate;
  private CarrierSharedQuota shared;
  @org.springframework.beans.factory.annotation.Autowired
  public void sharedQuota(CarrierSharedQuota shared) { this.shared=shared; }
  private final CarrierFallbackCircuit circuit;
  private final CarrierCallObserver observer;
  protected BaseCarrierClient(CarrierCallGate gate, CarrierFallbackCircuit circuit, CarrierCallObserver observer) {
    this.gate = gate; this.circuit = circuit; this.observer = observer;
  }
  public abstract String carrierType();
  public abstract Map<String, Boolean> capabilities();
  public abstract List<Endpoint> endpoints();
  protected CarrierResponse execute(Account account, Endpoint endpoint, int cards, String iccid, Context context,
                                    int attempt, Function<Runnable, CarrierResponse> send) {
    endpoint.validate(account.method(), cards);
    // Obtain auth before this method: recursive token requests must never hold a business slot.
    try (var permit = gate.acquire(account, context.priority());
         var distributed = shared == null ? (AutoCloseable) () -> {} : shared.acquire(account)) {
      Long generation = context.singleCardFallback() ? circuit.acquire(account.id(), endpoint.event()) : null;
      Instant[] started = new Instant[1];
      long[] nano = new long[1];
      Runnable markSent = () -> { started[0] = Instant.now(); nano[0] = System.nanoTime(); };
      CarrierResponse.Error error = CarrierResponse.Error.TRANSPORT;
      String vendor = "transport_error";
      try {
        CarrierResponse response = send.apply(markSent);
        error = response.error(); vendor = response.status();
        if (error == CarrierResponse.Error.RATE_LIMITED && shared != null) shared.cooldown(account.id());
        return response;
      } catch (CarrierFailure failure) {
        error = failure.error; vendor = failure.vendorCode;
        if (error == CarrierResponse.Error.RATE_LIMITED && shared != null) shared.cooldown(account.id());
        throw failure;
      } finally {
        if (generation != null) {
          if (started[0] == null) circuit.cancel(account.id(), endpoint.event(), generation);
          else circuit.complete(account.id(), endpoint.event(), generation, error);
        }
        try {
          if (started[0] != null) observer.record(new CarrierCallObserver.Call(account.id(), carrierType(), endpoint.event(), cards, iccid,
              started[0], Math.max(0, (System.nanoTime() - nano[0]) / 1_000_000), error, vendor, attempt));
        } catch (RuntimeException logFailure) {
          // A failed log write must not trigger another vendor call. Never log exception messages/URLs.
          org.slf4j.LoggerFactory.getLogger(BaseCarrierClient.class).error(
              "Carrier call log write failed: account={}, event={}", account.id(), endpoint.event());
        }
      }
    } catch (RuntimeException e) { throw e; } catch (Exception e) { throw failure("接口额度释放失败", "transport_error"); }
  }
  static CarrierFailure failure(String message, String code) { return new CarrierFailure(message, code); }
  public static class CarrierFailure extends cn.iot.platform.common.Api.Failure {
    public final CarrierResponse.Error error;
    public final String vendorCode;
    CarrierFailure(String message, String code) {
      this(message, code, CarrierResponse.classify(code, ""));
    }
    CarrierFailure(String message, String code, CarrierResponse.Error error) {
      super(502, 5002, message + "（" + CarrierResponse.safeCode(code) + "）");
      this.vendorCode = CarrierResponse.safeCode(code); this.error = error;
    }
  }
}
