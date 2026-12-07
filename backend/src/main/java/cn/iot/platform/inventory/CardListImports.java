package cn.iot.platform.inventory;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import java.io.*;
import java.time.*;
import java.util.*;
import org.apache.poi.ss.usermodel.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
public class CardListImports {
  private final Db db;
  private final Audit audit;
  private final CardCustomerDates dates;

  public CardListImports(Db db, Audit audit, CardCustomerDates dates) {
    this.db = db;
    this.audit = audit;
    this.dates = dates;
  }

  public List<Map<String, Object>> file(MultipartFile file, String type) {
    if (file == null || file.isEmpty() || file.getSize() > 2_000_000)
      throw Api.bad("请选择2MB以内的Excel文件");
    var out = new ArrayList<Map<String, Object>>();
    try (var book = WorkbookFactory.create(file.getInputStream())) {
      if (book.getNumberOfSheets() == 0) throw Api.bad("文件没有工作表");
      var sheet = book.getSheetAt(0);
      var formatter = new DataFormatter(Locale.ROOT);
      int idCol = -1, valCol = -1;
      boolean header = false;
      for (Row row : sheet) {
        if (!header) {
          for (Cell c : row) {
            String v = formatter.formatCellValue(c).replace("\uFEFF", "").trim();
            if (Set.of("ICCID", "MSISDN", "IMSI", "卡号", "号码", "手机号码", "手机号").contains(v.toUpperCase(Locale.ROOT)))
              idCol = c.getColumnIndex();
            if (Set.of("靓号", "日期", "开卡时间", "激活时间", "客户开卡时间", "客户卡激活时间", "DATE", "PRETTY_NUMBER")
                .contains(v.toUpperCase(Locale.ROOT))) valCol = c.getColumnIndex();
          }
          if (idCol < 0 || valCol < 0 || idCol == valCol)
            throw Api.bad("首行需包含ICCID（或手机号码/IMSI）和靓号/日期列");
          header = true;
          continue;
        }
        Cell id = row.getCell(idCol), value = row.getCell(valCol);
        String ident = id == null ? "" : formatter.formatCellValue(id).trim(),
            v = value == null ? "" : formatter.formatCellValue(value).trim();
        if (ident.isEmpty() && v.isEmpty()) continue;
        if (out.size() >= 10000) throw Api.bad("单次最多10000行");
        String error = "";
        if (id != null && id.getCellType() != CellType.STRING) error = "号码必须为文本，数值卡号可能丢失精度";
        if (value != null && value.getCellType() == CellType.FORMULA) error = "值不允许使用公式";
        if (!type.equals("pretty_number")
            && value != null
            && value.getCellType() == CellType.NUMERIC
            && DateUtil.isCellDateFormatted(value))
          v = value.getLocalDateTimeCellValue().toLocalDate().toString();
        out.add(
            Map.of("row", row.getRowNum() + 1, "identifier", ident, "value", v, "error", error));
      }
    } catch (Api.Failure e) {
      throw e;
    } catch (Exception e) {
      throw Api.bad("无法读取Excel，请选择未加密的.xlsx或.xls文件");
    }
    return out;
  }

