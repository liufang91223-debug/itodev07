package cn.iot.platform.carrier;

import java.util.*;

/** Internal envelope. Vendor codes survive as diagnostics; raw messages never leave the adapter. */
public record CarrierResponse(String status, String message, Object result, Error error) {
  public enum Error {
    NONE, AUTH_EXPIRED, SIGNATURE_INVALID, MISSING_IDENTIFIER, NOT_OWNED, NOT_FOUND,
    EMPTY_RESULT, INVALID_ARGUMENT, RATE_LIMITED, INVALID_RESPONSE, TRANSPORT,
    INTERRUPTED, CIRCUIT_OPEN, UPSTREAM;
    boolean systemic() { return this == TRANSPORT || this == INVALID_RESPONSE || this == UPSTREAM; }
  }
  static CarrierResponse cmcc(Map<String, Object> raw, boolean ak, String path) {
    String code = Objects.toString(raw.get(ak ? "code" : "status"), "-1");
    Object result = raw.get(ak ? "data" : "result");
    if (ak && result instanceof Map<?, ?>) result = List.of(result);
    Error error = classify(code, path);
    if (error == Error.NONE && result == null && !Set.of("/query/changeable-sim-date","/manage/sim-communication-service","/change/sim-status").contains(path))
      error = Error.INVALID_RESPONSE;
    return new CarrierResponse(safeCode(code), error == Error.NONE ? "success" : error.name(),
        result == null ? List.of() : result, error);
  }
  static Error classify(String code, String path) {
    return switch (code) {
      case "0" -> Error.NONE;
      case "12021" -> Error.AUTH_EXPIRED;
      case "S10011" -> Error.SIGNATURE_INVALID;
      case "11011" -> Error.MISSING_IDENTIFIER;
      case "12009" -> Error.NOT_OWNED;
      case "14008", "14000" -> path.equals("/query/changeable-sim-date") ? Error.NONE : Error.EMPTY_RESULT;
      case "10001" -> path.equals("/query/sim-card-info/batch") ? Error.NOT_FOUND : Error.UPSTREAM;
      case "40001", "20001" -> Error.INVALID_ARGUMENT;
      case "S00004", "http_429" -> Error.RATE_LIMITED;
      case "transport_error" -> Error.TRANSPORT;
      case "invalid_result", "empty_result", "identity_mismatch" -> Error.INVALID_RESPONSE;
      case "interrupted" -> Error.INTERRUPTED;
      case "circuit_open" -> Error.CIRCUIT_OPEN;
      default -> Error.UPSTREAM;
    };
  }
  static String safeCode(String code) {
    return code != null && code.matches("[a-zA-Z0-9_-]{1,32}") ? code : "unknown";
  }
  Map<String, Object> envelope() {
    return Map.of("status", status, "message", message, "result", result);
  }
}
