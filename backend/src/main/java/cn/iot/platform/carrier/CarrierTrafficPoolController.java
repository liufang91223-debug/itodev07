package cn.iot.platform.carrier;

import cn.iot.platform.catalog.ResourceController;
import cn.iot.platform.identity.Actor;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping({"/api/v1/admin/carrier-traffic-pools", "/api/v1/admin/pools"})
public class CarrierTrafficPoolController {
  private final CarrierTrafficPools service;

  public CarrierTrafficPoolController(CarrierTrafficPools service) {
    this.service = service;
  }

  @GetMapping
  Object list(
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int size,
      @RequestParam(required = false) String keyword,
      @RequestParam(required = false) String status,
      @RequestParam(name = "supplier_id", required = false) Long supplierId,
      @RequestParam(name = "carrier_account_id", required = false) Long accountId) {
    return service.list(Actor.current(), page, size, keyword, status, supplierId, accountId);
  }

  @GetMapping("/filter-options")
  Object options() {
    return service.options(Actor.current());
  }

  @GetMapping("/{id:[0-9]+}")
  Object detail(@PathVariable long id) {
    return service.detail(Actor.current(), id);
  }

  @GetMapping("/{id:[0-9]+}/cards")
  Object cards(
      @PathVariable long id,
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int size,
      @RequestParam(required = false) String keyword) {
    return service.cards(Actor.current(), id, page, size, keyword);
  }

  @GetMapping("/export")
  ResponseEntity<String> export(
      @RequestParam(required = false) String keyword,
      @RequestParam(required = false) String status,
      @RequestParam(name = "supplier_id", required = false) Long supplierId,
      @RequestParam(name = "carrier_account_id", required = false) Long accountId) {
    var rows = service.export(Actor.current(), keyword, status, supplierId, accountId);
    var columns = new LinkedHashMap<String, String>();
    columns.put("name", "流量池名称");
    columns.put("pool_code", "流量池编号");
    columns.put("supplier_name", "供应商");
    columns.put("carrier_account_name", "运营商账户");
    columns.put("capacity", "容量(MB)");
    columns.put("oversell_ratio_book", "账面超卖比例(倍)");
    columns.put("oversell_ratio_pool", "入池超卖比例(倍)");
    columns.put("status", "状态");
    columns.put("billing_mode", "计费模式");
    columns.put("billing_rule", "计费规则");
    columns.put("monthly_limit", "本月限额(1是0否)");
    columns.put("card_count", "池内卡数");
    columns.put("operator_usage", "运营商已用流量(MB，本地记录)");
    columns.put("customer_usage", "客户已用流量(MB，本地记录)");
    var out = new StringBuilder("\uFEFF");
    out.append(String.join(",", columns.values())).append("\r\n");
    for (var row : rows)
      out.append(String.join(",", columns.keySet().stream()
          .map(k -> ResourceController.csv(row.get(k))).toList())).append("\r\n");
    return ResponseEntity.ok()
        .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"carrier-traffic-pools.csv\"")
        .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
        .body(out.toString());
  }
}
