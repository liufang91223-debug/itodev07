package cn.iot.platform.identity;

import cn.iot.platform.common.Api;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping({"/api/v1/admin/list-preferences", "/api/v1/client/list-preferences"})
public class ListPreferenceController {
  private final ListPreferences preferences;

  public ListPreferenceController(ListPreferences preferences) {
    this.preferences = preferences;
  }

  @GetMapping
  Object load(@RequestParam String list_key) {
    return Api.ok(preferences.load(Actor.current(), list_key));
  }

  @PutMapping
  Object save(@RequestParam String list_key, @RequestBody ListPreferences.Layout layout) {
    preferences.save(Actor.current(), list_key, layout);
    return Api.ok(null);
  }
}
