package cn.iot.platform.identity;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class PasswordsTest {
  @Test
  void bcryptNeverAcceptsTruncatedPasswords() {
    var passwords = new Passwords();
    String value = "a".repeat(72);
    String hash = passwords.hash(value);
    assertTrue(passwords.verify(value, hash));
    assertFalse(passwords.verify(value + "suffix", hash));
    assertFalse(passwords.verify("密".repeat(25), hash));
    assertFalse(passwords.verify("incorrect", "$2a$invalid"));
  }
}
