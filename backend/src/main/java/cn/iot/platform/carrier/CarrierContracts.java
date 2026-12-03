package cn.iot.platform.carrier;

import java.util.*;

/** Contracts describe implemented capabilities, never the carrier's theoretical feature list. */
public final class CarrierContracts {
  private CarrierContracts() {}
  public static final Set<String> CAPABILITIES = Set.of("status", "usage", "identity", "basic",
      "batch_identity", "pcc", "group_reverse_lookup", "monthly_usage", "daily_usage", "status_change", "remote_pools");
  public static Map<String, Boolean> noCapabilities() {
    var result = new TreeMap<String, Boolean>();
    for (String key : CAPABILITIES) result.put(key, false);
    return result;
  }
  public interface Account {
    long id();
    String method();
    int rate();
    int concurrency();
  }
  public enum Priority {
    POLLING(0), INBOUND(1), MANUAL(2), DIAGNOSIS(3);
    public final int value;
    Priority(int value) { this.value = value; }
  }
  public record Context(Priority priority, boolean singleCardFallback) {
    public Context { Objects.requireNonNull(priority); }
    public static Context manual() { return new Context(Priority.MANUAL, false); }
  }
  public record Endpoint(String event, String path, int tokenBatchLimit, int akBatchLimit) {
    public Endpoint {
      if (tokenBatchLimit < 0 || akBatchLimit < 0) throw new IllegalArgumentException("Invalid batch limit");
    }
    public int batchLimit(String method) { return method.equals("ak_sk") ? akBatchLimit : tokenBatchLimit; }
    public void validate(String method, int count) {
      if (count < 0 || count > batchLimit(method))
        throw cn.iot.platform.common.Api.bad("运营商接口请求卡数超限");
    }
  }
  public static String normalizeCarrierType(String value) {
    return switch (Objects.toString(value, "").trim()) {
      case "中国移动", "中国移动集团" -> "移动";
      case "中国电信", "中国电信集团" -> "电信";
      case "中国联通", "中国联通集团" -> "联通";
      case "中国广电", "中国广电集团" -> "广电";
      default -> Objects.toString(value, "").trim();
    };
  }
}
