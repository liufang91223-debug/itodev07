package cn.iot.platform.inventory;

import cn.iot.platform.common.Api;
import cn.iot.platform.identity.Actor;
import java.time.LocalDate;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
public class CardTransferController {
  private final CardTransfers transfers;

  public CardTransferController(CardTransfers transfers) {
    this.transfers = transfers;
  }

  @GetMapping({"/api/v1/admin/card-transfers", "/api/v1/client/card-transfers"})
  Object list(
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int size,
      @RequestParam(required = false) String keyword,
      @RequestParam(required = false) String iccid,
      @RequestParam(required = false) String transfer_type,
      @RequestParam(required = false) String operator_name,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          LocalDate from_date,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          LocalDate to_date, @RequestParam Map<String, String> filters) {
    return transfers.list(
        Actor.current(),
        page,
        size,
        keyword,
        iccid,
        transfer_type,
        operator_name,
        from_date,
        to_date, filters);
  }

  @PostMapping("/api/v1/client/card-transfers")
  Object transfer(@RequestBody Map<String, Object> body) {
    return Api.ok(transfers.transfer(Actor.current(), body));
  }

  @PostMapping("/api/v1/client/card-transfers/import-iccids")
  Object importIccids(@RequestParam("file") MultipartFile file) {
    return Api.ok(Map.of("iccids", transfers.readIccids(Actor.current(), file)));
  }

  @GetMapping("/api/v1/client/card-transfers/form-options")
  Object options() { return transfers.options(Actor.current()); }
}
