package cn.iot.platform.catalog;

import cn.iot.platform.common.Api;
import cn.iot.platform.identity.Actor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/suppliers")
public class SupplierController {
  private final Resources service;

  public SupplierController(Resources service) {
    this.service = service;
  }

  @GetMapping("/form-options")
  Object formOptions() {
    return Api.ok(service.supplierFormOptions(Actor.current()));
  }
}
