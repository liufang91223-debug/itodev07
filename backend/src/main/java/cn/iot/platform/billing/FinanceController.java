package cn.iot.platform.billing;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import java.util.Map;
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
      @RequestParam(required = false) String trade_no) {
    return service.recharges(Actor.current(), page, size, status, trade_no);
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
      @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size) {
    return service.creditLogs(Actor.current(), page, size);
  }

  @GetMapping("/api/v1/client/credit-records")
  Object creditRecords(
      @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size) {
    return service.creditRecords(Actor.current(), page, size);
  }

  @PostMapping("/api/v1/client/credit/repay")
  Object repayCredit(@RequestBody Map<String, Object> body) {
    return Api.ok(service.repayCredit(Actor.current(), body));
  }

  @PostMapping("/api/v1/client/recharge-orders")
  @ResponseStatus(HttpStatus.CREATED)
  Object submit(@RequestBody Map<String, Object> body) {
    return Api.ok(service.submit(Actor.current(), body));
  }

  @PutMapping("/api/v1/admin/recharge-orders/{id}/approve")
  Object approve(@PathVariable long id) {
    return Api.ok(service.approve(Actor.current(), id));
  }

  @PutMapping("/api/v1/admin/recharge-orders/{id}/reject")
  Object reject(@PathVariable long id, @RequestBody Map<String, Object> body) {
    Values.only(body, java.util.Set.of("remark"));
    service.reject(Actor.current(), id, Values.text(body, "remark", 500, true));
    return Api.ok(Map.of("id", id, "status", "rejected"));
  }

  @PostMapping("/api/v1/client/monthly-bills/{id}/pay")
  Object pay(@PathVariable long id) {
    return Api.ok(service.payBill(Actor.current(), id));
  }
}