  @Transactional
  public Object apply(Actor actor, String type, List<Map<String, Object>> items, boolean commit) {
    actor.require("cards", "edit");
    if (!Set.of("pretty_number", "open_date", "activate_time").contains(type))
      throw Api.bad("导入类型不正确");
    if (items == null || items.isEmpty() || items.size() > 10000) throw Api.bad("每次导入1至10000行");
    var errors = new ArrayList<Map<String, Object>>();
    var duplicates = new ArrayList<Map<String, Object>>();
    var valid = new LinkedHashMap<Long, Map<String, Object>>();
    var identifiers =
        items.stream()
            .map(r -> Objects.toString(r.get("identifier"), "").trim())
            .distinct()
            .toList();
    var index = new HashMap<String, Set<Long>>();
    for (int offset = 0; offset < identifiers.size(); offset += 500) {
      var chunk = identifiers.subList(offset, Math.min(offset + 500, identifiers.size()));
      for (var card :
          db.rows(
              "SELECT id,iccid,msisdn,imsi FROM cards WHERE deleted_at IS NULL AND (iccid IN (:ids)"
                  + " OR msisdn IN (:ids) OR imsi IN (:ids))"
                  + (commit ? " FOR UPDATE" : ""),
              Map.of("ids", chunk)))
        for (String key : List.of("iccid", "msisdn", "imsi"))
          if (card.get(key) != null)
            index
                .computeIfAbsent(card.get(key).toString(), k -> new HashSet<>())
                .add(((Number) card.get("id")).longValue());
    }
    for (int i = 0; i < items.size(); i++) {
      var item = items.get(i);
      String ident = Objects.toString(item.get("identifier"), "").trim(),
          value = Objects.toString(item.get("value"), "").trim(),
          error = Objects.toString(item.get("error"), "");
      int row = item.get("row") instanceof Number n ? n.intValue() : i + 1;
      Set<Long> matches = index.getOrDefault(ident, Set.of());
      if (error.isEmpty() && !ident.matches("[0-9A-Za-z]{10,22}")) error = "号码格式不正确";
      if (error.isEmpty() && matches.size() != 1)
        error = matches.isEmpty() ? "未匹配到卡片" : "号码对应多张卡，无法确定目标";
      if (error.isEmpty()
          && type.equals("pretty_number")
          && (value.isEmpty() || value.length() > 50)) error = "靓号需要1至50个字符";
      if (error.isEmpty() && !type.equals("pretty_number")) {
        try {
          LocalDate date = parseDate(value);
          if (date.isAfter(LocalDate.now(ZoneId.of("Asia/Shanghai"))))
            throw new IllegalArgumentException();
          value = date.toString();
        } catch (Exception e) {
          error = "日期无效或在未来，请填写YYYY-MM-DD";
        }
      }
      if (!error.isEmpty()) {
        errors.add(Map.of("row", row, "identifier", ident, "reason", error));
        continue;
      }
      long card = matches.iterator().next();
      if (valid.containsKey(card))
        duplicates.add(Map.of("row", row, "identifier", ident, "reason", "同一卡片重复，采用最后一行"));
      valid.put(card, Map.of("row", row, "identifier", ident, "value", value));
    }
    if (commit)
      for (var e : valid.entrySet()) {
        var args = new HashMap<String, Object>();
        args.put("id", e.getKey());
        args.put(
            "value",
            type.equals("pretty_number")
                ? e.getValue().get("value")
                : LocalDate.parse(e.getValue().get("value").toString()).atStartOfDay());
        String field =
            type.equals("pretty_number")
                ? "pretty_number"
                : type.equals("open_date") ? "customer_open_card_date" : "customer_activate_time";
        db.update(
            "UPDATE cards SET "
                + field
                + "=:value"
                + (type.equals("pretty_number") ? "" : "," + field + "_manual=1")
                + ",updated_at=NOW(6) WHERE id=:id AND deleted_at IS NULL",
            args);
        if (type.equals("activate_time"))
          db.update(
              "UPDATE agent_sim_cards sc JOIN cards c ON c.iccid=sc.iccid SET"
                  + " sc.activation_time=:value,sc.updated_at=NOW(6) WHERE c.id=:id",
              args);
        audit.record(actor, "card_import_" + type, "cards", e.getKey());
      }
    var result = new LinkedHashMap<String, Object>();
    result.put(
        "warnings",
        commit && !type.equals("pretty_number")
            ? dates.recalculate(valid.keySet(), type.equals("open_date"))
            : List.of());
    result.put("total", items.size());
    result.put("matched", valid.size());
    result.put("success", commit ? valid.size() : 0);
    result.put("invalid", errors);
    result.put("duplicates", duplicates);
    result.put("preview", valid.values().stream().limit(20).toList());
    result.put("committed", commit);
    return Api.ok(result);
  }

  private static LocalDate parseDate(String value) {
    String s =
        value
            .trim()
            .replace("年", "-")
            .replace("月", "-")
            .replace("日", "")
            .replace('/', '-')
            .replace('.', '-');
    if (s.matches("[0-9]{8}"))
      return LocalDate.parse(s, java.time.format.DateTimeFormatter.BASIC_ISO_DATE);
    return LocalDate.parse(
        s,
        java.time.format.DateTimeFormatter.ofPattern("uuuu-M-d")
            .withResolverStyle(java.time.format.ResolverStyle.STRICT));
  }
}
