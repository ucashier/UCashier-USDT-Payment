# UCashier Java SDK

商户后端接入 UCashier 收款 / 出款的最小客户端。Java 8+，无运行时依赖，线程安全。

## 安装

```bash
git clone https://github.com/ucashier/UCashier-USDT-Payment.git
cd UCashier-USDT-Payment/java-sdk && mvn install
```

然后在项目里引用：

```xml
<dependency>
    <groupId>ink.ucashier</groupId>
    <artifactId>ucashier-sdk-java</artifactId>
    <version>1.0.0</version>
</dependency>
```

## 使用

```java
UcashierClient client = new UcashierClient("你的 appId", "你的 appSecret", UcashierClient.TEST); // 生产换成 RELEASE

// 收款：返回 orderNo、cryptoAmount（应付币数，可能被微调）、payUrl（收银台链接）等
Map<String, String> order = new HashMap<>();
order.put("merchantOrderNo", "ORD202611280001"); // 5~32 位，商户内唯一
order.put("network", "TRC");                     // TRC / ERC
order.put("asset", "USDT");                      // TRC 仅 USDT；ERC 支持 USDT / USDC
order.put("amount", "100.00");
order.put("currency", "USD");
order.put("notifyUrl", "https://your.site/ucashier/order-notify");
order.put("attach", "uid=42");                   // 可选，原样回传
Map<String, Object> created = client.createOrder(order);

// 出款
Map<String, String> wd = new HashMap<>();
wd.put("merchantOrderNo", "WD2026112800000001"); // 14~32 位，商户内唯一
wd.put("network", "TRC");
wd.put("asset", "USDT");
wd.put("cryptoAmount", "10.5");
wd.put("toAddress", "T...");
wd.put("notifyUrl", "https://your.site/ucashier/withdraw-notify");
try {
    Object status = client.createWithdraw(wd).get("status"); // success / checking
} catch (UcashierException e) {
    if ("NETWORK_ERROR".equals(e.getErrorCode())) {
        // 结果未知：只能用同一个 merchantOrderNo 重试，或先对账
    }
    throw e;
}

// 对账：创建时间闭区间 [start, end]，Unix 秒，跨度 <= 7 天
client.queryOrders(start, end, 1, 15);
client.queryWithdraws(start, end, 1, 15);
```

响应里的数字按原始字符串返回，金额请用 `BigDecimal` 处理。

## 回调

```java
// Spring 示例；必须用原始请求体验签
@PostMapping(value = "/ucashier/order-notify", produces = "application/json")
public ResponseEntity<String> orderNotify(@RequestBody String body) {
    Map<String, Object> data;
    try {
        data = client.verifyOrderNotify(body);
    } catch (UcashierException e) {
        return ResponseEntity.badRequest().build();
    }
    // 按 data.get("merchantOrderNo") 幂等处理 data.get("status")
    return ResponseEntity.ok(UcashierClient.NOTIFY_ACK);
}
```

出款回调用 `client.verifyWithdrawNotify(body)`。

## 错误

所有失败都抛 `UcashierException`（运行时异常），带 `getErrorCode()`、`getRequestId()`，错误码取值见下文「常见错误码」。超时用 `client.setTimeoutMillis(...)`，默认 60s。

## 测试

```bash
mvn test
```

## 常见错误码

| code | 含义 |
|---|---|
| `100002` | 参数错误 |
| `100005` | 限流（收款 20 次/秒、出款 10 次/秒，按商户） |
| `100006` | 禁止访问（商户未启用等） |
| `100010` | 签名错误 |
| `300012` / `300039` / `300040` | 余额 / 出款余额 / 手续费不足 |
| `300031` | 出款单号已存在 |
| `NETWORK_ERROR` | 网络异常，结果未知 |
| `HTTP_<status>` | 非预期响应（如被 Cloudflare 拦截） |
| `INVALID_NOTIFY` | 回调验签失败 |

## 接入须知

- 签名：HMAC-MD5（key = appSecret），按字段名 ASCII 排序拼成 `k=v&k=v`，大写 hex。SDK 自动处理。
- 金额一律传字符串，不要用 double 做账。
- 出款遇到 `NETWORK_ERROR` 可能已经打款：只能用同一个 `merchantOrderNo` 重试（重复会返回 `300031`），或先调对账接口确认。
- 回调处理完必须返回 JSON `{"status":"success"}`，否则按 10s / 60s / 600s 重试，最多共 4 次。处理逻辑要幂等。
- 出款回调只在成功时发送，约 1 分钟后到达。
- test 环境出款是 mock：扣商户余额但不上链，也不会发送出款回调。
- 网关在 Cloudflare 后面，SDK 已带自定义 `User-Agent`；自行发请求时不要用默认 UA。
