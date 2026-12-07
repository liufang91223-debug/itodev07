package cn.iot.platform.config;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** Shared checks for configuration secrets; error messages must never contain their values. */
public final class SecretPolicy {
  private SecretPolicy() {}

  public static void require(String name, String value, int minBytes) {
    String normalized = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    if (normalized.isEmpty()
        || value.trim().getBytes(StandardCharsets.UTF_8).length < minBytes
        || normalized.contains("change_me")
        || normalized.contains("changeme")
        || normalized.contains("change-me")
        || normalized.equals("password")
        || normalized.equals("secret"))
      throw new IllegalStateException(name + " must be configured with a non-placeholder secret (at least " + minBytes + " bytes)");
  }
}
