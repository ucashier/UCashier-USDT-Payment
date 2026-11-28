# UCashier Python SDK

商户后端接入 UCashier 收款 / 出款的最小客户端。Python 3.7+，只用标准库。

## 安装

```bash
pip install -U pip
pip install "git+https://github.com/ucashier/UCashier-USDT-Payment.git#subdirectory=python-sdk"
```

pip 太旧时（如 macOS 自带的 21.2）装出来的包名会变成 `UNKNOWN`，先升级 pip。也可以直接把 `ucashier.py` 拷进项目。

## 使用

```python
from ucashier import UcashierClient, UcashierError, TEST, RELEASE, NOTIFY_ACK

client = UcashierClient("你的 appId", "你的 appSecret", TEST)  # 生产换成 RELEASE

# 收款：返回 orderNo、cryptoAmount（应付币数，可能被微调）、payUrl（收银台链接）等
order = client.create_order({
    "merchantOrderNo": "ORD202611280001",  # 5~32 位，商户内唯一
    "network": "TRC",                      # TRC / ERC
    "asset": "USDT",                       # TRC 仅 USDT；ERC 支持 USDT / USDC
    "amount": "100.00",                    # 金额用字符串
    "currency": "USD",
    "notifyUrl": "https://your.site/ucashier/order-notify",
    "redirectUrl": "https://your.site/paid",  # 可选
    "attach": "uid=42",                       # 可选，原样回传
})

# 出款
try:
    wd = client.create_withdraw({
        "merchantOrderNo": "WD2026112800000001",  # 14~32 位，商户内唯一
        "network": "TRC",
        "asset": "USDT",
        "cryptoAmount": "10.5",
        "toAddress": "T...",
        "notifyUrl": "https://your.site/ucashier/withdraw-notify",
    })
    print(wd["status"])  # success / checking
except UcashierError as e:
    if e.code == "NETWORK_ERROR":
        pass  # 结果未知：只能用同一个 merchantOrderNo 重试，或先对账
    raise

# 对账：创建时间闭区间 [start, end]，Unix 秒，跨度 <= 7 天
page = client.query_orders(start, end, page_no=1, page_size=15)
page = client.query_withdraws(start, end)
```

## 回调

```python
# Flask 示例；必须用原始请求体验签
@app.post("/ucashier/order-notify")
def order_notify():
    try:
        data = client.verify_order_notify(request.get_data())
    except UcashierError:
        return "invalid", 400
    # 按 data["merchantOrderNo"] 幂等处理 data["status"]
    return NOTIFY_ACK, 200, {"Content-Type": "application/json"}
```

出款回调用 `client.verify_withdraw_notify(body)`。

## 错误

所有失败都抛 `UcashierError(code, message, request_id)`，`code` 取值见下文「常见错误码」。

## 测试

```bash
python3 -m unittest test_ucashier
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
- 金额一律传字符串，不要用 float 做账。
- 出款遇到 `NETWORK_ERROR` 可能已经打款：只能用同一个 `merchantOrderNo` 重试（重复会返回 `300031`），或先调对账接口确认。
- 回调处理完必须返回 JSON `{"status":"success"}`，否则按 10s / 60s / 600s 重试，最多共 4 次。处理逻辑要幂等。
- 出款回调只在成功时发送，约 1 分钟后到达。
- test 环境出款是 mock：扣商户余额但不上链，也不会发送出款回调。
- 网关在 Cloudflare 后面，SDK 已带自定义 `User-Agent`；自行发请求时不要用默认 UA。
