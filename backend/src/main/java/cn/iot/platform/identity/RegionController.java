package cn.iot.platform.identity;

import cn.iot.platform.common.*;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping({"/api/v1/admin/regions", "/api/v1/client/regions"})
public class RegionController {
  private final Db db;

  public RegionController(Db db) {
    this.db = db;
  }

  @GetMapping
  Object tree() {
    if (Actor.current().admin()) Actor.current().require("agents", "view");
    else Actor.current().requireClient();
    var nodes = new LinkedHashMap<String, Map<String, Object>>();
    for (var row :
        db.rows(
            "SELECT code,parent_code,name,level,is_virtual FROM administrative_regions ORDER BY"
                + " level,code",
            Map.of())) {
      var node = new LinkedHashMap<String, Object>(row);
      node.put("children", new ArrayList<Map<String, Object>>());
      nodes.put(row.get("code").toString(), node);
    }
    var roots = new ArrayList<Map<String, Object>>();
    for (var node : nodes.values()) {
      if (node.get("parent_code") == null) roots.add(node);
      else {
        var parent = nodes.get(node.get("parent_code").toString());
        @SuppressWarnings("unchecked")
        var children = (List<Map<String, Object>>) parent.get("children");
        children.add(node);
      }
    }
    return Api.ok(
        Map.of(
            "items",
            roots,
            "sources",
            db.rows(
                "SELECT source_version,source_url,retrieved_at,COUNT(*) node_count FROM"
                    + " administrative_regions GROUP BY source_version,source_url,retrieved_at",
                Map.of())));
  }
}
