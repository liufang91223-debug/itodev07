package cn.iot.platform.carrier;

import java.time.Instant;

@FunctionalInterface
public interface CarrierCallObserver {
  record Call(long accountId, String carrier, String event, int cards, String iccid, Instant started,
              long durationMs, CarrierResponse.Error error, String vendorCode, int attempt) {}
  void record(Call call);
}
