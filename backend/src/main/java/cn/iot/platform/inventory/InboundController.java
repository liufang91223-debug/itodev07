package cn.iot.platform.inventory;

import cn.iot.platform.identity.Actor;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
public class InboundController {
  private final Inbound service;
  public InboundController(Inbound service) { this.service = service; }
  @GetMapping("/api/v1/admin/sim-card-inventories/form-options") Object options() { return service.options(Actor.current()); }
  @PostMapping("/api/v1/admin/sim-card-inventories/products") @ResponseStatus(HttpStatus.CREATED)
  Object product(@RequestBody Map<String, Object> body) { return service.product(Actor.current(), body); }
  @PostMapping({"/api/v1/admin/sim-card-inventories/inbound", "/api/v1/admin/inventory-batches/bulk-import"})
  org.springframework.http.ResponseEntity<Object> create(@RequestBody Map<String, Object> body) {
    Object result=service.create(Actor.current(), body);
    var data=(Map<?,?>)((Map<?,?>)result).get("data");
    return org.springframework.http.ResponseEntity.status(data.containsKey("batch_id") ? HttpStatus.CREATED : HttpStatus.OK).body(result);
  }
  @PostMapping("/api/v1/admin/sim-card-inventories/parse-excel") Object excel(@RequestParam("file") org.springframework.web.multipart.MultipartFile file) { return service.excel(Actor.current(), file); }
  @GetMapping("/api/v1/admin/sim-card-inventories/{id}") Object detail(@PathVariable long id) { return service.detail(Actor.current(),id); }
  @GetMapping("/api/v1/admin/inventory-batches") Object batches(@RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="20") int size, @RequestParam(required=false) String keyword, @RequestParam(required=false) String status, @RequestParam(required=false) Long supplier_id) { return service.batches(Actor.current(), page, size, keyword,status,supplier_id); }
  @GetMapping("/api/v1/admin/inventory-batches/{id}") Object batch(@PathVariable long id) { return service.batch(Actor.current(),id); }
  @PutMapping("/api/v1/admin/inventory-batches/{id}") Object updateBatch(@PathVariable long id,@RequestBody Map<String,Object> body) { return service.updateBatch(Actor.current(),id,body); }
  @DeleteMapping("/api/v1/admin/inventory-batches/{id}") Object deleteBatch(@PathVariable long id) { service.deleteBatch(Actor.current(),id); return cn.iot.platform.common.Api.ok(Map.of("id",id)); }
}
