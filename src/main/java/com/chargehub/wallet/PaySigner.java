package com.chargehub.wallet;

import com.chargehub.config.AppProperties;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * 模拟支付渠道的签名：参数按 key 字典序拼成 a=1&b=2，用共享密钥做 HMAC-SHA256。
 * 真实渠道（微信、支付宝）用的是 RSA / 证书，但“验签 + 金额核对 + 幂等”的处理思路一样。
 */
@Component
public class PaySigner {

    private final byte[] secret;

    public PaySigner(AppProperties props) {
        this.secret = props.pay().callbackSecret().getBytes(StandardCharsets.UTF_8);
    }

    public String sign(Map<String, String> params) {
        String content = new TreeMap<>(params).entrySet().stream()
                .map(e -> e.getKey() + "=" + e.getValue())
                .collect(Collectors.joining("&"));
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(content.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** 常量时间比较，避免按比较耗时逐位猜出签名 */
    public boolean verify(Map<String, String> params, String signature) {
        if (signature == null) {
            return false;
        }
        return MessageDigest.isEqual(sign(params).getBytes(StandardCharsets.UTF_8),
                signature.getBytes(StandardCharsets.UTF_8));
    }
}
