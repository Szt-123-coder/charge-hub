package com.chargehub.user;

import com.chargehub.common.Result;
import com.chargehub.infra.ratelimit.RateLimit;
import com.chargehub.security.SecurityUtils;
import com.chargehub.user.AuthDtos.LoginRequest;
import com.chargehub.user.AuthDtos.MeResponse;
import com.chargehub.user.AuthDtos.RegisterRequest;
import com.chargehub.user.AuthDtos.TokenResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "认证")
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    @Operation(summary = "注册（同时开通钱包）")
    @PostMapping("/auth/register")
    @RateLimit(name = "register", permits = 5, windowSeconds = 60)
    public Result<TokenResponse> register(@Valid @RequestBody RegisterRequest req) {
        return Result.ok(authService.register(req));
    }

    @Operation(summary = "登录")
    @PostMapping("/auth/login")
    @RateLimit(name = "login", permits = 100, windowSeconds = 60)
    public Result<TokenResponse> login(@Valid @RequestBody LoginRequest req) {
        return Result.ok(authService.login(req));
    }

    @Operation(summary = "当前用户")
    @GetMapping("/me")
    public Result<MeResponse> me() {
        SysUser u = authService.getById(SecurityUtils.currentUserId());
        return Result.ok(new MeResponse(u.getId(), maskPhone(u.getPhone()), u.getNickname(), u.getRole()));
    }

    private static String maskPhone(String phone) {
        return phone.length() == 11 ? phone.substring(0, 3) + "****" + phone.substring(7) : phone;
    }
}
