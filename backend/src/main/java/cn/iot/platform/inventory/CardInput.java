package cn.iot.platform.inventory;

import cn.iot.platform.common.Api;
import java.io.*;
import java.time.*;
import java.time.format.*;
import java.util.*;
import org.apache.poi.ss.usermodel.*;

/** Shared parsing for pasted tables, CSV and Excel. Card identifiers remain strings. */
final class CardInput {
  private CardInput() {}
  static String type(String value) {
    if (value.matches("[0-9A-Za-z]{18,20}")) return "iccid";
    if (value.matches("[0-9]{15}")) return "imsi";
    if (value.matches("[0-9]{11,13}")) return "msisdn";
    throw Api.bad("卡号需为18至20位 ICCID、11至13位手机号码 或15位 IMSI；请按文本保存，不能使用科学计数法");
  }
  static String header(String value) {
    return switch(value.trim().toLowerCase(Locale.ROOT).replace(" ", "")) {
      case "iccid" -> "iccid";
      case "卡号", "卡片值", "卡片编号" -> "card_value";
      case "msisdn", "手机号", "手机号码" -> "msisdn";
      case "imsi" -> "imsi";
      case "开卡日期", "开卡时间", "open_date", "opendate" -> "open_date";
      default -> "";
    };
  }
  static List<Map<String,Object>> parse(String text) {
    if (text == null || text.isBlank() || text.length() > 100000) throw Api.bad("请填写卡片数据，最多500张");
    var result = new ArrayList<Map<String,Object>>();
    String[] headers = null;
    String primary = null;
    int line = 0;
    for (String raw : text.replace("\uFEFF", "").split("\\R")) {
      line++;
      if (raw.isBlank()) continue;
      String[] cells = raw.trim().split("[\\t,，]", -1);
      // Keep empty leading cells in tabular data: never shift a phone number into ICCID.
      if (raw.contains("\t")) cells = raw.split("\t", -1);
      for (int i=0;i<cells.length;i++) {
        String v=cells[i].trim();
        if(v.length()>=2 && v.startsWith("\"") && v.endsWith("\"")) v=v.substring(1,v.length()-1).replace("\"\"", "\"");
        cells[i]=v;
      }
      if (result.isEmpty() && headers==null && !header(cells[0]).isEmpty()) {
        headers=Arrays.stream(cells).map(CardInput::header).toArray(String[]::new);
        if (Arrays.stream(headers).anyMatch(String::isEmpty) || new HashSet<>(Arrays.asList(headers)).size()!=headers.length)
          throw Api.bad("表头支持 ICCID、手机号码、IMSI、开卡日期，不能重复");
        primary=headers[0];
        if(primary.equals("open_date")) throw Api.bad("第一列必须是卡号");
        continue;
      }
      if(headers==null) {
        String[] plain=raw.trim().split("[\\t ,，;；、]+");
        if(plain.length==1 || Arrays.stream(plain).allMatch(v -> v.matches("[0-9A-Za-z]{18,20}")) || Arrays.stream(plain).allMatch(v -> v.matches("[0-9]{11,13}")) || Arrays.stream(plain).allMatch(v -> v.matches("[0-9]{15}"))) {
          for(String value:plain) {
            String field=type(value);
            if(primary!=null && !primary.equals(field)) throw Api.bad("同一批请使用相同类型的卡号");
            primary=field; result.add(Map.of(field,value));
          }
          if(result.size()>500) throw Api.bad("每批最多500张，请拆分入库");
          continue;
        }
      }
      if(cells.length>4 || headers!=null && cells.length>headers.length) throw Api.bad("第"+line+"行最多4列，且不能多于表头列数");
      if(cells[0].isEmpty()) throw Api.bad("第"+line+"行第一列卡号为空");
      String detected=type(cells[0]);
      if("card_value".equals(primary)) { primary=detected; headers[0]=detected; }
      if(primary==null) primary=detected;
      if(!primary.equals(detected)) throw Api.bad("第"+line+"行卡号类型与本批不一致");
      var row=new LinkedHashMap<String,Object>();
      for(int i=0;i<cells.length;i++) {
        if(cells[i].isEmpty()) continue;
        String field=headers==null ? (i==0 ? primary : List.of("", "msisdn", "imsi", "open_date").get(i)) : headers[i];
        if(row.containsKey(field) && !row.get(field).equals(cells[i])) throw Api.bad("第"+line+"行同类号码不一致");
        if(field.equals("open_date")) {
          String v=cells[i];
          try {
            LocalDateTime d;
            if(v.matches("[0-9]{8}")) d=LocalDate.parse(v,DateTimeFormatter.BASIC_ISO_DATE).atStartOfDay();
            else if(v.length()==10) d=LocalDate.parse(v.replace('/', '-')).atStartOfDay();
            else d=LocalDateTime.parse(v.replace(' ', 'T'));
            row.put(field,d);
          } catch(DateTimeException e) { throw Api.bad("第"+line+"行开卡日期格式不正确，请使用 YYYY-MM-DD 或 YYYY-MM-DD HH:mm:ss"); }
        } else {
          if(!type(cells[i]).equals(field)) throw Api.bad("第"+line+"行 "+(field.equals("msisdn") ? "手机号码" : field.toUpperCase(Locale.ROOT))+" 格式不正确");
          row.put(field,cells[i]);
        }
      }
      result.add(row);
      if(result.size()>500) throw Api.bad("每批最多500张，请拆分入库");
    }
    if(result.isEmpty()) throw Api.bad("没有读取到卡片数据");
    return result;
  }

  static String excel(InputStream input) {
    try (Workbook book=WorkbookFactory.create(input)) {
      if(book.getNumberOfSheets()==0) throw Api.bad("Excel 没有工作表");
      var sheet=book.getSheetAt(0);
      if(sheet.getLastRowNum()>1000) throw Api.bad("每批最多500张，请移除多余空行或拆分文件");
      var formatter=new DataFormatter(Locale.ROOT);
      var text=new StringBuilder();
      for(var row:sheet) {
        if(row.getLastCellNum()>4) throw Api.bad("Excel 最多4列：卡号、手机号码、IMSI、开卡日期");
        var cells=new ArrayList<String>();
        for(int i=0;i<Math.max(1,row.getLastCellNum());i++) {
          var cell=row.getCell(i);
          if(cell!=null && cell.getCellType()==CellType.FORMULA) throw Api.bad("第"+(row.getRowNum()+1)+"行包含公式，请先粘贴为文本值");
          if(cell!=null && cell.getCellType()==CellType.NUMERIC && !DateUtil.isCellDateFormatted(cell) && Math.abs(cell.getNumericCellValue())>=1e15)
            throw Api.bad("第"+(row.getRowNum()+1)+"行卡号为长数字，Excel 可能已丢失精度，请改用原始文本卡号");
          String v=cell!=null && cell.getCellType()==CellType.NUMERIC && DateUtil.isCellDateFormatted(cell)
              ? cell.getLocalDateTimeCellValue().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")) : formatter.formatCellValue(cell).trim();
          if(v.contains("\t") || v.contains("\n") || v.contains("\r")) throw Api.bad("Excel 单元格不能包含换行或制表符");
          cells.add(v);
        }
        if(cells.stream().anyMatch(v -> !v.isEmpty())) text.append(String.join("\t",cells)).append('\n');
        if(text.length()>100000) throw Api.bad("卡片数据过多，每批最多500张");
      }
      parse(text.toString());
      return text.toString();
    } catch(Api.Failure e) { throw e; }
    catch(Exception e) { throw Api.bad("无法读取 Excel，请上传未加密的 .xlsx 或 .xls 文件"); }
  }
}
