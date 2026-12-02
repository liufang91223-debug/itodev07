package cn.iot.platform.identity;

import cn.iot.platform.common.*;
import java.util.*;
import org.springframework.stereotype.Service;

/** Writes are part of the customer transaction, whose parent row is locked on edit. */
@Service
public class CustomerContacts {
  private final Db db;
  private static final Map<String, Integer> TEXT =
      Map.of(
          "name",
          100,
          "phone",
          20,
          "landline",
          30,
          "department",
          100,
          "email",
          100,
          "address",
          500);
  private static final Set<String> FIELDS =
      Set.of(
          "id",
          "name",
          "phone",
          "landline",
          "department",
          "email",
          "address",
          "province_code",
          "city_code",
          "district_code",
          "is_default");

  public CustomerContacts(Db db) {
    this.db = db;
  }

  public List<Map<String, Object>> list(long customer) {
    return db.rows(
        "SELECT"
            + " c.id,c.name,c.phone,c.landline,c.department,c.email,c.province_code,c.city_code,c.district_code,c.address,c.is_default,p.name"
            + " province_name,t.name city_name,d.name district_name FROM customer_contacts c LEFT"
            + " JOIN administrative_regions p ON p.code=c.province_code LEFT JOIN"
            + " administrative_regions t ON t.code=c.city_code LEFT JOIN administrative_regions d"
            + " ON d.code=c.district_code WHERE c.customer_id=:id ORDER BY c.sort_order,c.id",
        Map.of("id", customer));
  }

  /** Preserve the existing client profile editor while keeping the default contact in sync. */
  public void synchronizeLegacy(long customer, Map<String, Object> changed) {
    if (!changed.containsKey("contact_person") && !changed.containsKey("email")) return;
    var profile =
        db.one(
            "SELECT contact_person,email,phone FROM agents WHERE id=:id", Map.of("id", customer));
    var rows = new ArrayList<Map<String, Object>>();
    Map<String, Object> current = null;
    for (var source : list(customer)) {
      var row = new HashMap<String, Object>();
      for (String key : FIELDS) if (source.containsKey(key)) row.put(key, source.get(key));
      boolean def = Values.id(source, "is_default") == 1;
      row.put("is_default", def);
      if (def) current = row;
      rows.add(row);
    }
    String name = Objects.toString(profile.get("contact_person"), "");
    if (name.isBlank()) {
      if (current == null) return;
      current.put("is_default", false);
    } else {
      if (current == null) {
        current = new HashMap<>();
        current.put("is_default", true);
        current.put("phone", profile.get("phone"));
        rows.add(current);
      }
      current.put("name", name);
      current.put("email", profile.get("email"));
    }
    save(customer, rows);
  }

  public void save(long customer, Object raw) {
    if (!(raw instanceof List<?> rows) || rows.size() > 100) throw Api.bad("联系人必须为列表，每位客户最多维护100人");
    var existing = new HashSet<Long>();
    for (var r :
        db.rows(
            "SELECT id FROM customer_contacts WHERE customer_id=:id FOR UPDATE",
            Map.of("id", customer))) existing.add(Values.id(r, "id"));
    var kept = new HashSet<Long>();
    var validated = new ArrayList<Map<String, Object>>();
    int defaults = 0;
    for (Object value : rows) {
      if (!(value instanceof Map<?, ?> map)
          || map.keySet().stream().anyMatch(k -> !(k instanceof String))) throw Api.bad("联系人格式不正确");
      @SuppressWarnings("unchecked")
      var row = (Map<String, Object>) map;
      Values.only(row, FIELDS);
      var data = new LinkedHashMap<String, Object>();
      for (var f : TEXT.entrySet())
        data.put(f.getKey(), Values.text(row, f.getKey(), f.getValue(), f.getKey().equals("name")));
      if (data.get("name").toString().matches("(?s).*[\\r\\n].*")) throw Api.bad("联系人姓名必须为单行文本");
      String email = Objects.toString(data.get("email"), "");
      if (!email.isEmpty() && !email.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+"))
        throw Api.bad("联系人邮箱格式不正确");
      if (!(row.getOrDefault("is_default", false) instanceof Boolean)) throw Api.bad("是否默认必须为布尔值");
      boolean def = Boolean.TRUE.equals(row.get("is_default"));
      if (def && ++defaults > 1) throw Api.bad("同一客户只能有一个默认联系人");
      data.put("is_default", def ? 1 : 0);
      String parent = null;
      boolean ended = false;
      for (int i = 0; i < 3; i++) {
        String key = List.of("province_code", "city_code", "district_code").get(i);
        String code = Values.text(row, key, 20, false);
        if (code != null && code.isBlank()) code = null;
        if (code != null) {
          if (ended) throw Api.bad("请按省、市、区顺序选择地址");
          var nodes =
              db.rows(
                  "SELECT code,parent_code,level FROM administrative_regions WHERE code=:code",
                  Map.of("code", code));
          if (nodes.size() != 1
              || Values.id(nodes.getFirst(), "level") != i + 1
              || !Objects.equals(nodes.getFirst().get("parent_code"), parent))
            throw Api.bad("省市区关联不正确，请重新选择");
        } else {
          if (parent != null
              && db.count(
                      "SELECT COUNT(*) FROM administrative_regions WHERE parent_code=:code",
                      Map.of("code", parent))
                  > 0) throw Api.bad("请完整选择省市区");
          ended = true;
        }
        data.put(key, code);
        parent = code;
      }
      if (row.get("id") != null) {
        long id = Values.integer(row.get("id"), "联系人编号", 1, Long.MAX_VALUE);
        if (!existing.contains(id) || !kept.add(id)) throw Api.bad("联系人编号不属于该客户或重复");
        data.put("id", id);
      }
      data.put("customer_id", customer);
      data.put("sort_order", validated.size());
      validated.add(data);
    }
    // Release the previous default before applying the new one to satisfy the unique index.
    db.update(
        "UPDATE customer_contacts SET is_default=0 WHERE customer_id=:id AND is_default=1",
        Map.of("id", customer));
    for (long id : existing)
      if (!kept.contains(id))
        db.update("DELETE FROM customer_contacts WHERE id=:id", Map.of("id", id));
    for (var data : validated) {
      if (data.containsKey("id")) {
        var names =
            data.keySet().stream()
                .filter(k -> !k.equals("id"))
                .map(k -> "`" + k + "`=:" + k)
                .toList();
        db.update(
            "UPDATE customer_contacts SET "
                + String.join(",", names)
                + ",updated_at=NOW(6) WHERE id=:id",
            data);
      } else db.insert("customer_contacts", data);
    }
    // Keep the old client profile fields as a projection of the default contact.
    var legacy = new HashMap<String, Object>();
    legacy.put("id", customer);
    legacy.put("name", null);
    legacy.put("email", null);
    for (var data : validated)
      if (((Number) data.get("is_default")).intValue() == 1) {
        legacy.put(
            "name",
            data.get("name")
                .toString()
                .substring(0, Math.min(50, data.get("name").toString().length())));
        legacy.put("email", data.get("email"));
      }
    db.update("UPDATE agents SET contact_person=:name,email=:email WHERE id=:id", legacy);
  }
}
