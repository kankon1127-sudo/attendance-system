package com.wkrepo.system.interceptor;

import com.wkrepo.system.service.ScheduleTokens;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Set;

/**
 * 日程調整（/schedule/**）の CSRF 対策。システム全体には CSRF 対策がない（技術文档 #4）ため、
 * 新しい機能の範囲だけで行う：セッションに乱数のトークンを置き、POST などではフォームの _csrf
 * または X-CSRF-Token ヘッダーと一致しなければ 403 にする。
 */
@Component
public class ScheduleCsrfInterceptor implements HandlerInterceptor {

    public static final String SESSION_KEY = "scheduleCsrfToken";
    public static final String PARAMETER = "_csrf";
    public static final String HEADER = "X-CSRF-Token";
    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS");

    /** セッションのトークン（なければ作る）。画面のフォームに埋め込む */
    public static String token(HttpSession session) {
        Object token = session.getAttribute(SESSION_KEY);
        if (token instanceof String value) {
            return value;
        }
        String created = ScheduleTokens.newToken();
        session.setAttribute(SESSION_KEY, created);
        return created;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        if (SAFE_METHODS.contains(request.getMethod())) {
            return true;
        }
        HttpSession session = request.getSession(false);
        Object expected = session == null ? null : session.getAttribute(SESSION_KEY);
        String actual = request.getHeader(HEADER);
        if (actual == null) {
            actual = request.getParameter(PARAMETER);
        }
        if (expected instanceof String token && ScheduleTokens.matches(token, actual)) {
            return true;
        }
        response.sendError(HttpServletResponse.SC_FORBIDDEN);
        return false;
    }
}
