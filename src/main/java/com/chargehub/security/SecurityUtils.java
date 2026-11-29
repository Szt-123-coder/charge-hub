package com.chargehub.security;

import com.chargehub.common.BizException;
import com.chargehub.common.ErrorCode;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

public final class SecurityUtils {

    private SecurityUtils() {
    }

    public static Long currentUserId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof LoginUser user) {
            return user.userId();
        }
        throw new BizException(ErrorCode.UNAUTHORIZED);
    }

    /** 不抛异常的版本，给日志切面用 */
    public static Long currentUserIdOrNull() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getPrincipal() instanceof LoginUser user ? user.userId() : null;
    }
}
