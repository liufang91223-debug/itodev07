package cn.iot.platform.identity;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.HexFormat;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;

@Component
public class Passwords {
  private final BCryptPasswordEncoder bcrypt = new BCryptPasswordEncoder(12);

  public String hash(String value) {
    validate(value);
    return bcrypt.encode(value);
  }

  public void validate(String value) {
    if (value == null || value.length() < 12 || value.getBytes(StandardCharsets.UTF_8).length > 72)
      throw cn.iot.platform.common.Api.bad("密码至少12个字符，UTF-8编码不超过72字节");
  }

  public boolean modern(String hash) {
    return hash != null && hash.matches("^\\$2[aby]\\$.*");
  }

  public boolean verify(String value, String hash) {
    if (value == null
        || hash == null
        || hash.isEmpty()
        || value.getBytes(StandardCharsets.UTF_8).length > 1024) return false;
    if (modern(hash)) {
      if (value.getBytes(StandardCharsets.UTF_8).length > 72) return false;
      try { return bcrypt.matches(value, hash); }
      catch (IllegalArgumentException e) { return false; }
    }
    try {
      if (hash.matches("^[0-9a-fA-F]{16}\\$[0-9a-fA-F]{64}$")) {
        var parts = hash.split("\\$", 2);
        byte[] digest =
            MessageDigest.getInstance("SHA-256")
                .digest((parts[0] + value).getBytes(StandardCharsets.UTF_8));
        return MessageDigest.isEqual(digest, HexFormat.of().parseHex(parts[1]));
      }
      return MessageDigest.isEqual(
          value.getBytes(StandardCharsets.UTF_8), hash.getBytes(StandardCharsets.UTF_8));
    } catch (GeneralSecurityException | IllegalArgumentException e) {
      return false;
    }
  }

  // Compatibility upgrade permits existing short passwords; newly set passwords use validate().
  public String upgrade(String value) {
    return value.getBytes(StandardCharsets.UTF_8).length <= 72 ? bcrypt.encode(value) : null;
  }
}
