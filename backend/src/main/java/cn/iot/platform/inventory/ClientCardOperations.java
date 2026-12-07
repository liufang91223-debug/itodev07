package cn.iot.platform.inventory;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import java.util.*;
import org.apache.poi.ss.usermodel.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
public class ClientCardOperations {
  private final Db db;
  private final Audit audit;

  public ClientCardOperations(Db db, Audit audit) {
    this.db = db;
    this.audit = audit;
  }

  private Map<String, Object> card(Actor actor, long id, boolean lock) {
    actor.requireClient();
    var args = new HashMap<String, Object>();
    args.put("id", id);
    return db.one(
        "SELECT c.id,c.iccid FROM cards c WHERE "
            + CardScope.visible(actor, args)
            + " AND c.id=:id"
            + (lock ? " FOR UPDATE" : ""),
        args);
  }

  @Transactional
  public void remark(Actor actor, long id, Map<String, Object> body) {
    Values.only(body, Set.of("remark"));
    String remark = Values.text(body, "remark", 256, false);
    var row = card(actor, id, true);
    write(row, remark == null ? "" : remark);
    audit.record(actor, "update_remark", "cards", id);
  }

  private void write(Map<String, Object> row, String value) {
    // Keep the two existing representations consistent; an empty remark explicitly clears both.
    var args = Map.of("id", row.get("id"), "iccid", row.get("iccid"), "remark", value);
    db.update(
        "UPDATE agent_sim_cards SET remarks=:remark,updated_at=NOW(6) WHERE iccid=:iccid", args);
    db.update("UPDATE cards SET remark=:remark,updated_at=NOW(6) WHERE id=:id", args);
  }

  public List<Map<String, Object>> read(MultipartFile file, boolean remarks) {
    if (file == null || file.isEmpty() || file.getSize() > 2_000_000)
      throw Api.bad("请选择2MB以内的Excel文件");
    var out = new ArrayList<Map<String, Object>>();
    try (var book = WorkbookFactory.create(file.getInputStream())) {
      if (book.getNumberOfSheets() == 0) throw Api.bad("文件没有工作表");
      var format = new DataFormatter(Locale.ROOT);
      int idCol = -1, valueCol = -1;
      boolean header = false;
      for (var row : book.getSheetAt(0)) {
        if (!header) {
          for (var cell : row) {
            String s =
                format.formatCellValue(cell).replace("\uFEFF", "").trim().toUpperCase(Locale.ROOT);
            if (Set.of("ICCID", "MSISDN", "IMSI", "卡号", "号码", "手机号码", "手机号").contains(s))
              idCol = cell.getColumnIndex();
            if (Set.of("备注", "REMARK", "REMARKS").contains(s)) valueCol = cell.getColumnIndex();
          }
          if (idCol < 0 || remarks && valueCol < 0)
            throw Api.bad(remarks ? "首行需要ICCID（或手机号码/IMSI）和备注列" : "首行需要ICCID（或手机号码/IMSI）列");
          header = true;
          continue;
        }
        var id = row.getCell(idCol);
        var value = valueCol < 0 ? null : row.getCell(valueCol);
        String ident = id == null ? "" : format.formatCellValue(id).trim(),
            text = value == null ? "" : format.formatCellValue(value);
        if (ident.isEmpty() && text.isEmpty()) continue;
        if (out.size() >= 5000) throw Api.bad("单次最多5000行");
        String error = id != null && id.getCellType() != CellType.STRING ? "号码必须为文本，避免丢失精度" : "";
        if (value != null && value.getCellType() == CellType.FORMULA) error = "备注不能为公式";
        out.add(
            Map.of("row", row.getRowNum() + 1, "identifier", ident, "value", text, "error", error));
      }
    } catch (Api.Failure e) {
      throw e;
    } catch (Exception e) {
      throw Api.bad("无法读取Excel，请选择未加密的.xlsx或.xls文件");
    }
    if (out.isEmpty()) throw Api.bad("文件没有可处理的数据");
    return out;
  }

  @Transactional
  public Map<String, Object> apply(
      Actor actor, List<Map<String, Object>> items, boolean remarks, boolean commit) {
    actor.requireClient();
    if (items == null || items.isEmpty() || items.size() > 5000) throw Api.bad("每次处理1至5000行");
    var ids =
        items.stream()
            .map(r -> Objects.toString(r.get("identifier"), "").trim())
            .distinct()
            .toList();
    var index = new HashMap<String, Set<Long>>();
    var cards = new HashMap<Long, Map<String, Object>>();
    for (int i = 0; i < ids.size(); i += 500) {
      var args = new HashMap<String, Object>();
      args.put("ids", ids.subList(i, Math.min(i + 500, ids.size())));
      for (var c :
          db.rows(
              "SELECT c.id,c.iccid,c.msisdn,c.imsi FROM cards c WHERE "
                  + CardScope.visible(actor, args)
                  + " AND (c.iccid IN (:ids) OR c.msisdn IN (:ids) OR c.imsi IN (:ids))"
                  + (commit ? " FOR UPDATE" : ""),
              args)) {
        long id = ((Number) c.get("id")).longValue();
        cards.put(id, c);
        for (var key : List.of("iccid", "msisdn", "imsi"))
          if (c.get(key) != null)
            index.computeIfAbsent(c.get(key).toString(), k -> new LinkedHashSet<>()).add(id);
      }
    }
    var errors = new ArrayList<Map<String, Object>>();
    var valid = new LinkedHashMap<Long, String>();
    for (var item : items) {
      String identifier = Objects.toString(item.get("identifier"), "").trim(),
          value = Objects.toString(item.get("value"), ""),
          error = Objects.toString(item.get("error"), "");
      var matched = index.getOrDefault(identifier, Set.of());
      if (error.isEmpty() && !identifier.matches("[0-9A-Za-z_-]{1,50}")) error = "号码格式不正确";
      if (error.isEmpty() && matched.size() != 1)
        error = matched.isEmpty() ? "未匹配到可操作的卡片" : "号码匹配多张卡，请改用ICCID";
      if (error.isEmpty() && remarks && value.length() > 256) error = "备注最多256个字符";
      if (error.isEmpty() && valid.containsKey(matched.iterator().next()))
        error = "同一卡片重复出现，请合并后上传";
      if (!error.isEmpty())
        errors.add(Map.of("row", item.get("row"), "identifier", identifier, "reason", error));
      else valid.put(matched.iterator().next(), value);
    }
    if (commit && !errors.isEmpty()) throw Api.conflict("文件存在错误，尚未保存任何备注，请修正后重新预览");
    if (commit && !remarks) throw Api.bad("号码预览不能修改卡片");
    if (commit)
      for (var entry : valid.entrySet()) {
        write(cards.get(entry.getKey()), entry.getValue());
        audit.record(actor, "import_remark", "cards", entry.getKey());
      }
    return Map.of(
        "total",
        items.size(),
        "valid_count",
        valid.size(),
        "errors",
        errors,
        "committed",
        commit,
        "iccids",
        valid.keySet().stream().map(id -> cards.get(id).get("iccid")).toList());
  }
}
