package cn.iot.platform.identity;

import cn.iot.platform.common.Api;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/client")
public class ClientPortalController {
  private final ClientPortal portal;
  private final IdentityService identity;

  public ClientPortalController(ClientPortal portal, IdentityService identity) {
    this.portal = portal;
    this.identity = identity;
  }

  @GetMapping("/profile")
  Object profile() {
    return Api.ok(portal.profile(Actor.current()));
  }

  @GetMapping("/branding")
  Object branding() {
    return Api.ok(portal.branding(Actor.current()));
  }

  @PutMapping("/profile")
  Object updateProfile(@RequestBody Map<String, Object> body) {
    portal.updateProfile(Actor.current(), body);
    return Api.ok(null);
  }

  @PutMapping("/profile/password")
  Object password(@Valid @RequestBody IdentityController.PasswordChange body) {
    Actor.current().requireClient();
    identity.changePassword(Actor.current(), body.old_password(), body.new_password());
    return Api.ok(null);
  }

  @GetMapping("/sub-units")
  Object units(
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int size,
      @RequestParam(required = false) String keyword, @RequestParam Map<String, String> filters) {
    return portal.units(Actor.current(), page, size, keyword, filters);
  }

  @PostMapping("/sub-units")
  @ResponseStatus(HttpStatus.CREATED)
  Object createUnit(@RequestBody Map<String, Object> body) {
    return Api.ok(portal.createUnit(Actor.current(), body));
  }

  @GetMapping("/notifications")
  Object notifications(
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int size,
      @RequestParam(required = false) Integer is_read,
      @RequestParam(required = false) String keyword, @RequestParam Map<String, String> filters) {
    return portal.notifications(Actor.current(), page, size, is_read, keyword, filters);
  }

  @PostMapping("/notifications/{id}/read")
  Object readNotification(@PathVariable long id) {
    portal.readNotification(Actor.current(), id);
    return Api.ok(null);
  }
}
