package com.test.test.common.security;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * 요청자가 관리자인가 — 인가 판단은 서비스에 두고 컨트롤러는 얇게 유지한다(컨벤션 §1).
 *
 * <p>{@code /uploads}·쪽 이미지는 permitAll 이라 시큐리티가 걸러 주지 않지만, JWT 필터는 토큰·쿠키가 있으면
 * 경로와 무관하게 인증을 채워 둔다. 역할 문자열에 ROLE_ 접두가 없다(02 §0-3).
 */
public final class AdminAuthority {

    private static final String ADMIN_AUTHORITY = "ADMIN";

    private AdminAuthority() {
    }

    public static boolean isAdmin() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            return false;
        }
        return authentication.getAuthorities().stream()
                .anyMatch(authority -> ADMIN_AUTHORITY.equals(authority.getAuthority()));
    }
}
