package ink.ucashier.sdk;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class UcashierClientTest {

    static final String APP_ID = "k-mch8x2k1p4q9";
    static final String SECRET = "sk-w7Kp2nQm4xR9aB3c";
    static final String NOTIFY_URL = "https://merchant.example.com/ucashier/notify";
    static final String ORDER_NOTIFY = "{\"appId\":\"k-mch8x2k1p4q9\",\"orderNo\":\"U260822101500123456\",\"merchantOrderNo\":\"ORD-20260822-0001\",\"network\":\"TRC\",\"asset\":\"USDT\",\"cryptoAmount\":\"10.9900\",\"paidCryptoAmount\":\"10.9900\",\"fee\":\"0.1099\",\"paidFee\":\"0.1099\",\"status\":\"success\",\"createdAt\":\"1787364900\",\"completedAt\":\"1787365020\",\"attach\":\"uid=42\",\"signature\":\"C7C1D43872C30AE1CE35B3FF37F105AA\"}";

    static Map<String, String> map(String... kv) {
        Map<String, String> m = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put(kv[i], kv[i + 1]);
        }
        return m;
    }

    @Test
    void sign() {
        assertEquals("07BA8514788F143D2437E0D6F4C028D0", UcashierClient.sign(map("appId", APP_ID,
                "merchantOrderNo", "ORD-20260822-0001", "network", "TRC", "asset", "USDT", "amount", "10.99",
                "currency", "USD", "notifyUrl", NOTIFY_URL), SECRET));
        assertEquals("482A151DDB90D66BE03F2983E79854F5", UcashierClient.sign(map("appId", APP_ID,
                "merchantOrderNo", "WD-20260822-0001", "network", "TRC", "asset", "USDT", "cryptoAmount", "45.6",
                "toAddress", "TExampleReceiverAddressxxxxxxxxxxxxx", "notifyUrl", NOTIFY_URL), SECRET));
        assertEquals("3BAC9058C582DD193B2215F3D101AB7F", UcashierClient.sign(map("appId", APP_ID,
                "pageNo", "1", "pageSize", "15", "startTime", "1724371200", "endTime", "1724976000"), SECRET));
    }

    @Test
    void verifyNotify() {
        UcashierClient client = new UcashierClient(APP_ID, SECRET, UcashierClient.TEST);
        assertEquals("success", client.verifyOrderNotify(ORDER_NOTIFY).get("status"));
        String tampered = ORDER_NOTIFY.replace("\"paidCryptoAmount\":\"10.9900\"", "\"paidCryptoAmount\":\"99.9900\"");
        assertEquals("INVALID_NOTIFY",
                assertThrows(UcashierException.class, () -> client.verifyOrderNotify(tampered)).getErrorCode());
    }
}
