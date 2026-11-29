package com.chargehub.user;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.chargehub.common.BizException;
import com.chargehub.common.ErrorCode;
import com.chargehub.infra.RedisKeys;
import com.chargehub.security.JwtUtil;
import com.chargehub.user.AuthDtos.LoginRequest;
import com.chargehub.user.AuthDtos.RegisterRequest;
import com.chargehub.user.AuthDtos.TokenResponse;
import com.chargehub.wallet.WalletService;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;

@Service
@RequiredArgsConstructor
public class AuthService {

    static final int MAX_LOGIN_FAILS = 5;
    static final Duration LOCK_TIME = Duration.ofMinutes(15);

    private final SysUserMapper userMapper;
    private final WalletService walletService;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;
    private final StringRedisTemplate redis;

    /** 注册和开钱包在同一个事务里，避免出现“有用户没钱包” */
    @Transactional(rollbackFor = Exception.class)
    public TokenResponse register(RegisterRequest req) {
        SysUser u = new SysUser();
        u.setPhone(req.phone());
        u.setPasswordHash(passwordEncoder.encode(req.password()));
        u.setNickname(req.nickname());
        u.setRole("USER");
        u.setStatus(1);
        try {
            userMapper.insert(u); // 不先查再插：两次请求并发时“查”都查不到，最终靠唯一索引判重
        } catch (DuplicateKeyException e) {
            throw new BizException(ErrorCode.PHONE_EXISTS);
        }
        walletService.openWallet(u.getId());
        return token(u);
    }

    /**
     * 登录失败计数放 Redis：连续错 5 次锁 15 分钟，防暴力破解。
     * 手机号不存在和密码错误返回同一个提示，避免被用来探测哪些手机号注册过。
     */
    public TokenResponse login(LoginRequest req) {
        String failKey = RedisKeys.loginFail(req.phone());
        String fails = redis.opsForValue().get(failKey);
        if (fails != null && Integer.parseInt(fails) >= MAX_LOGIN_FAILS) {
            throw new BizException(ErrorCode.LOGIN_LOCKED);
        }
        SysUser u = userMapper.selectOne(new LambdaQueryWrapper<SysUser>().eq(SysUser::getPhone, req.phone()));
        if (u == null || !passwordEncoder.matches(req.password(), u.getPasswordHash())) {
            Long n = redis.opsForValue().increment(failKey);
            if (n != null && n == 1L) {
                redis.expire(failKey, LOCK_TIME);
            }
            throw new BizException(ErrorCode.BAD_CREDENTIALS);
        }
        if (u.getStatus() != 1) {
            throw new BizException(ErrorCode.FORBIDDEN, "账号已被禁用");
        }
        redis.delete(failKey);
        return token(u);
    }

    public SysUser getById(Long id) {
        SysUser u = userMapper.selectById(id);
        if (u == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "用户不存在");
        }
        return u;
    }

    private TokenResponse token(SysUser u) {
        return new TokenResponse(jwtUtil.issue(u.getId(), u.getRole()), jwtUtil.ttlSeconds(),
                u.getId(), u.getNickname(), u.getRole());
    }
}
