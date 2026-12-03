package cn.iot.platform.carrier;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Legacy CMCC HmacSHA256 protocol; do not replace it based on the catalog's ACS3 label. */
final class CmccAkAuth implements CarrierAuthStrategy<CmccClient.Account> {
  private final ObjectMapper json;
  private final String base;
  private final Clock clock;
  CmccAkAuth(ObjectMapper json, String base, Clock clock) { this.json = json; this.base = base; this.clock = clock; }
  @Override public HttpRequest build(CmccClient.Account account, String path, Map<String, String> params,
                                    boolean business, String[] sent) throws java.io.IOException {
    String akPath = "/cmp/v5/ec" + path;
    var body = new TreeMap<String, String>(params);
    body.keySet().removeAll(Set.of("token", "transid", "refresh"));
    body.put("ak", account.ak());
    body.put("timestamp", String.valueOf(clock.instant().getEpochSecond()));
    body.put("nonce", UUID.randomUUID().toString());
    String payload = json.writeValueAsString(body);
    return HttpRequest.newBuilder(URI.create(base + akPath)).timeout(Duration.ofSeconds(15))
        .header("Content-Type", "application/json; charset=utf-8").header("Accept", "application/json")
        .header("Authorization", "Bearer method=HmacSHA256&sign=" + signature(account.sk(), akPath, payload))
        .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8)).build();
  }
  static String signature(String secret, String path, String sortedBody) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
      return Base64.getEncoder().encodeToString(mac.doFinal((path + "\n\n" + sortedBody).getBytes(StandardCharsets.UTF_8)));
    } catch (GeneralSecurityException e) { throw new IllegalStateException("Cannot sign CMCC request"); }
  }
}
