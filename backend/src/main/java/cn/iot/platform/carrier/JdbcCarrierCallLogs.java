package cn.iot.platform.carrier;

import cn.iot.platform.common.Db;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.*;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.*;

@Component
public class JdbcCarrierCallLogs implements CarrierCallObserver {
  private final Db db;
  private final ObjectMapper json;
  public JdbcCarrierCallLogs(Db db, ObjectMapper json) { this.db = db; this.json = json; }
  @Override
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public void record(Call call) {
    var row = new LinkedHashMap<String, Object>();
    row.put("carrier_account_id", call.accountId()); row.put("carrier_type", call.carrier());
    row.put("event_name", call.event()); row.put("iccid", call.iccid());
    row.put("status", call.error() == CarrierResponse.Error.NONE ? "成功" : "失败");
    row.put("retry_count", call.attempt());
    row.put("actual_start_time", LocalDateTime.ofInstant(call.started(), CmccClient.ZONE));
    row.put("actual_end_time", LocalDateTime.ofInstant(call.started().plusMillis(call.durationMs()), CmccClient.ZONE));
    try {
      row.put("event_content", json.writeValueAsString(Map.of("card_count", call.cards(),
          "duration_ms", call.durationMs(), "error", call.error().name(),
          "vendor_code", CarrierResponse.safeCode(call.vendorCode()))));
    } catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw new IllegalStateException("Cannot encode carrier call metadata"); }
    row.put("fail_reason", call.error() == CarrierResponse.Error.NONE ? null : call.error().name());
    db.insert("api_call_logs", row);
  }
}
