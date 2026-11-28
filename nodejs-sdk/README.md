# UCashier Node.js SDK

商户后端接入 UCashier 收款 / 出款的最小客户端。Node.js 18+，无依赖。

## 安装

```bash
git clone https://github.com/ucashier/UCashier-USDT-Payment.git
npm install ./UCashier-USDT-Payment/nodejs-sdk
```

也可以直接拷贝 `index.js`。

## 使用

```js
const { UcashierClient, UcashierError, TEST, RELEASE, NOTIFY_ACK } = require('ucashier-sdk');

const client = new UcashierClient('你的 appId', '你的 appSecret', TEST); // 生产换成 RELEASE

// 收款：返回 orderNo、cryptoAmount（应付币数，可能被微调）、payUrl（收银台链接）等
const order = await client.createOrder({
  merchantOrderNo: 'ORD202611280001', // 5~32 位，商户内唯一
  network: 'TRC',                     // TRC / ERC
  asset: 'USDT',                      // TRC 仅 USDT；ERC 支持 USDT / USDC
  amount: '100.00',                   // 金额用字符串
  currency: 'USD',
  notifyUrl: 'https://your.site/ucashier/order-notify',
  redirectUrl: 'https://your.site/paid', // 可选
  attach: 'uid=42',                      // 可选，原样回传
});

// 出款
try {
  const wd = await client.createWithdraw({
    merchantOrderNo: 'WD2026112800000001', // 14~32 位，商户内唯一
    network: 'TRC',
    asset: 'USDT',
    cryptoAmount: '10.5',
    toAddress: 'T...',
    notifyUrl: 'https://your.site/ucashier/withdraw-notify',
  });
  console.log(wd.status); // success / checking
} catch (e) {
  if (e instanceof UcashierError && e.code === 'NETWORK_ERROR') {
    // 结果未知：只能用同一个 merchantOrderNo 重试，或先对账
  }
  throw e;
}

// 对账：创建时间闭区间 [start, end]，Unix 秒，跨度 <= 7 天
await client.queryOrders(start, end, 1, 15);
await client.queryWithdraws(start, end);
```

## 回调

```js
// Express 示例；必须用原始请求体验签
app.post('/ucashier/order-notify', express.raw({ type: '*/*' }), (req, res) => {
  let data;
  try {
    data = client.verifyOrderNotify(req.body);
  } catch (e) {
    return res.status(400).end();
  }
  // 按 data.merchantOrderNo 幂等处理 data.status
  res.type('application/json').send(NOTIFY_ACK);
});
```

出款回调用 `client.verifyWithdrawNotify(body)`。

## 错误

所有失败都抛 `UcashierError`，带 `code`、`message`、`requestId`，`code` 取值见下文「常见错误码」。

## 测试

```bash
npm test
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
- 金额一律传字符串，不要用 number 做账。
- 出款遇到 `NETWORK_ERROR` 可能已经打款：只能用同一个 `merchantOrderNo` 重试（重复会返回 `300031`），或先调对账接口确认。
- 回调处理完必须返回 JSON `{"status":"success"}`，否则按 10s / 60s / 600s 重试，最多共 4 次。处理逻辑要幂等。
- 出款回调只在成功时发送，约 1 分钟后到达。
- test 环境出款是 mock：扣商户余额但不上链，也不会发送出款回调。
- 网关在 Cloudflare 后面，SDK 已带自定义 `User-Agent`；自行发请求时不要用默认 UA。
