package cn.iot.platform.identity;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.Base64;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class CustomerLogoTest {
  @Test void acceptsOneValidImageAndEmptyValue() throws Exception {
    var bytes = new ByteArrayOutputStream();
    ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", bytes);
    String logo = "data:image/png;base64," + Base64.getEncoder().encodeToString(bytes.toByteArray());
    assertEquals(logo, CustomerLogo.validate(logo));
    assertNull(CustomerLogo.validate(null));
    assertNull(CustomerLogo.validate(""));
    assertThrows(RuntimeException.class, () -> CustomerLogo.validate(logo.replace("image/png", "image/jpeg")));
    assertThrows(RuntimeException.class, () -> CustomerLogo.validate("data:image/svg+xml;base64,PHN2Zz4="));
    assertThrows(RuntimeException.class, () -> CustomerLogo.validate("data:image/png;base64,broken"));
  }
}
