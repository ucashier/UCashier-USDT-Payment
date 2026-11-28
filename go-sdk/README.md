# UCashier Go SDK

商户后端接入 UCashier 收款 / 出款的最小客户端。Go 1.18+，只用标准库。

## 安装

```bash
go get github.com/ucashier/UCashier-USDT-Payment/go-sdk@latest
```

也可以直接拷贝 `ucashier.go`。

## 使用

```go
import ucashier "github.com/ucashier/UCashier-USDT-Payment/go-sdk"

client := ucashier.NewClient("你的 appId", "你的 appSecret", ucashier.Test) // 生产换成 ucashier.Release

// 收款：返回 orderNo、cryptoAmount（应付币数，可能被微调）、payUrl（收银台链接）等
order, err := client.CreateOrder(map[string]string{
	"merchantOrderNo": "ORD202611280001", // 5~32 位，商户内唯一
	"network":         "TRC",             // TRC / ERC
	"asset":           "USDT",            // TRC 仅 USDT；ERC 支持 USDT / USDC
	"amount":          "100.00",
	"currency":        "USD",
	"notifyUrl":       "https://your.site/ucashier/order-notify",
	"redirectUrl":     "https://your.site/paid", // 可选
	"attach":          "uid=42",                 // 可选，原样回传
})

// 出款
wd, err := client.CreateWithdraw(map[string]string{
	"merchantOrderNo": "WD2026112800000001", // 14~32 位，商户内唯一
	"network":         "TRC",
	"asset":           "USDT",
	"cryptoAmount":    "10.5",
	"toAddress":       "T...",
	"notifyUrl":       "https://your.site/ucashier/withdraw-notify",
})
var e *ucashier.Error
if errors.As(err, &e) && e.Code == "NETWORK_ERROR" {
	// 结果未知：只能用同一个 merchantOrderNo 重试，或先对账
}
_ = wd["status"] // success / checking

// 对账：创建时间闭区间 [start, end]，Unix 秒，跨度 <= 7 天
page, err := client.QueryOrders(start, end, 1, 15)
page, err = client.QueryWithdraws(start, end, 1, 15)
```

## 回调

```go
// 必须用原始请求体验签
http.HandleFunc("/ucashier/order-notify", func(w http.ResponseWriter, r *http.Request) {
	body, _ := io.ReadAll(r.Body)
	data, err := client.VerifyOrderNotify(body)
	if err != nil {
		w.WriteHeader(http.StatusBadRequest)
		return
	}
	_ = data // 按 data["merchantOrderNo"] 幂等处理 data["status"]
	w.Header().Set("Content-Type", "application/json")
	w.Write([]byte(ucashier.NotifyAck))
})
```

出款回调用 `client.VerifyWithdrawNotify(body)`。

## 错误

失败返回 `*ucashier.Error{Code, Message, RequestID}`，`Code` 取值见下文「常见错误码」。超时等可改 `client.HTTP`（默认 60s）。

## 测试

```bash
go test ./...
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
