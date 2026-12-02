package cn.iot.platform.common;

import jakarta.validation.ConstraintViolationException;
import org.slf4j.*;
import org.springframework.dao.*;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@RestControllerAdvice
public class Errors {
  private static final Logger LOG = LoggerFactory.getLogger(Errors.class);

  @ExceptionHandler(Api.Failure.class)
  ResponseEntity<?> business(Api.Failure e) {
    return ResponseEntity.status(e.status).body(Api.body(e.code, e.getMessage(), null));
  }

  @ExceptionHandler({
    MethodArgumentNotValidException.class,
    ConstraintViolationException.class,
    HttpMessageNotReadableException.class,
    MethodArgumentTypeMismatchException.class,
    MissingServletRequestParameterException.class
  })
  ResponseEntity<?> invalid(Exception e) {
    return ResponseEntity.badRequest().body(Api.body(1001, "参数格式或取值不正确", null));
  }

  @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
  ResponseEntity<?> method(Exception e) {
    return ResponseEntity.status(405).body(Api.body(1001, "此接口不支持该请求方法", null));
  }

  @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
  ResponseEntity<?> media(Exception e) {
    return ResponseEntity.status(415).body(Api.body(1001, "请求内容类型不正确", null));
  }

  @ExceptionHandler(MaxUploadSizeExceededException.class)
  ResponseEntity<?> size(Exception e) {
    return ResponseEntity.status(413).body(Api.body(1001, "上传文件超过大小限制", null));
  }

  @ExceptionHandler(NoResourceFoundException.class)
  ResponseEntity<?> missing(Exception e) {
    return ResponseEntity.status(404).body(Api.body(2001, "接口不存在", null));
  }

  @ExceptionHandler({DataIntegrityViolationException.class, CannotAcquireLockException.class})
  ResponseEntity<?> conflict(Exception e) {
    return ResponseEntity.status(409).body(Api.body(2002, "数据重复、存在关联记录或正在被处理，请刷新后重试", null));
  }

  @ExceptionHandler(Exception.class)
  ResponseEntity<?> unexpected(Exception e) {
    LOG.error("Request failed; request ID is available in response headers", e);
    return ResponseEntity.internalServerError().body(Api.body(5000, "服务暂时不可用，请稍后重试", null));
  }
}
