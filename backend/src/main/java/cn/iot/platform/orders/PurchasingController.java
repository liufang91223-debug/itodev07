package cn.iot.platform.orders;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
public class PurchasingController {
  private final Purchasing service;

  public PurchasingController(Purchasing service) {
    this.service = service;
  }

  @GetMapping("/api/v1/client/products")
  Object products(
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int size,
      @RequestParam(required = false) String keyword) {
    return service.products(Actor.current(), page, size, keyword);
  }

  @GetMapping("/api/v1/client/products/{id:[0-9]+}")
  Object product(@PathVariable long id) {
    return Api.ok(service.productDetail(Actor.current(), id));
  }

  @PostMapping("/api/v1/client/products/{id:[0-9]+}/pools")
  @ResponseStatus(HttpStatus.CREATED)
  Object createProductPool(@PathVariable long id,@RequestBody Map<String,Object> body) {
    return Api.ok(service.createProductPool(Actor.current(),id,body));
  }

  @GetMapping("/api/v1/client/shopping-cart")
  Object cart() {
    return Api.ok(service.cart(Actor.current()));
  }

  @GetMapping("/api/v1/client/shopping-cart/quote")
  Object quote() {
    return Api.ok(service.quote(Actor.current()));
  }

  @PostMapping("/api/v1/client/shopping-cart")
  @ResponseStatus(HttpStatus.CREATED)
  Object add(@RequestBody Map<String, Object> body) {
    return Api.ok(service.addCart(Actor.current(), body));
  }

  @PutMapping("/api/v1/client/shopping-cart/{id:[0-9]+}")
  Object update(@PathVariable long id, @RequestBody Map<String, Object> body) {
    return Api.ok(service.updateCart(Actor.current(), id, body));
  }

  @DeleteMapping("/api/v1/client/shopping-cart/{id:[0-9]+}")
  Object remove(@PathVariable long id) {
    service.removeCart(Actor.current(), id);
    return Api.ok(null);
  }

  @GetMapping("/api/v1/client/addresses")
  Object addresses() {
    return Api.ok(service.addresses(Actor.current()));
  }

  @PostMapping("/api/v1/client/addresses")
  @ResponseStatus(HttpStatus.CREATED)
  Object address(@RequestBody Map<String, Object> body) {
    return Api.ok(service.saveAddress(Actor.current(), null, body));
  }

  @PutMapping("/api/v1/client/addresses/{id:[0-9]+}")
  Object updateAddress(@PathVariable long id, @RequestBody Map<String, Object> body) {
    return Api.ok(service.saveAddress(Actor.current(), id, body));
  }

  @DeleteMapping("/api/v1/client/addresses/{id:[0-9]+}")
  Object deleteAddress(@PathVariable long id) {
    service.deleteAddress(Actor.current(), id);
    return Api.ok(null);
  }

  @PostMapping("/api/v1/client/orders/checkout")
  @ResponseStatus(HttpStatus.CREATED)
  Object checkout(@RequestBody Map<String, Object> body) {
    return Api.ok(service.checkout(Actor.current(), body));
  }

  @GetMapping({
    "/api/v1/client/orders/{id:[0-9]+}",
    "/api/v1/admin/orders/{id:[0-9]+}",
    "/api/v1/admin/purchase-orders/{id:[0-9]+}"
  })
  Object order(@PathVariable long id) {
    return Api.ok(service.detail(Actor.current(), id));
  }

  @PostMapping({
    "/api/v1/admin/orders/{id:[0-9]+}/payment",
    "/api/v1/admin/purchase-orders/{id:[0-9]+}/payment",
    "/api/v1/client/orders/{id:[0-9]+}/payment"
  })
  Object payment(@PathVariable long id, @RequestBody Map<String, Object> body) {
    return Api.ok(service.confirmPayment(Actor.current(), id, body));
  }

  @GetMapping({
    "/api/v1/admin/orders/{id:[0-9]+}/payment-history",
    "/api/v1/admin/purchase-orders/{id:[0-9]+}/payment-history",
    "/api/v1/client/orders/{id:[0-9]+}/payment-history"
  })
  Object paymentHistory(@PathVariable long id) {
    return Api.ok(service.paymentHistory(Actor.current(), id));
  }

  @PutMapping("/api/v1/client/orders/{id:[0-9]+}")
  Object cancel(@PathVariable long id, @RequestBody Map<String, Object> body) {
    Values.only(body, Set.of("status", "refund_confirmed"));
    if (!"已取消".equals(body.get("status"))) throw Api.bad("仅允许取消订单");
    return Api.ok(service.close(Actor.current(), id, "cancel", null, Boolean.TRUE.equals(body.get("refund_confirmed"))));
  }

  @PutMapping({
    "/api/v1/admin/orders/{id:[0-9]+}/cancel",
    "/api/v1/admin/purchase-orders/{id:[0-9]+}/cancel"
  })
  Object adminCancel(@PathVariable long id, @RequestBody(required = false) Map<String, Object> body) {
    if (body == null) body = Map.of();
    Values.only(body, Set.of("refund_confirmed"));
    return Api.ok(service.close(Actor.current(), id, "cancel", null, Boolean.TRUE.equals(body.get("refund_confirmed"))));
  }

  @PutMapping({
    "/api/v1/admin/orders/{id:[0-9]+}/return",
    "/api/v1/admin/purchase-orders/{id:[0-9]+}/return"
  })
  Object adminReturn(@PathVariable long id, @RequestBody Map<String, Object> body) {
    Values.only(body, Set.of("reason", "refund_confirmed"));
    return Api.ok(
        service.close(Actor.current(), id, "return", Values.text(body, "reason", 500, true), Boolean.TRUE.equals(body.get("refund_confirmed"))));
  }

  @PostMapping("/api/v1/client/orders/{id:[0-9]+}/to-cart")
  Object toCart(@PathVariable long id) {
    return Api.ok(service.toCart(Actor.current(), id));
  }
}
