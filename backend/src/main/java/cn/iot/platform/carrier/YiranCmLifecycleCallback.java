package cn.iot.platform.carrier;

import cn.iot.platform.common.Db;
import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
public class YiranCmLifecycleCallback {
  public static final String PATH = "/api/v1/callbacks/yiran-cm/notify/sim_phase_status/change";

  private final Db db;
  private final String appId;
  private final String secret;

  public YiranCmLifecycleCallback(Db db, @Value("${YIRAN_CM_APP_ID:}") String appId,
      @Value("${YIRAN_CM_APP_SECRET:}") String secret) {
    this.db = db;
    this.appId = appId;
    this.secret = secret;
  }

  @PostMapping(path = PATH, consumes = "application/json", produces = "application/json")
  @Transactional
  public ResponseEntity<Map<String, String>> receive(
      @RequestHeader(value = "AppId", defaultValue = "") String sender,
      @RequestHeader(value = "TransId", defaultValue = "") String transaction,
      @RequestHeader(value = "Timestamp", defaultValue = "") String timestamp,
      @RequestHeader(value = "Ciphertext", defaultValue = "") String ciphertext,
      @RequestBody JsonNode body) {
    String code = authenticate(appId, secret, sender, transaction, timestamp, ciphertext, Clock.systemUTC().millis());
    if (!"000".equals(code)) return reply(code, "Authentication failed");

    String iccid = body.path("iccid").asText("");
    String from = body.path("fromPhaseStatus").asText("");
    String to = body.path("toPhaseStatus").asText("");
    String time = body.path("phaseStatusTime").asText("");
    LocalDateTime changed = time.matches("[0-9]{14}") ? CmccClient.parseTime(time) : null;
    if (!body.path("iccid").isTextual() || !YiranCmClient.validIccid(iccid)
        || !body.path("fromPhaseStatus").isTextual() || !body.path("toPhaseStatus").isTextual()
        || (body.hasNonNull("phaseStatusTime") && !body.path("phaseStatusTime").isTextual())
        || YiranCmReadings.phaseLabel(from) == null || YiranCmReadings.phaseLabel(to) == null
        || (!time.isEmpty() && changed == null)) return reply("500", "Invalid lifecycle notification");

    var args = new HashMap<String, Object>(Map.of("app", sender, "transaction", transaction,
        "iccid", iccid, "from", from, "to", to, "payload", body.toString()));
    args.put("changed", changed);
    db.update("""
        INSERT INTO yiran_cm_lifecycle_notifications
          (app_id,transaction_id,iccid,from_status,to_status,event_time,payload)
        VALUES (:app,:transaction,:iccid,:from,:to,:changed,:payload)
        ON DUPLICATE KEY UPDATE transaction_id=yiran_cm_lifecycle_notifications.transaction_id
        """, args);
    var event = db.one("""
        SELECT processing_status, CAST(payload=CAST(:payload AS JSON) AS SIGNED) AS same_payload
        FROM yiran_cm_lifecycle_notifications
        WHERE app_id=:app AND transaction_id=:transaction FOR UPDATE
        """, args);
    if (((Number) event.get("same_payload")).intValue() != 1) return reply("501", "Transaction already used");
    if ("pending".equals(event.get("processing_status"))) apply(args, changed, to);
    return reply("000", "success");
  }

  private void apply(Map<String, Object> args, LocalDateTime changed, String to) {
    var cards = db.rows("""
        SELECT DISTINCT c.id, a.id AS account
        FROM cards c JOIN sim_card_inventories i ON i.card_id=c.id
        JOIN carrier_accounts a ON a.id=i.carrier_account_id
        LEFT JOIN external_api_categories e ON e.code=a.external_api_category
        WHERE c.iccid=:iccid AND BINARY c.iccid=BINARY :iccid AND c.deleted_at IS NULL
          AND a.status=1 AND a.api_enabled=1 AND a.account_type='第三方API'
          AND (e.handler='YIRAN_CM' OR (NULLIF(a.external_api_category,'') IS NULL AND a.api_adapter='YIRAN_CM'))
        """, args);
    args.put("account", null);
    String status = "unmatched";
    if (cards.size() == 1) {
      var card = cards.getFirst();
      args.put("account", card.get("account"));
      args.put("card", card.get("id"));
      status = "needs_verification";
      if (changed != null) {
        args.put("label", YiranCmReadings.phaseLabel(to));
        int written = db.update("""
            UPDATE cards c SET carrier_card_status=:label, carrier_status_changed_at=:changed,
              yiran_cm_callback_applied_at=NOW(6), carrier_status_missing_hits=0, updated_at=NOW(6)
            WHERE c.id=:card AND c.deleted_at IS NULL
              AND (c.carrier_status_changed_at IS NULL OR c.carrier_status_changed_at<:changed)
              AND EXISTS (SELECT 1 FROM sim_card_inventories i
                WHERE i.card_id=c.id AND i.carrier_account_id=:account)
            """, args);
        status = written == 0 ? "unchanged" : "applied";
        if (written > 0) db.update("""
            UPDATE sim_card_inventories SET carrier_status=:label, data_update_time=NOW(6), updated_at=NOW(6)
            WHERE card_id=:card AND carrier_account_id=:account
            """, args);
      }
    }
    args.put("status", status);
    db.update("""
        UPDATE yiran_cm_lifecycle_notifications SET account_id=:account, processing_status=:status
        WHERE app_id=:app AND transaction_id=:transaction
        """, args);
  }

  @ExceptionHandler(org.springframework.dao.DataAccessException.class)
  public ResponseEntity<Map<String, String>> storageFailure() {
    return ResponseEntity.status(503).body(Map.of("code", "999", "mesg", "System Error"));
  }

  @ExceptionHandler(org.springframework.http.converter.HttpMessageNotReadableException.class)
  public ResponseEntity<Map<String, String>> invalidBody() {
    return reply("500", "Invalid lifecycle notification");
  }

  static String authenticate(String app, String secret, String sender, String transaction, String timestamp,
      String ciphertext, long now) {
    if (app.isBlank() || secret.isBlank() || !app.equals(sender)) return "401";
    if (!transaction.matches("[!-~]{1,50}")) return "500";
    if (!timestamp.matches("[0-9]{13}") || Math.abs(now - Long.parseLong(timestamp)) > 600_000) return "502";
    if (!ciphertext.matches("[0-9a-fA-F]{32}")) return "403";
    String expected = YiranCmClient.signature(app, transaction, timestamp, secret);
    return MessageDigest.isEqual(expected.getBytes(StandardCharsets.US_ASCII),
        ciphertext.toLowerCase(java.util.Locale.ROOT).getBytes(StandardCharsets.US_ASCII)) ? "000" : "403";
  }

  private static ResponseEntity<Map<String, String>> reply(String code, String message) {
    return ResponseEntity.ok(Map.of("code", code, "mesg", message));
  }
}
