package cn.iot.platform.carrier;

import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

/** CT v3: sign exactly the bytes sent; LC008 is an array, not an object. */
final class CtAuthStrategy {
  static String query(Map<String,Object> params) { return new TreeMap<>(params).entrySet().stream().map(e->e.getKey()+"="+e.getValue()).collect(Collectors.joining("&")); }
  static String signature(String query,String body,String secret,String timestamp) {
    try {
      String md5=HexFormat.of().formatHex(MessageDigest.getInstance("MD5").digest((query+body+secret+timestamp).getBytes(StandardCharsets.UTF_8)));
      return HexFormat.of().withUpperCase().formatHex(md5.getBytes(StandardCharsets.US_ASCII));
    }catch(Exception e){throw new IllegalStateException(e);}
  }
  static HttpRequest build(String base, CarrierEndpointCatalog.Spec spec, Map<String,Object> params, String body, String key,String secret,Clock clock) {
    String time=DateTimeFormatter.ofPattern("yyyyMMddHHmmss").withZone(ZoneOffset.UTC).format(clock.instant());
    boolean post=spec.method().equals("POST");
    String qs=post?"":query(params);
    String encoded=post?"":new TreeMap<>(params).entrySet().stream().map(e->URLEncoder.encode(e.getKey(),StandardCharsets.UTF_8)+"="+URLEncoder.encode(e.getValue().toString(),StandardCharsets.UTF_8)).collect(Collectors.joining("&"));
    var request=HttpRequest.newBuilder(URI.create(base+spec.path()+(encoded.isEmpty()?"":"?"+encoded)))
        .timeout(Duration.ofSeconds(30)).header("AppKey",key).header("Timestamp",time)
        .header("Sign",signature(qs,post?body:"",secret,time)).header("Content-Type","application/json");
    return post?request.POST(HttpRequest.BodyPublishers.ofString(body,StandardCharsets.UTF_8)).build():request.GET().build();
  }
}
