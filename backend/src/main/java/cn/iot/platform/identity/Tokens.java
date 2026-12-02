package cn.iot.platform.identity;

import cn.iot.platform.common.Api;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class Tokens {
  private final byte[] secret;
  private final ObjectMapper json;
  private final Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();

  public record Subject(long id, String type, String version) {}

  public Tokens(@Value("${app.jwt-secret}") String secret, ObjectMapper json) {
    if (secret.getBytes(StandardCharsets.UTF_8).length < 32)
      throw new IllegalStateException("JWT_SECRET must contain at least 32 bytes");
    this.secret = secret.getBytes(StandardCharsets.UTF_8);
    this.json = json;
  }

  private byte[] sign(String data) throws Exception {
    Mac mac = Mac.getInstance("HmacSHA256");
    mac.init(new SecretKeySpec(secret, "HmacSHA256"));
    return mac.doFinal(data.getBytes(StandardCharsets.US_ASCII));
  }

  public String version(String hash) {
    try {
      return encoder.encodeToString(sign("credential:" + hash));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  public String issue(long id, String type, String hash) {
    try {
      long now = Instant.now().getEpochSecond();
      String header =
          encoder.encodeToString(json.writeValueAsBytes(Map.of("alg", "HS256", "typ", "JWT")));
      String claims =
          encoder.encodeToString(
              json.writeValueAsBytes(
                  Map.of(
                      "sub",
                      Long.toString(id),
                      "actor",
                      type,
                      "iss",
                      "iot-platform",
                      "iat",
                      now,
                      "exp",
                      now + (type.equals("client") ? 604800 : 86400),
                      "ver",
                      version(hash))));
      String data = header + "." + claims;
      return data + "." + encoder.encodeToString(sign(data));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  public Subject verify(String token) {
    try {
      if (token.length() > 4096) throw Api.unauthenticated();
      String[] p = token.split("\\.", -1);
      if (p.length != 3) throw Api.unauthenticated();
      var decoder = Base64.getUrlDecoder();
      var header =
          json.readValue(decoder.decode(p[0]), new TypeReference<Map<String, Object>>() {});
      if (!"HS256".equals(header.get("alg"))
          || !"JWT".equals(header.get("typ"))
          || !MessageDigest.isEqual(sign(p[0] + "." + p[1]), decoder.decode(p[2])))
        throw Api.unauthenticated();
      var c = json.readValue(decoder.decode(p[1]), new TypeReference<Map<String, Object>>() {});
      long now = Instant.now().getEpochSecond(),
          exp = ((Number) c.get("exp")).longValue(),
          iat = ((Number) c.get("iat")).longValue();
      String type = (String) c.get("actor");
      long id = Long.parseLong((String) c.get("sub"));
      if (!"iot-platform".equals(c.get("iss"))
          || exp <= now
          || iat > now + 30
          || exp - iat > 604800
          || id < 1
          || !Set.of("admin", "client").contains(type)) throw Api.unauthenticated();
      return new Subject(id, type, (String) c.get("ver"));
    } catch (Exception e) {
      throw Api.unauthenticated();
    }
  }
}
