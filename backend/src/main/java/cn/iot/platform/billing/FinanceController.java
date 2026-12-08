package cn.iot.platform.billing;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
public class FinanceController {
  private final FinanceService service;

  public FinanceController(FinanceService service) {
    this.service = service;
  }

  @GetMapping({"/api/v1/admin/recharge-orders", "/api/v1/client/recharge-orders"})
  Object list(
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int size,
      @RequestParam(required = false) String status,
      @RequestParam(required = false) String trade_no, @RequestParam Map<String,String> filters) {
    return service.recharges(Actor.current(), page, size, status, trade_no, filters);
  }

  @GetMapping("/api/v1/client/wallet")
  Object wallet() {
    return Api.ok(service.wallet(Actor.current()));
  }

  @GetMapping("/api/v1/client/credit")
  Object credit() {
    return Api.ok(service.credit(Actor.current()));
  }

  @GetMapping("/api/v1/client/credit-logs")
  Object creditLogs(
      @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size, @RequestParam Map<String,String> filters) {
    return service.creditLogs(Actor.current(), page, size, filters);
  }

  @GetMapping("/api/v1/client/credit-records")
  Object creditRecords(
      @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size, @RequestParam Map<String,String> filters) {
    return service.creditRecords(Actor.current(), page, size, filters);
  }

  @PostMapping("/api/v1/client/credit/repay")
  Object repayCredit(@RequestBody Map<String, Object> body) {
    return Api.ok(service.repayCredit(Actor.current(), body));
  }

  @PostMapping("/api/v1/client/credit/repay/{id}/payment")
  Object confirmRepayment(@PathVariable long id, @RequestBody Map<String, Object> body) {
    return Api.ok(service.confirmRepayment(Actor.current(), id, body));
  }

  @PostMapping(path = "/api/v1/client/recharge-orders", consumes = MediaType.APPLICATION_JSON_VALUE)
  @ResponseStatus(HttpStatus.CREATED)
  Object submit(@RequestBody Map<String, Object> body) {
    return Api.ok(service.submit(Actor.current(), body));
  }

  @PostMapping(path = "/api/v1/client/recharge-orders", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @ResponseStatus(HttpStatus.CREATED)
  Object submitWithVoucher(
      @RequestParam String amount,
      @RequestParam String amount_type,
      @RequestParam(defaultValue = "") String registration_note,
      @RequestParam(required = false) MultipartFile voucher) {
    return Api.ok(service.submitWithVoucher(Actor.current(), amount, amount_type, registration_note, voucher));
  }

  @GetMapping({
    "/api/v1/admin/recharge-orders/{id}/voucher",
    "/api/v1/client/recharge-orders/{id}/voucher"
  })
  ResponseEntity<byte[]> voucher(@PathVariable long id) {
    var file = service.rechargeVoucher(Actor.current(), id);
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .contentType(MediaType.parseMediaType((String) file.get("content_type")))
        .header("X-Content-Type-Options", "nosniff")
        .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
            .filename((String) file.get("file_name"), StandardCharsets.UTF_8).build().toString())
        .body((byte[]) file.get("file_content"));
  }

  @GetMapping({
    "/api/v1/admin/{resource:recharge-orders|monthly-bills}/{id}/payment-history",
    "/api/v1/client/{resource:recharge-orders|monthly-bills}/{id}/payment-history"
  })
  Object paymentHistory(@PathVariable String resource, @PathVariable long id) {
    return Api.ok(service.paymentHistory(Actor.current(), resource, id));
  }

  @PostMapping("/api/v1/client/recharge-orders/{id}/payment")
  Object confirmRecharge(@PathVariable long id, @RequestBody Map<String, Object> body) {
    return Api.ok(service.confirmRecharge(Actor.current(), id, body));
  }

  @PutMapping("/api/v1/admin/recharge-orders/{id}/approve")
  Object approve(@PathVariable long id, @RequestBody Map<String, Object> body) {
    return Api.ok(service.approve(Actor.current(), id, body));
  }

  @PutMapping("/api/v1/admin/recharge-orders/{id}/reject")
  Object reject(@PathVariable long id, @RequestBody Map<String, Object> body) {
    Values.only(body, java.util.Set.of("remark"));
    service.reject(Actor.current(), id, Values.text(body, "remark", 500, true));
    return Api.ok(Map.of("id", id, "status", "rejected"));
  }

  @PostMapping({"/api/v1/client/monthly-bills/{id}/pay", "/api/v1/admin/monthly-bills/{id}/pay"})
  Object pay(@PathVariable long id, @RequestBody Map<String, Object> body) {
    return Api.ok(service.payBill(Actor.current(), id, body));
  }
}
