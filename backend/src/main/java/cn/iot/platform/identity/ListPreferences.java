package cn.iot.platform.identity;

import cn.iot.platform.common.Api;
import cn.iot.platform.common.Db;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.springframework.stereotype.Service;

@Service
public class ListPreferences {
  public record Column(String key, Boolean visible) {}
  public record Layout(List<Column> columns) {}
  private final Db db;
  private final ObjectMapper json;

  public ListPreferences(Db db, ObjectMapper json) {
    this.db = db;
    this.json = json;
  }

  private Map<String, Object> scope(Actor actor, String listKey) {
    if (listKey == null || !listKey.matches("[a-zA-Z0-9/_:|.\\-]{1,180}"))
      throw Api.bad("列表标识不正确");
    return Map.of("type", actor.type(), "user", actor.id(), "list", listKey);
  }

  public Layout load(Actor actor, String listKey) {
    var rows = db.rows("SELECT columns_json FROM user_list_preferences WHERE actor_type=:type AND user_id=:user AND list_key=:list", scope(actor, listKey));
    if (rows.isEmpty()) return new Layout(List.of());
    try {
      return new Layout(json.readValue(rows.getFirst().get("columns_json").toString(), new TypeReference<List<Column>>() {}));
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("列表配置数据格式错误", e);
    }
  }

  public void save(Actor actor, String listKey, Layout layout) {
    var args = new HashMap<>(scope(actor, listKey));
    if (layout == null || layout.columns() == null || layout.columns().isEmpty() || layout.columns().size() > 500)
      throw Api.bad("请选择需要显示的列，最多支持500列");
    var keys = new HashSet<String>();
    for (var column : layout.columns()) {
      if (column == null || column.key() == null || column.key().isBlank() || column.key().length() > 200
          || column.key().chars().anyMatch(Character::isISOControl) || column.visible() == null || !keys.add(column.key()))
        throw Api.bad("列配置格式不正确或包含重复列");
    }
    if (layout.columns().stream().noneMatch(c -> Boolean.TRUE.equals(c.visible())))
      throw Api.bad("至少保留一个显示列");
    try {
      args.put("columns", json.writeValueAsString(layout.columns()));
    } catch (JsonProcessingException e) {
      throw new IllegalStateException(e);
    }
    db.update("INSERT INTO user_list_preferences(actor_type,user_id,list_key,columns_json) VALUES(:type,:user,:list,:columns) ON DUPLICATE KEY UPDATE columns_json=:columns,updated_at=NOW(6)", args);
  }
}
