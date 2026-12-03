package cn.iot.platform.carrier;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.*;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;

/** Yixi v2.29: UTF-8 JSON -> cyclic byte XOR -> Base64 -> form encoding exactly once. */
final class YixiAuthStrategy implements CarrierAuthStrategy<CmccClient.Account> {
  private final ObjectMapper json;

  YixiAuthStrategy(ObjectMapper json) {
    this.json = json;
  }

  public HttpRequest build(
      CmccClient.Account account,
      String url,
      Map<String, String> params,
      boolean business,
      String[] sent)
      throws java.io.IOException {
    if (account.ak().isBlank() || account.sk().isBlank() || account.password().isBlank())
      throw cn.iot.platform.common.Api.bad("上海伊息需要配置 API_ID、API_KEY 和 API_PWD");
    var payload = new LinkedHashMap<String, String>(params);
    payload.put("pwd", account.password());
    byte[] bytes = json.writeValueAsBytes(payload),
        key = account.sk().getBytes(StandardCharsets.UTF_8);
    for (int i = 0; i < bytes.length; i++) bytes[i] ^= key[i % key.length];
    String body =
        "id="
            + URLEncoder.encode(account.ak(), StandardCharsets.UTF_8)
            + "&info="
            + URLEncoder.encode(Base64.getEncoder().encodeToString(bytes), StandardCharsets.UTF_8);
    return HttpRequest.newBuilder(URI.create(url))
        .timeout(Duration.ofSeconds(30))
        .header("Content-Type", "application/x-www-form-urlencoded;charset=UTF-8")
        .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
        .build();
  }
}
