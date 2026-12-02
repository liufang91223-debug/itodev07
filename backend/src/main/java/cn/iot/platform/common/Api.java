package cn.iot.platform.common;

import java.util.*;

public final class Api {
  private Api() {}

  public static Map<String, Object> ok(Object data) {
    return body(0, "success", data);
  }

  public static Map<String, Object> body(int code, String message, Object data) {
    var m = new LinkedHashMap<String, Object>();
    m.put("code", code);
    m.put("message", message);
    m.put("data", data);
    return m;
  }

  public static Map<String, Object> page(List<?> items, long total, int page, int size) {
    return Map.of(
        "code", 0, "message", "success", "items", items, "total", total, "page", page, "size",
        size);
  }

  public static Failure bad(String message) {
    return new Failure(400, 1001, message);
  }

  public static Failure missing() {
    return new Failure(404, 2001, "记录不存在");
  }

  public static Failure conflict(String message) {
    return new Failure(409, 2002, message);
  }

  public static Failure denied() {
    return new Failure(403, 1003, "没有操作权限");
  }

  public static Failure unauthenticated() {
    return new Failure(401, 1002, "登录已失效，请重新登录");
  }

  public static class Failure extends RuntimeException {
    public final int status, code;

    public Failure(int status, int code, String message) {
      super(message);
      this.status = status;
      this.code = code;
    }
  }
}
