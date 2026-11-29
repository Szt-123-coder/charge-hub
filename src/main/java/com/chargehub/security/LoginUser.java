package com.chargehub.security;

/** 放进 SecurityContext 的当前用户，只含鉴权需要的字段，避免每个请求都查库 */
public record LoginUser(Long userId, String role) {
}
