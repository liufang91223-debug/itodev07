package cn.iot.platform.carrier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import cn.iot.platform.common.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SupplierEndpointPolicyTest {
  @Test
  void rejectsUnapprovedOriginsIncludingMetadataLoopbackAndCredentialExfiltration() {
    var policy = new SupplierEndpointPolicy("https://supplier.example,http://legacy.example:8006");
    assertDoesNotThrow(() -> policy.check("https://SUPPLIER.example:443/m2m_api/v1/query/"));
    assertDoesNotThrow(() -> policy.check("http://legacy.example:8006/gateway"));
    for (String url : new String[] {
      "http://169.254.169.254/latest/meta-data", "http://127.0.0.1:8080", "http://[::1]",
      "http://mysql:3306", "https://supplier.example.attacker.test", "https://attacker.test",
      "https://supplier.example@attacker.test", "https://supplier.example:8443/api",
      "http://supplier.example", "https://supplier.example/api?redirect=evil",
      "https://supplier.example/#fragment", "file:" + "///etc/passwd", "//supplier.example"
    }) assertThrows(Api.Failure.class, () -> policy.check(url), url);
    assertThrows(IllegalStateException.class, () -> new SupplierEndpointPolicy("https://supplier.example/path"));
    assertThrows(IllegalStateException.class, () -> new SupplierEndpointPolicy("*"));
    assertThrows(Api.Failure.class, () -> new SupplierEndpointPolicy("").check("https://supplier.example"));
  }

  @Test
  void transportRejectsDatabaseUrlsBeforeSendingCredentialsOrAcquiringQuota() {
    var db = mock(Db.class);
    var logs = mock(JdbcCarrierCallLogs.class);
    var json = new ObjectMapper();
    var account = new CmccClient.Account(1, "ak_sk", "", "pwd", "key", "secret", 0, 1);
    var row = Map.<String, Object>of("api_adapter", "XUNZHONG", "api_server_domain", "http://127.0.0.1:9");
    var legacy = new LegacySupplierClient(json, db, logs);
    assertThrows(Api.Failure.class, () -> legacy.query(account, row, "info", "89860000000000000001", "", CarrierContracts.Context.manual()));
    var yixi = new YixiClient(json, logs);
    assertThrows(Api.Failure.class, () -> yixi.query(account, row, "info", "89860000000000000001", Map.of(), CarrierContracts.Context.manual()));
    verifyNoInteractions(db, logs);
  }
}
