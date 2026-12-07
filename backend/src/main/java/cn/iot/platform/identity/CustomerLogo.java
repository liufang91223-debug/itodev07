package cn.iot.platform.identity;

import cn.iot.platform.common.Api;
import java.io.ByteArrayInputStream;
import java.util.Base64;
import javax.imageio.ImageIO;

final class CustomerLogo {
  private CustomerLogo() {}

  static String validate(Object value) {
    if (value == null || "".equals(value)) return null;
    if (!(value instanceof String image) || image.length() > 1_398_150)
      throw Api.bad("Logo 图片不能超过 1 MB");
    String prefix = image.startsWith("data:image/png;base64,") ? "data:image/png;base64,"
        : image.startsWith("data:image/jpeg;base64,") ? "data:image/jpeg;base64," : null;
    if (prefix == null) throw Api.bad("Logo 仅支持 PNG 或 JPEG 图片");
    try {
      byte[] bytes = Base64.getDecoder().decode(image.substring(prefix.length()));
      if (bytes.length > 1_048_576) throw Api.bad("Logo 图片不能超过 1 MB");
      try (var input = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
        var readers = ImageIO.getImageReaders(input);
        if (!readers.hasNext()) throw Api.bad("Logo 图片格式无效");
        var reader = readers.next();
        try {
          String format = reader.getFormatName();
          if (!(prefix.contains("png") ? format.equalsIgnoreCase("png") : format.equalsIgnoreCase("jpeg")))
            throw Api.bad("Logo 图片格式无效");
          reader.setInput(input);
          if (reader.getWidth(0) > 4096 || reader.getHeight(0) > 4096)
            throw Api.bad("Logo 图片尺寸不能超过 4096 × 4096");
        } finally { reader.dispose(); }
      }
    } catch (IllegalArgumentException | java.io.IOException e) {
      throw Api.bad("Logo 图片格式无效");
    }
    return image;
  }
}
