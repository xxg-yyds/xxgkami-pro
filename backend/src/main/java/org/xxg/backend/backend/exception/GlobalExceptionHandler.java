package org.xxg.backend.backend.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.xxg.backend.backend.dto.LoginResponse;

@RestControllerAdvice
public class GlobalExceptionHandler {

    /** 与前端 services/api.js 中 AUTH_EXPIRED_PATTERNS 保持一致，触发自动登出并跳转登录页 */
    private static final String SESSION_EXPIRED_MESSAGE = "登录已过期，请重新登录";

    @ExceptionHandler(LicenseRequiredException.class)
    public ResponseEntity<LoginResponse> handleLicenseRequired(LicenseRequiredException e) {
        String msg = e.getMessage() != null && !e.getMessage().isBlank()
                ? e.getMessage()
                : org.xxg.backend.backend.service.LicenseService.LICENSE_DENIED_MESSAGE;
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(LoginResponse.error(msg));
    }

    /**
     * @PreAuthorize("hasRole('ADMIN')") 鉴权失败时抛出。
     * 若当前请求是匿名（未登录/Token 已过期或失效）触发的，前端无法从默认的
     * "Access Denied" 文案判断是登录过期，导致既不提示也不跳转登录页。
     * 这里统一识别为登录过期，返回 401 + 前端可识别的提示语，交由前端拦截器处理跳转。
     */
    @ExceptionHandler({AccessDeniedException.class, AuthorizationDeniedException.class})
    public ResponseEntity<LoginResponse> handleAccessDenied(Exception e) {
        if (isAnonymousOrUnauthenticated()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(LoginResponse.error(SESSION_EXPIRED_MESSAGE));
        }
        String msg = e.getMessage() != null && !e.getMessage().isBlank()
                ? e.getMessage()
                : "无权限访问，请使用管理员账号登录";
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(LoginResponse.error(msg));
    }

    private boolean isAnonymousOrUnauthenticated() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()) {
            return true;
        }
        return auth instanceof AnonymousAuthenticationToken;
    }

    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<LoginResponse> handleRuntimeException(RuntimeException e) {
        if (e instanceof LicenseRequiredException licenseRequired) {
            return handleLicenseRequired(licenseRequired);
        }
        if (e instanceof AccessDeniedException || e instanceof AuthorizationDeniedException) {
            return handleAccessDenied(e);
        }
        return ResponseEntity.badRequest().body(LoginResponse.error(e.getMessage()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<LoginResponse> handleException(Exception e) {
        e.printStackTrace(); // Log the full stack trace for debugging
        return ResponseEntity.internalServerError().body(LoginResponse.error("系统错误: " + e.getMessage()));
    }
}
