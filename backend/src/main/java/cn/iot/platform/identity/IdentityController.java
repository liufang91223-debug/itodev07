package cn.iot.platform.identity;

import cn.iot.platform.common.Api;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;

@RestController
public class IdentityController {
  private final IdentityService identities;

  public IdentityController(IdentityService identities) {
    this.identities = identities;
  }

  public record AdminLogin(
      @NotBlank @Size(max = 100) String login_account,
      @NotBlank @Size(max = 1024) String password) {}

  public record ClientLogin(
      @NotBlank @Size(max = 100) String account, @NotBlank @Size(max = 1024) String password) {}

  public record PasswordChange(
      @NotBlank @Size(max = 1024) String old_password,
      @NotBlank @Size(max = 72) String new_password) {}

  @PostMapping("/api/v1/admin/auth/login")
  Object adminLogin(@Valid @RequestBody AdminLogin body, HttpServletRequest request) {
    identities.checkRate("admin", body.login_account(), request.getRemoteAddr());
    return Api.ok(identities.login("admin", body.login_account(), body.password()));
  }

  @PostMapping("/api/v1/client/auth/login")
  Object clientLogin(@Valid @RequestBody ClientLogin body, HttpServletRequest request) {
    identities.checkRate("client", body.account(), request.getRemoteAddr());
    return Api.ok(identities.login("client", body.account(), body.password()));
  }

  @PostMapping("/api/v1/admin/agents/{id}/client-login")
  Object clientLoginAs(@PathVariable long id) {return Api.ok(identities.loginAsClient(Actor.current(),id));}

  @GetMapping({"/api/v1/admin/auth/me", "/api/v1/client/auth/me"})
  Object me() {
    return Api.ok(identities.me(Actor.current()));
  }

  @PutMapping({"/api/v1/admin/auth/password", "/api/v1/client/auth/password"})
  Object changePassword(@Valid @RequestBody PasswordChange body) {
    identities.changePassword(Actor.current(), body.old_password(), body.new_password());
    return Api.ok(null);
  }
}
