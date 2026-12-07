package cn.iot.platform.inventory;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import java.io.*;
import java.util.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping({"/api/v1/admin/cards", "/api/v1/admin/sim-cards-list"})
public class AdminCardController {
  private final AdminCardList cards;
  private final CardListImports imports;
  private final Db db;

  public AdminCardController(AdminCardList cards, CardListImports imports, Db db) {
    this.cards = cards;
    this.imports = imports;
    this.db = db;
  }

  @GetMapping
  Object list(
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int size,
      @RequestParam Map<String, String> filters) {
    return cards.list(Actor.current(), page, size, filters);
  }

  @GetMapping("/{id:[0-9]+}")
  Object detail(@PathVariable long id) {
    return Api.ok(cards.detail(Actor.current(), id));
  }

  @GetMapping("/column-meta")
  Object columns() {
    Actor.current().require("cards", "view");
    return Api.ok(AdminCardList.COLUMNS);
  }

  @GetMapping("/disconnect-manual/summary")
  Object manualSummary() {
    return Api.ok(cards.manualSummary(Actor.current()));
  }

  @GetMapping("/options")
  Object options() {
    Actor.current().require("cards", "view");
    var carrierStatuses = new TreeSet<String>(AdminCardList.STATUSES.values());
    for (var row : db.rows("SELECT DISTINCT " + AdminCardList.CARRIER_STATUS + " AS status FROM cards c ORDER BY status", Map.of())) {
      var value = Objects.toString(row.get("status"), "").trim();
      if (!value.isEmpty()) carrierStatuses.add(value);
    }
    return Api.ok(
        Map.of(
            "carrier_statuses", carrierStatuses,
            "suppliers",
            db.rows("SELECT id,name FROM suppliers ORDER BY name,id", Map.of()),
            "statuses",
            AdminCardList.STATUSES));
  }

  @PostMapping("/import/{type}")
  Object importText(@PathVariable String type, @RequestBody Map<String, Object> body) {
    Values.only(body, Set.of("items", "commit"));
    if (!(body.get("items") instanceof List<?>)) throw Api.bad("items必须为数组");
    if (body.containsKey("commit") && !(body.get("commit") instanceof Boolean))
      throw Api.bad("commit必须为布尔值");
    try {
      return imports.apply(
          Actor.current(),
          type,
          (List<Map<String, Object>>) body.get("items"),
          Boolean.TRUE.equals(body.get("commit")));
    } catch (ClassCastException e) {
      throw Api.bad("导入行格式不正确");
    }
  }

  @PostMapping(value = "/import/{type}/file", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  Object importFile(
      @PathVariable String type,
      @RequestParam MultipartFile file,
      @RequestParam(defaultValue = "false") boolean commit) {
    Actor.current().require("cards", "edit");
    return imports.apply(Actor.current(), type, imports.file(file, type), commit);
  }

  @GetMapping("/column-config")
  Object columnConfig() {
    var a = Actor.current();
    a.require("cards", "view");
    var rows =
        db.rows(
            "SELECT columns_json FROM admin_user_prefs WHERE admin_user_id=:id AND"
                + " page_key='cards'",
            Map.of("id", a.id()));
    return Api.ok(rows.isEmpty() ? null : rows.getFirst().get("columns_json"));
  }

  @PutMapping("/column-config")
  Object columnConfig(@RequestBody List<String> keys) {
    var a = Actor.current();
    a.require("cards", "view");
    if (keys.isEmpty()
        || keys.size() > 39
        || new HashSet<>(keys).size() != keys.size()
        || keys.stream()
            .anyMatch(k -> AdminCardList.COLUMNS.stream().noneMatch(c -> c.key().equals(k))))
      throw Api.bad("请选择有效的显示列");
    try {
      String value = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(keys);
      db.update(
          "INSERT INTO admin_user_prefs(admin_user_id,page_key,columns_json)"
              + " VALUES(:id,'cards',:value) ON DUPLICATE KEY UPDATE"
              + " columns_json=:value,updated_at=NOW(6)",
          Map.of("id", a.id(), "value", value));
      return Api.ok(null);
    } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
      throw Api.bad("列配置不正确");
    }
  }

  @PostMapping("/export")
  ResponseEntity<byte[]> export(@RequestBody Map<String, Object> body) throws IOException {
    var actor = Actor.current();
    actor.require("cards", "export");
    Values.only(body, Set.of("filters", "columns"));
    var filters = new LinkedHashMap<String, String>();
    if (body.get("filters") instanceof Map<?, ?> f)
      f.forEach((k, v) -> filters.put(k.toString(), Objects.toString(v, "")));
    List<String> keys = AdminCardList.COLUMNS.stream().map(AdminCardList.Column::key).toList();
    if (body.get("columns") instanceof List<?> requested) {
      if (requested.isEmpty()
          || requested.stream()
              .anyMatch(k -> AdminCardList.COLUMNS.stream().noneMatch(c -> c.key().equals(k))))
        throw Api.bad("导出列不正确");
      keys = requested.stream().map(Object::toString).distinct().toList();
    }
    var rows = cards.matching(actor, filters, 50000);
    try (var book = new XSSFWorkbook();
        var out = new ByteArrayOutputStream()) {
      var sheet = book.createSheet("卡号列表");
      var header = sheet.createRow(0);
      var columns =
          keys.stream()
              .map(
                  k ->
                      AdminCardList.COLUMNS.stream()
                          .filter(c -> c.key().equals(k))
                          .findFirst()
                          .orElseThrow())
              .toList();
      for (int i = 0; i < columns.size(); i++) {
        header.createCell(i).setCellValue(columns.get(i).title());
        sheet.setColumnWidth(i, 22 * 256);
      }
      for (int offset = 0; offset < rows.size(); offset += 500)
        cards.enrich(rows.subList(offset, Math.min(rows.size(), offset + 500)));
      for (int i = 0; i < rows.size(); i++) {
        var row = sheet.createRow(i + 1);
        for (int c = 0; c < columns.size(); c++) {
          var column = columns.get(c);
          Object value = rows.get(i).get(column.key());
          var cell = row.createCell(c);
          if (value != null) cell.setCellValue(value.toString().replace('T', ' '));
        }
      }
      sheet.createFreezePane(1, 1);
      book.write(out);
      return ResponseEntity.ok()
          .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=cards.xlsx")
          .contentType(
              MediaType.parseMediaType(
                  "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
          .body(out.toByteArray());
    }
  }
}
