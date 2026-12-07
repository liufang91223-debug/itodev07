package cn.iot.platform.inventory;

import java.util.Locale;
import java.util.Objects;

/** Customer networking has two values; legacy allocation rows also contain SIM lifecycle labels. */
public final class CardNetworkStatus {
  private CardNetworkStatus() {}

  public static String normalize(Object value) {
    return switch (Objects.toString(value, "").trim().toLowerCase(Locale.ROOT)) {
      case "正常", "在用", "已激活", "激活", "正常使用", "可测试", "在线",
          "normal", "active", "activated", "testable", "enabled", "online" -> "正常";
      case "停机", "已停机", "手动断网", "到期断网", "停机保号", "关闭", "已关闭",
          "断网", "已断网", "已过期", "已销户", "已注销",
          "paused", "suspended", "suspend_keep", "disabled", "expired", "cancelled", "offline" -> "停机";
      default -> null;
    };
  }

  public static String resolve(Object customerNetwork, Object communication, Object carrierStatus) {
    // Lifecycle labels accidentally stored by old allocations must not hide a communication stop.
    String legacy = Objects.toString(customerNetwork, "").trim().toLowerCase(Locale.ROOT);
    if (java.util.Set.of("已激活", "激活", "可测试", "active", "activated", "testable").contains(legacy)) {
      String actual = normalize(communication);
      if (actual != null) return actual;
    }
    // Explicit customer network settings take precedence over upstream lifecycle readings.
    for (Object source : new Object[] {customerNetwork, communication, carrierStatus}) {
      String status = normalize(source);
      if (status != null) return status;
    }
    return null;
  }
}
