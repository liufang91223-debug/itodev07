package cn.iot.platform.carrier;

import java.math.*;
import java.util.*;

/** Convert only documented units. Unknown fields stay in snapshots instead of corrupting local columns. */
final class CarrierReadings {

  static List<Map<String,Object>> rows(Object raw){
    if(raw==null)return List.of();if(!(raw instanceof List<?> list))throw BaseCarrierClient.failure("供应商列表格式异常","invalid_result");
    return list.stream().map(LegacySupplierClient::first).toList();
  }
  static Map<String,Object> diagnostic(boolean mobile,String op,Object raw){
    var row=LegacySupplierClient.first(raw);var out=new LinkedHashMap<String,Object>();
    if(op.equals("apn")||op.equals("pcc")){
      var apns=new LinkedHashSet<String>();var codes=new LinkedHashSet<String>();
      if(mobile){Object container=row.get("APNList");if(container instanceof Map<?,?> m)for(var apn:rows(m.get("APNInfo"))){add(apns,apn.get("APNName"));pcc(codes,apn.get("PCCList"));pcc(codes,apn.get("pccList"));}pcc(codes,row.get("PCCList"));}
      else for(var prod:rows(row.get("funProdInfoList")))for(var attr:rows(prod.getOrDefault("attrInfoList",prod.get("attrInfos"))))if("APN".equalsIgnoreCase(Objects.toString(attr.get("attrName"),"")))add(apns,attr.get("attrValue"));
      if(!apns.isEmpty())out.put("apn_info",bounded(String.join(", ",apns),500));
      if(!codes.isEmpty())out.put("pcc_code",bounded(String.join(", ",codes),128));
    }else if(op.equals("communication")){
      for(var entry:rows(row.get(mobile?"communicationFunctionList":"apnInfoList"))){
        if(mobile&&!"11".equals(Objects.toString(entry.get("functionType"),"")))continue;
        String state=Objects.toString(entry.get(mobile?"openStatus":"status"),"");
        if(Set.of("0","1").contains(state))out.put("communication_status",state.equals("1")?"正常":"关闭");
        break;
      }
    }else if(op.equals("frozen")){
      String state=Objects.toString(row.get("frozenStatus"),"");if(!Set.of("0","1").contains(state))throw BaseCarrierClient.failure("未知管理冻结状态","invalid_result");
      out.put("carrier_frozen_status",state);out.put("carrier_frozen_reason",state.equals("1")?bounded(Objects.toString(row.get("frozenReason"),""),64):"");
      if(state.equals("1")&&row.get("operTime")!=null){var time=CmccClient.parseTime(row.get("operTime"));if(time!=null)out.put("carrier_frozen_at",time);}
    }
    return out;
  }
  static BigDecimal history(boolean mobile,Object raw,String iccid,String msisdn){
    var root=LegacySupplierClient.first(raw);for(var row:rows(root.get(mobile?"dataAmountList":"batchTrafficList"))){
      boolean matches=iccid.equals(Objects.toString(row.get("iccid"),""))||!msisdn.isBlank()&&msisdn.equals(Objects.toString(row.get("msisdn"),""));
      if(!matches)continue;
      if(!mobile&&!"0".equals(Objects.toString(row.get("result"),"")))throw BaseCarrierClient.failure("该卡历史流量查询失败","invalid_result");
      return mb(row.get("dataAmount"),mobile?new BigDecimal("1024"):BigDecimal.ONE);
    }
    throw BaseCarrierClient.failure("未返回所请求卡号的历史流量","invalid_result");
  }
  private static void pcc(Set<String> codes,Object raw){if(raw instanceof Map<?,?> m)raw=m.get("PCCInfo");for(var entry:rows(raw))add(codes,entry.getOrDefault("PCCServiceCode",entry.get("pccServiceCode")));}
  private static void add(Set<String> values,Object v){if(v!=null&&!v.toString().isBlank())values.add(v.toString().trim());}
  private static String bounded(String v,int max){if(v.length()>max)throw BaseCarrierClient.failure("响应字段超出存储范围","invalid_result");return v;}
  static BigDecimal mb(Object value,BigDecimal divisor){try{var n=new BigDecimal(Objects.toString(value,""));if(n.signum()<0||n.precision()>36||Math.abs(n.scale())>24)throw new IllegalArgumentException();n=n.divide(divisor,2,RoundingMode.HALF_EVEN);if(n.compareTo(new BigDecimal("1000000000000"))>=0)throw new IllegalArgumentException();return n;}catch(Exception e){throw BaseCarrierClient.failure("流量数值或单位异常","invalid_result");}}
  static String imei(Object raw) {
    String value = Objects.toString(raw, "").trim();
    // CMP documents up to 40 digits and supplies examples shorter than 15 digits.
    return value.matches("[0-9]{1,40}") && !value.matches("0+") ? value : null;
  }

  static Map<String, Object> terminalImei(boolean mobile, Object raw, String iccid) {
    if (raw == null || raw instanceof List<?> rows && rows.isEmpty()) return Map.of();
    if (raw instanceof List<?> rows && rows.size() != 1)
      throw BaseCarrierClient.failure("设备识别码查询未返回单卡结果", "identity_mismatch");
    var row = LegacySupplierClient.first(raw);
    if (row.containsKey("iccid") && !iccid.equals(Objects.toString(row.get("iccid"), "")))
      throw BaseCarrierClient.failure("响应卡号不匹配", "identity_mismatch");
    String value = imei(row.get(mobile ? "terminalDeviceImei" : "imei"));
    return value == null ? Map.of() : Map.of("device_imei", value);
  }

