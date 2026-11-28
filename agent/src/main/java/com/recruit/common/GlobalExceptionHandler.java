package com.recruit.common;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.stream.Collectors;

/**
 * 全局异常处理器。
 * <p>
 * 把 Controller / Service 层抛出的异常统一转换为 {@link Result} 结构，避免堆栈泄漏给前端，
 * 同时保证所有接口返回格式一致。
 * <p>
 * HTTP 状态码映射约定：
 * <ul>
 *   <li>BusinessException(code=401) → HTTP 401（认证失败，业务层也可能抛，比如 refresh 重放被拦截）</li>
 *   <li>BusinessException(code=403) → HTTP 403（授权失败，可见性/所有权不足）</li>
 *   <li>BusinessException(其他) → HTTP 200（业务规则错误，如"分类被模型引用不能删除"）</li>
 *   <li>MethodArgumentNotValidException → HTTP 400（参数校验失败）</li>
 *   <li>兜底 Exception → HTTP 500（系统异常）</li>
 * </ul>
 * 注意：Filter 层拒绝请求（JwtAuthFilter、Spring Security exceptionHandling）会绕过本处理器，
 * 直接返回 HTTP 401/403 + JSON body，风格保持一致但走不同链路。
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /** 业务异常：按其 code 映射 HTTP 状态码 */
    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<Result<Void>> handleBusinessException(BusinessException e) {
        log.warn("业务异常: code={}, message={}", e.getCode(), e.getMessage());
        Result<Void> body = Result.error(e.getCode(), e.getMessage());
        HttpStatus httpStatus = switch (e.getCode()) {
            case 401 -> HttpStatus.UNAUTHORIZED;
            case 403 -> HttpStatus.FORBIDDEN;
            case 400 -> HttpStatus.BAD_REQUEST;
            default -> HttpStatus.OK;
        };
        return ResponseEntity.status(httpStatus).body(body);
    }

    /** 参数校验失败：返回具体字段错误，HTTP 400 */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Result<Void>> handleValidationException(MethodArgumentNotValidException e) {
        String message = e.getBindingResult().getFieldErrors().stream()
                .map(fe -> fe.getField() + ": " + fe.getDefaultMessage())
                .collect(Collectors.joining("; "));
        log.warn("参数校验失败: {}", message);
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Result.error(400, message));
    }

    /** 上传文件超过大小限制：返回 400 可读提示，而不是笼统的 500 */
    @ExceptionHandler(org.springframework.web.multipart.MaxUploadSizeExceededException.class)
    public ResponseEntity<Result<Void>> handleMaxUploadSize(Exception e) {
        log.warn("上传文件超过大小限制: {}", e.getMessage());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(Result.error(400, "上传文件过大，单个文件不能超过 20MB"));
    }

    /** 路由不存在：默认会被兜底 Exception 处理器吞成 500，这里显式返回 404，避免"接口不存在"被误判成系统故障 */
    @ExceptionHandler(org.springframework.web.servlet.resource.NoResourceFoundException.class)
    public ResponseEntity<Result<Void>> handleNotFound(Exception e) {
        log.warn("路由不存在: {}", e.getMessage());
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Result.error(404, "接口不存在"));
    }

    /** 兜底：其余未知异常统一返回 HTTP 500，详细堆栈仅打日志 */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Result<Void>> handleException(Exception e) {
        log.error("系统异常", e);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Result.error(Result.CODE_FAIL, "系统繁忙，请稍后重试"));
    }
}
