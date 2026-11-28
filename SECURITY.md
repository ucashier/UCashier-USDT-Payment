# Security Policy / 安全策略

## Reporting a vulnerability / 报告漏洞

Please email **support@ucashier.ink** with the subject `[Security]`. Do not open a public issue for security problems.

发现安全问题请发邮件到 **support@ucashier.ink**，标题以 `[Security]` 开头。请不要公开提 issue。

## Integration checklist / 接入安全须知

- Keep the `appSecret` on your server. Never ship it to browsers, mobile apps, logs, or source control.
  `appSecret` 只能放在服务端，不要下发到浏览器、App，也不要写进日志或代码仓库。
- If the `appSecret` may have leaked, rotate it in the merchant dashboard immediately.
  怀疑 `appSecret` 泄露时，立即到商户后台重新生成。
- Verify every callback with the SDK using the raw request body before you change order state.
  每个回调都要先用 SDK 对原始请求体验签，再更新订单状态。
- Callbacks carry no timestamp or nonce, so the same signed body can be delivered more than once. Process them idempotently by `merchantOrderNo` and only accept valid status transitions.
  回调签名不含时间戳或随机数，同一份回调可能被重复送达。请按 `merchantOrderNo` 幂等处理，只接受合理的状态流转。
- A payout that fails with `NETWORK_ERROR` may already be on-chain. Retry only with the same `merchantOrderNo`, or reconcile first.
  出款返回 `NETWORK_ERROR` 时可能已经打款。只能用同一个 `merchantOrderNo` 重试，或先对账。
