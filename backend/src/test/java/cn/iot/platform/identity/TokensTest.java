package cn.iot.platform.identity;

import static org.junit.jupiter.api.Assertions.*;

import cn.iot.platform.common.Api;
import cn.iot.platform.config.SecretPolicy;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

class TokensTest {
  @Test
  void refusesPublishedExampleSecretAndNeverIncludesItInErrors() {
    String placeholder = "CHANGE_ME_GENERATE_AT_LEAST_32_RANDOM_BYTES";
    var error = assertThrows(IllegalStateException.class, () -> new Tokens(placeholder, new ObjectMapper()));
    assertFalse(error.getMessage().contains(placeholder));
    assertThrows(IllegalStateException.class, () -> SecretPolicy.require("BOOTSTRAP_PASSWORD", "CHANGE_ME_AT_LEAST_12_CHARACTERS", 12));
    assertThrows(IllegalStateException.class, () -> new Tokens("short", new ObjectMapper()));
  }

  @Test
  void rejectsTamperingAndTokensFromAnotherDeployment() {
    var tokens = new Tokens("first-test-secret-with-at-least-32-bytes", new ObjectMapper());
    String token = tokens.issue(42, "admin", "password-hash");
    assertEquals(42, tokens.verify(token).id());
    assertThrows(Api.Failure.class, () -> tokens.verify(token + "tampered"));
    var other = new Tokens("other-test-secret-with-at-least-32-bytes", new ObjectMapper());
    assertThrows(Api.Failure.class, () -> other.verify(token));
  }
}
