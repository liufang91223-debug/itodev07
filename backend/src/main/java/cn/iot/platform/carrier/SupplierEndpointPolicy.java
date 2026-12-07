package cn.iot.platform.carrier;

import cn.iot.platform.common.Api;
import java.net.URI;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Only server operators can approve destinations that receive supplier credentials. */
@Component
public final class SupplierEndpointPolicy {
  public static final String DEFAULT_ORIGINS = "http://global.anhuiyk.cn:8006";
  private final Set<String> allowed;

  public SupplierEndpointPolicy(
      @Value("${carrier.allowed-origins:http://global.anhuiyk.cn:8006}") String origins) {
    var approved = new HashSet<String>();
    for (String value : origins.split(",")) {
      if (value.isBlank()) continue;
      try {
        URI uri = URI.create(value.trim());
        String path = uri.getRawPath();
        if (path != null && !path.isEmpty() && !path.equals("/")) throw new IllegalArgumentException();
        approved.add(origin(uri));
      } catch (IllegalArgumentException e) {
        throw new IllegalStateException("CARRIER_ALLOWED_ORIGINS must contain comma-separated HTTP(S) origins without credentials, paths or query strings");
      }
    }
    allowed = Set.copyOf(approved);
  }

  public void check(String url) {
    try {
      if (allowed.contains(origin(URI.create(url)))) return;
    } catch (IllegalArgumentException ignored) {
      // Return the same safe error for malformed and unapproved destinations.
    }
    throw Api.bad("供应商 API 地址未获服务器授权，请配置 CARRIER_ALLOWED_ORIGINS（协议、主机和端口须匹配）");
  }

  private static String origin(URI uri) {
    String scheme = uri.getScheme(), host = uri.getHost();
    int port = uri.getPort();
    if (scheme == null || host == null
        || !Set.of("http", "https").contains(scheme.toLowerCase(Locale.ROOT))
        || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
        || port < -1 || port == 0 || port > 65535) throw new IllegalArgumentException();
    scheme = scheme.toLowerCase(Locale.ROOT);
    return scheme + "://" + host.toLowerCase(Locale.ROOT) + ":"
        + (port == -1 ? scheme.equals("https") ? 443 : 80 : port);
  }
}
