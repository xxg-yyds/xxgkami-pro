package org.xxg.backend.backend.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.xxg.backend.backend.service.LicenseService;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

@Component
public class LicenseInterceptor implements HandlerInterceptor {

    private static final Set<String> OPEN_API_LICENSE_PATHS = Set.of(
            "/v1/use_card",
            "/v1/activate",
            "/v1/unbind_device",
            "/v1/create_cards",
            "/v1/create_api_key"
    );

    private final LicenseService licenseService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public LicenseInterceptor(LicenseService licenseService) {
        this.licenseService = licenseService;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        String path = request.getServletPath();
        if (!requiresLicense(path)) {
            return true;
        }
        if (licenseService.isValid()) {
            return true;
        }

        String message = LicenseService.LICENSE_DENIED_MESSAGE;
        if (OPEN_API_LICENSE_PATHS.contains(path)) {
            writeOpenApiError(response, message);
        } else {
            writeJsonError(response, HttpServletResponse.SC_FORBIDDEN, message);
        }
        return false;
    }

    static boolean requiresLicense(String servletPath) {
        if (servletPath == null || servletPath.isEmpty()) {
            return false;
        }
        if (servletPath.startsWith("/cards")) {
            return true;
        }
        if (servletPath.startsWith("/public/cards")) {
            return true;
        }
        if (servletPath.startsWith("/custom")) {
            return true;
        }
        if (servletPath.startsWith("/pricing")) {
            return true;
        }
        if (servletPath.startsWith("/admin/apikeys")) {
            return true;
        }
        if (servletPath.startsWith("/admin/open-platform-tokens")) {
            return true;
        }
        if (servletPath.startsWith("/admin/open-api-encryption")) {
            return true;
        }
        return OPEN_API_LICENSE_PATHS.contains(servletPath);
    }

    private void writeOpenApiError(HttpServletResponse response, String message) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", 403);
        body.put("message", message);
        body.put("success", false);
        writeJson(response, HttpServletResponse.SC_FORBIDDEN, body);
    }

    private void writeJsonError(HttpServletResponse response, int status, String message) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", false);
        body.put("message", message);
        writeJson(response, status, body);
    }

    private void writeJson(HttpServletResponse response, int status, Object body) throws Exception {
        response.setStatus(status);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write(objectMapper.writeValueAsString(body));
    }
}
