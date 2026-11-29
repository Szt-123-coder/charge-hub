package com.chargehub.wallet;

import com.chargehub.config.AppProperties;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class PaySignerTest {

    private final PaySigner signer = new PaySigner(
            new AppProperties(null, null, new AppProperties.Pay("test-secret"), null));

    @Test
    void signatureIsIndependentOfParamOrder() {
        Map<String, String> a = new HashMap<>(Map.of("tradeNo", "RC1", "amount", "100.00"));
        Map<String, String> b = new java.util.LinkedHashMap<>();
        b.put("amount", "100.00");
        b.put("tradeNo", "RC1");
        assertThat(signer.sign(a)).isEqualTo(signer.sign(b));
    }

    @Test
    void tamperedAmountFailsVerification() {
        Map<String, String> params = Map.of("tradeNo", "RC1", "amount", "100.00");
        String sign = signer.sign(params);
        assertThat(signer.verify(params, sign)).isTrue();
        assertThat(signer.verify(Map.of("tradeNo", "RC1", "amount", "1.00"), sign)).isFalse();
        assertThat(signer.verify(params, null)).isFalse();
    }
}
