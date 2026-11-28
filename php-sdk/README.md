# UCashier PHP SDK

商户后端接入 UCashier 收款 / 出款的最小客户端。PHP 7.2+，需要 `ext-curl`、`ext-json`。

## 安装

把本目录放进项目（如 `third_party/ucashier-sdk`），在项目的 `composer.json` 里加 path 仓库：

```json
{
    "repositories": [{ "type": "path", "url": "third_party/ucashier-sdk" }],
    "require": { "ucashier/ucashier-sdk": "*" }
}
```

然后执行 `composer update ucashier/ucashier-sdk`。不用 Composer 时直接 `require` `src/` 下两个文件。

## 使用

```php
use Ucashier\Sdk\UcashierClient;
use Ucashier\Sdk\UcashierException;

$client = new UcashierClient('你的 appId', '你的 appSecret', UcashierClient::TEST); // 生产换成 RELEASE

// 收款：返回 orderNo、cryptoAmount（应付币数，可能被微调）、payUrl（收银台链接）等
$order = $client->createOrder([
    'merchantOrderNo' => 'ORD202611280001', // 5~32 位，商户内唯一
    'network' => 'TRC',                     // TRC / ERC
    'asset' => 'USDT',                      // TRC 仅 USDT；ERC 支持 USDT / USDC
    'amount' => '100.00',                   // 金额用字符串
    'currency' => 'USD',
    'notifyUrl' => 'https://your.site/ucashier/order-notify',
    'redirectUrl' => 'https://your.site/paid', // 可选
    'attach' => 'uid=42',                      // 可选，原样回传
]);

// 出款
try {
    $wd = $client->createWithdraw([
        'merchantOrderNo' => 'WD2026112800000001', // 14~32 位，商户内唯一
        'network' => 'TRC',
        'asset' => 'USDT',
        'cryptoAmount' => '10.5',
        'toAddress' => 'T...',
        'notifyUrl' => 'https://your.site/ucashier/withdraw-notify',
    ]);
    echo $wd['status']; // success / checking
} catch (UcashierException $e) {
    if ($e->errorCode === 'NETWORK_ERROR') {
        // 结果未知：只能用同一个 merchantOrderNo 重试，或先对账
    }
    throw $e;
}

// 对账：创建时间闭区间 [start, end]，Unix 秒，跨度 <= 7 天
$page = $client->queryOrders($start, $end, 1, 15);
$page = $client->queryWithdraws($start, $end);
```

## 回调

```php
// 必须用原始请求体验签
try {
    $data = $client->verifyOrderNotify(file_get_contents('php://input'));
} catch (UcashierException $e) {
    http_response_code(400);
    exit;
}
// 按 $data['merchantOrderNo'] 幂等处理 $data['status']
header('Content-Type: application/json');
echo UcashierClient::NOTIFY_ACK;
```

出款回调用 `$client->verifyWithdrawNotify($body)`。

## 错误

所有失败都抛 `UcashierException`，带公有属性 `$errorCode`、`$requestId`，`errorCode` 取值见下文「常见错误码」。

## 测试

```bash
php tests/test.php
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
