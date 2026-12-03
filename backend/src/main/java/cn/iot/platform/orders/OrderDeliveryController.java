package cn.iot.platform.orders;

import cn.iot.platform.identity.Actor;
import org.springframework.web.bind.annotation.*;

@RestController
public class OrderDeliveryController {
  private final OrderFulfillment service;

  public OrderDeliveryController(OrderFulfillment service) {
    this.service = service;
  }

  @GetMapping({
    "/api/v1/admin/orders/{id:[0-9]+}/deliveries",
    "/api/v1/admin/purchase-orders/{id:[0-9]+}/deliveries",
    "/api/v1/client/orders/{id:[0-9]+}/deliveries"
  })
  Object batches(@PathVariable long id) {
    return service.deliveries(Actor.current(), id);
  }

  @GetMapping({
    "/api/v1/admin/orders/{id:[0-9]+}/deliveries/{batch:[0-9]+}/cards",
    "/api/v1/admin/purchase-orders/{id:[0-9]+}/deliveries/{batch:[0-9]+}/cards",
    "/api/v1/client/orders/{id:[0-9]+}/deliveries/{batch:[0-9]+}/cards"
  })
  Object cards(
      @PathVariable long id,
      @PathVariable long batch,
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int size) {
    return service.deliveryCards(Actor.current(), id, batch, page, size);
  }
}