  static Map<String,Object> parse(String adapter,String operation,Object result,String iccid){
    if (KqlExClient.CODE.equals(adapter)) return KqlExReadings.parse(operation, result, iccid);
    if (YiranCmClient.CODE.equals(adapter)) return YiranCmReadings.parse(operation, result, iccid);
    if(YixiClient.CODE.equals(adapter))return YixiReadings.parse(operation,result,iccid);
    var row=LegacySupplierClient.first(result);var out=new LinkedHashMap<String,Object>();
    if(row.containsKey("iccid")&&!iccid.equals(Objects.toString(row.get("iccid"),"")))throw BaseCarrierClient.failure("响应卡号不匹配","identity_mismatch");
    if(operation.equals("info")){
      if (adapter.equals("JASPER")) {
        String value = imei(row.get("imei"));
        if (value != null) out.put("device_imei", value);
      }
      if(adapter.equals("HUAWEI_CT"))row=LegacySupplierClient.first(row.get("info"));
      for(String k:List.of("msisdn","imsi")){
        Object value=row.get(adapter.equals("HUAWEI_CT")?(k.equals("msisdn")?"access_number":"4G_IMSI"):k);
        if(adapter.equals("HUAWEI_CT")&&k.equals("imsi")&&(value==null||value.toString().isBlank()))value=row.get("3G_IMSI");
        if(value!=null&&!value.toString().isBlank()){if(!value.toString().matches(k.equals("imsi")?"[0-9]{15}":"[0-9]{11,15}"))throw BaseCarrierClient.failure("码号格式异常","invalid_result");out.put(k,value.toString());}
      }
      for(var e:Map.of("openDate","open_date","activeDate","activate_time","activationDate","activate_time").entrySet())if(row.get(e.getKey())!=null){var time=CmccClient.parseTime(row.get(e.getKey()));if(time!=null)out.put(e.getValue(),time);}
    }
    if(operation.equals("usage")){
      if(adapter.equals("HUAWEI_CT"))out.put("flow_used",mb(row.get("flow_used"),BigDecimal.ONE));
      else if(adapter.equals("XUNZHONG"))out.put("flow_used",mb(row.get("used"),new BigDecimal("1024")));
      else if(adapter.startsWith("SHUORUAN"))out.put("flow_used",mb(row.get("totalUsedFlow"),BigDecimal.ONE));
      // SCERP's Jasper contract already returns MB; do not divide it a second time.
      else if(adapter.equals("JASPER"))out.put("flow_used",mb(row.get("monthToDateDataUsage"),BigDecimal.ONE));
      else out.put("flow_used",mb(row.get("dataAmount"),adapter.equals("CTBOSS")?new BigDecimal("1024"):BigDecimal.ONE));
    }
    if(operation.equals("status")){
      String raw=Objects.toString(row.get(adapter.equals("JASPER")?"status":adapter.equals("CT")?"simStatus":"cardStatus"),"");String label=null;
      if(Set.of("XUNZHONG","SUNMAO").contains(adapter)){raw=Objects.toString(row.get("life_cycle"),"");String network=Objects.toString(row.get(adapter.equals("XUNZHONG")?"net_status":"network_status"),"");label=switch(raw){case "0"->"库存";case "1"->"沉默期";case "2"->network.equals("0")?"已激活":Set.of("1","2","3","4","5","6").contains(network)?"停机":null;case "3","4"->"停机";case "5"->"已销户";default->null;};}
      else if(adapter.equals("JASPER"))label=switch(raw){case "TEST_READY_NAME"->"可测试";case "INVENTORY_NAME","TRIAL_NAME"->"库存";case "ACTIVATION_READY_NAME"->"沉默期";case "ACTIVATED_NAME"->"已激活";case "DEACTIVATED_NAME"->"停机";case "RETIRED_NAME","PURGED_NAME","REPLACED_NAME"->"已销户";default->null;};
      else if(adapter.equals("HUAWEI_CT")){row=LegacySupplierClient.first(row.get("productInfo"));raw=Objects.toString(row.get("productMainStatusCd"),"");label=switch(raw){case "1"->"沉默期";case "2","3","4"->"已激活";case "5","6","7"->"停机";default->null;};}
      else if(adapter.equals("CT"))label=switch(raw){case "1"->"待激活";case "2"->"可测试";case "4"->"已激活";case "5"->"停机";default->null;};
      else if(adapter.startsWith("SHUORUAN"))label=switch(raw){case "1"->"库存";case "2"->"已激活";case "4","5"->"停机";case "6"->"可测试";case "8","9"->"已销户";default->null;};
      else label=switch(raw){case "07","1"->"待激活";case "00","2"->"已激活";case "01","02","05","06","4","5","7"->"停机";case "6"->"可测试";case "03","04","8","9"->"已销户";default->null;};
      if(label==null)throw BaseCarrierClient.failure("未识别的供应商状态","invalid_result");out.put("carrier_card_status",label);out.put("carrier_status_code",raw);
    }
    return out;
  }
}
