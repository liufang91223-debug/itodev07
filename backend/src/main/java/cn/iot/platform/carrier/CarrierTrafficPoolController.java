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
  private final CarrierPoolSync sync;

  public CarrierTrafficPoolController(CarrierTrafficPools service, CarrierPoolSync sync) {
    this.service = service;
    this.sync = sync;
  }

  @GetMapping("/sync-options")
  Object syncOptions() {
    return sync.options(Actor.current());
  }

  @PostMapping("/accounts/{account}/sync-jobs")
  Object syncCreate(@PathVariable long account, @RequestBody Map<String, Object> body) {
    return sync.create(Actor.current(), account, body);
  }

  @GetMapping("/accounts/{account}/sync-jobs")
  Object syncJobs(@PathVariable long account) {
    return sync.list(Actor.current(), account);
  }

  @GetMapping("/accounts/{account}/sync-jobs/{job}")
  Object syncDetail(@PathVariable long account, @PathVariable long job) {
    return sync.detail(Actor.current(), account, job);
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

  @PutMapping("/{id:[0-9]+}")
  Object update(@PathVariable long id, @RequestBody Map<String, Object> body) {
    return service.update(Actor.current(), id, body);
  }

  @GetMapping("/{id:[0-9]+}/cards")
  Object cards(
      @PathVariable long id,
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int size,
      @RequestParam(required = false) String keyword) {
    return service.cards(Actor.current(), id, page, size, keyword);
  }

  @GetMapping("/{id:[0-9]+}/available-cards")
  Object availableCards(@PathVariable long id,
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int size,
      @RequestParam(required = false) String keyword) {
    return service.availableCards(Actor.current(), id, page, size, keyword);
  }

  @PostMapping("/{id:[0-9]+}/membership-import")
  Object membershipImport(@PathVariable long id, @RequestParam boolean bind,
      @RequestParam("file") org.springframework.web.multipart.MultipartFile file) {
    return service.previewMembership(Actor.current(), id, bind, file);
  }

  @PostMapping("/{id:[0-9]+}/bind-cards")
  Object bindCards(@PathVariable long id, @RequestBody Map<String, Object> body) {
    return service.changeMembership(Actor.current(), id, body, true);
  }

  @PostMapping("/{id:[0-9]+}/unbind-cards")
  Object unbindCards(@PathVariable long id, @RequestBody Map<String, Object> body) {
    return service.changeMembership(Actor.current(), id, body, false);
  }

  @GetMapping("/export-data")
  Object exportData(@RequestParam(required = false) String keyword,
      @RequestParam(required = false) String status,
      @RequestParam(name = "supplier_id", required = false) Long supplierId,
      @RequestParam(name = "carrier_account_id", required = false) Long accountId) {
    return cn.iot.platform.common.Api.ok(service.export(Actor.current(), keyword, status, supplierId, accountId));
  }

  @GetMapping("/export")
  ResponseEntity<String> export(
      @RequestParam(required = false) String keyword,
      @RequestParam(required = false) String status,
      @RequestParam(name = "supplier_id", required = false) Long supplierId,
      @RequestParam(name = "carrier_account_id", required = false) Long accountId) {
    var rows = service.export(Actor.current(), keyword, status, supplierId, accountId);
    var columns = new LinkedHashMap<String, String>();
    columns.put("supplier_name", "供应商");
    columns.put("carrier_account_name", "运营商账户");
    columns.put("name", "流量池名称");
    columns.put("pool_code", "流量池编号");
    columns.put("capacity", "套餐容量(MB)");
    columns.put("remote_usage_mb", "运营商已用(MB)");
    columns.put("remaining_mb", "运营商剩余(MB)");
    columns.put("usage_rate", "使用率(%)");
    columns.put("month_progress", "当月进度(%)");
    columns.put("member_count", "成员卡数");
    columns.put("tariff_display", "资费名称");
    columns.put("monthly_usage", "本月累计用量(MB，本地已采集卡片)");
    columns.put("oversell_ratio_book", "账面超卖比例(倍)");
    columns.put("oversell_ratio_pool", "入池超卖比例(倍)");
    columns.put("status", "状态");
    columns.put("remote_synced_at", "最近同步时间");
    columns.put("monthly_record_count", "本月用量已采集卡数");
    columns.put("usage_month", "用量月份");
    columns.put("member_count_source", "成员卡数来源(carrier上游/local本地)");
    columns.put("remote_unlimited", "上游额度无限制(1是0否)");
    columns.put("remote_pool_type", "上游流量池类型");
    columns.put("remote_card_count", "上游入池卡数");
    columns.put("remote_external_category", "同步外部分类");
    columns.put("billing_mode", "计费模式");
    columns.put("billing_rule", "计费规则");
    columns.put("monthly_limit", "本月限额(1是0否)");
    columns.put("card_count", "池内卡数");
    columns.put("operator_usage", "运营商已用流量(MB，本地记录)");
    columns.put("customer_usage", "客户已用流量(MB，本地记录)");
    var out = new StringBuilder("\uFEFF");
    out.append(String.join(",", columns.values())).append("\r\n");
    for (var row : rows)
      out.append(
              String.join(
                  ",",
                  columns.keySet().stream().map(k -> ResourceController.csv(row.get(k))).toList()))
          .append("\r\n");
    return ResponseEntity.ok()
        .header(
            HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"carrier-traffic-pools.csv\"")
        .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
        .body(out.toString());
  }
}
