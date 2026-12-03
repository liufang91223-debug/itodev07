package cn.iot.platform.carrier;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.stream.Collectors;

/** Signatures ported from SCERP; request adapters own protocol-specific transport only. */
final class SupplierAuth {
  static Map<String,Object> signed(String adapter,String key,String secret,Map<String,Object> input,long seconds) {
    var p=new TreeMap<String,Object>(input);p.put("timestamp",seconds);
    p.put(adapter.equals("XUNZHONG")?"api_id":adapter.equals("SUNMAO")?"appid":"username",key);
    String sign;
    if(adapter.startsWith("SHUORUAN")){
      String raw=p.entrySet().stream().sorted(Map.Entry.comparingByKey(String.CASE_INSENSITIVE_ORDER)).map(e->e.getKey()+"="+e.getValue()+"&").collect(Collectors.joining())+"key="+secret;
      sign=hash("MD5",raw).toUpperCase(Locale.ROOT);
    }else{
      String raw=p.entrySet().stream().map(e->e.getKey()+"="+e.getValue()).collect(Collectors.joining("&"))+secret;
      sign=hash("SHA-256",Base64.getEncoder().encodeToString(raw.getBytes(StandardCharsets.UTF_8)));
    }
    p.put("sign",sign);return p;
  }
  static Map<String,Object> huawei(String key,String secret,String credential,Map<String,Object> input,List<String> signKeys) {
    if(credential.length()!=9)throw cn.iot.platform.common.Api.bad("华为旧协议需要9位 API Credential");
    var p=new LinkedHashMap<String,Object>(input);var values=new ArrayList<String>(List.of(key,secret));for(String k:signKeys)values.add(p.get(k).toString());
    var des=new LegacyTelecomDes();String a=credential.substring(0,3),b=credential.substring(3,6),c=credential.substring(6,9);
    p.put("sign",des.strEnc(LegacyTelecomDes.naturalOrdering(values.toArray(String[]::new)),a,b,c));
    p.put("passWord",des.strEnc(secret,a,b,c));p.put("user_id",key);return p;
  }
  private static String hash(String algorithm,String value){try{return HexFormat.of().formatHex(MessageDigest.getInstance(algorithm).digest(value.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
}
