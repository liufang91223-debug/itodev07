package cn.iot.platform.orders;

import cn.iot.platform.identity.Actor;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping({"/api/v1/admin/orders", "/api/v1/admin/purchase-orders"})
public class OrderFulfillmentController {
  private final OrderFulfillment service;

  public OrderFulfillmentController(OrderFulfillment service) {
    this.service = service;
  }

  @GetMapping("/{id:[0-9]+}/fulfillment-options")
  Object options(@PathVariable long id) {
    return service.options(Actor.current(), id);
  }

  @PostMapping("/{id:[0-9]+}/items")
  Object add(@PathVariable long id, @RequestBody Map<String, Object> body) {
    return service.saveItem(Actor.current(), id, null, body);
  }

  @PostMapping("/{id:[0-9]+}/customer-pools")
  Object createPool(@PathVariable long id, @RequestBody Map<String, Object> body) {
    return service.createPool(Actor.current(), id, body);
  }

  @PutMapping("/{id:[0-9]+}/items/{item:[0-9]+}")
  Object edit(
      @PathVariable long id, @PathVariable long item, @RequestBody Map<String, Object> body) {
    return service.saveItem(Actor.current(), id, item, body);
  }

  @DeleteMapping("/{id:[0-9]+}/items/{item:[0-9]+}")
  Object delete(@PathVariable long id, @PathVariable long item, @RequestBody(required = false) Map<String, Object> body) {
    return service.deleteItem(Actor.current(), id, item, body != null && Boolean.TRUE.equals(body.get("refund_confirmed")));
  }

  @PostMapping("/{id:[0-9]+}/confirm-funds")
  Object funds(@PathVariable long id, @RequestBody Map<String, Object> body) {
    return service.confirmFunds(Actor.current(), id, body);
  }

  @PostMapping("/{id:[0-9]+}/init-project")
  Object initialize(@PathVariable long id) {
    return service.initialize(Actor.current(), id);
  }

  @PostMapping("/{id:[0-9]+}/projects/{project}/sub/{sub}/approve")
  Object approve(
      @PathVariable long id,
      @PathVariable String project,
      @PathVariable String sub,
      @RequestBody Map<String, Object> body) {
    return service.approve(Actor.current(), id, project, sub, body, true);
  }

  @PutMapping("/{id:[0-9]+}/projects/{project}/sub/{sub}/config")
  Object config(
      @PathVariable long id,
      @PathVariable String project,
      @PathVariable String sub,
      @RequestBody Map<String, Object> body) {
    return service.approve(Actor.current(), id, project, sub, body, false);
  }

  @GetMapping("/{id:[0-9]+}/projects/{project}/sub/{sub}/stock")
  Object stock(
      @PathVariable long id,
      @PathVariable String project,
      @PathVariable String sub,
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int size,
      @RequestParam(required = false) String keyword) {
    return service.stock(Actor.current(), id, project, sub, page, size, keyword);
  }

  @PostMapping("/{id:[0-9]+}/projects/{project}/sub/{sub}/allocate")
  Object allocate(
      @PathVariable long id,
      @PathVariable String project,
      @PathVariable String sub,
      @RequestBody Map<String, Object> body) {
    return service.allocate(Actor.current(), id, project, sub, body);
  }

  @PostMapping("/{id:[0-9]+}/projects/{project}/sub/{sub}/stock/import-excel")
  Object previewExcel(
      @PathVariable long id,
      @PathVariable String project,
      @PathVariable String sub,
      @RequestParam("file") org.springframework.web.multipart.MultipartFile file) {
    return service.previewExcel(Actor.current(), id, project, sub, file);
  }

  @PostMapping("/{id:[0-9]+}/projects/{project}/sub/{sub}/allocate-excel")
  Object allocateExcel(
      @PathVariable long id,
      @PathVariable String project,
      @PathVariable String sub,
      @RequestParam("file") org.springframework.web.multipart.MultipartFile file,
      @RequestParam("idempotency_key") String key,
      @RequestPart("logistics") Map<String, Object> logistics) {
    return service.allocateExcel(
        Actor.current(),
        id,
        project,
        sub,
        file,
        Map.of("idempotency_key", key, "logistics", logistics));
  }

  @GetMapping("/{id:[0-9]+}/deliveries/{batch:[0-9]+}/import-errors")
  org.springframework.http.ResponseEntity<byte[]> importErrors(
      @PathVariable long id, @PathVariable long batch) {
    return org.springframework.http.ResponseEntity.ok()
        .header("Content-Disposition", "attachment; filename=order-iccid-errors.xlsx")
        .header("Content-Type", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
        .body(service.importErrors(Actor.current(), id, batch));
  }

  @PutMapping("/{id:[0-9]+}/logistics")
  Object logistics(@PathVariable long id, @RequestBody Map<String, Object> body) {
    return service.updateLogistics(Actor.current(), id, null, body);
  }

  @PutMapping("/{id:[0-9]+}/deliveries/{batch:[0-9]+}/logistics")
  Object batch(
      @PathVariable long id, @PathVariable long batch, @RequestBody Map<String, Object> body) {
    return service.updateLogistics(Actor.current(), id, batch, body);
  }
}
