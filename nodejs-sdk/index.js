'use strict';

// Minimal UCashier merchant open API client (Node.js 18+, no dependencies).

const crypto = require('crypto');

const TEST = 'https://api-beta.ucashier.ink';
const RELEASE = 'https://api.ucashier.ink';
const NOTIFY_ACK = '{"status":"success"}'; // respond with this after handling a callback

const SIGN_FIELDS = {
  '/api/public/order/apply': ['appId', 'merchantOrderNo', 'network', 'asset', 'amount', 'currency', 'notifyUrl'],
  '/api/public/withdraw/apply': ['appId', 'merchantOrderNo', 'network', 'asset', 'cryptoAmount', 'toAddress', 'notifyUrl'],
  '/api/public/order/filterquery': ['appId', 'pageNo', 'pageSize', 'startTime', 'endTime'],
  '/api/public/withdraw/filterquery': ['appId', 'pageNo', 'pageSize', 'startTime', 'endTime'],
};
const ORDER_NOTIFY_FIELDS = ['appId', 'orderNo', 'merchantOrderNo', 'network', 'asset', 'cryptoAmount',
  'paidCryptoAmount', 'fee', 'paidFee', 'status', 'createdAt', 'completedAt'];
const WITHDRAW_NOTIFY_FIELDS = ['appId', 'orderNo', 'merchantOrderNo', 'network', 'asset', 'cryptoAmount',
  'toAddress', 'status', 'createdAt', 'completedAt'];

// code: server code (e.g. "100010"), NETWORK_ERROR (result unknown),
// HTTP_<status> (unexpected response) or INVALID_NOTIFY.
class UcashierError extends Error {
  constructor(code, message, requestId = '') {
    super(`${code} ${message}`);
    this.code = code;
    this.requestId = requestId;
  }
}

/** Uppercase hex HMAC-MD5 of "k1=v1&k2=v2" (keys in ASCII order, raw values). */
function sign(params, secret) {
  const text = Object.keys(params).sort().map((k) => `${k}=${params[k]}`).join('&');
  return crypto.createHmac('md5', secret).update(text, 'utf8').digest('hex').toUpperCase();
}

class UcashierClient {
  constructor(appId, appSecret, baseUrl = TEST, timeoutMs = 60000) {
    this.appId = appId;
    this.appSecret = appSecret;
    this.baseUrl = baseUrl;
    this.timeoutMs = timeoutMs;
  }

  /** params: merchantOrderNo, network, asset, amount, currency, notifyUrl, [redirectUrl, attach] */
  createOrder(params) {
    return this._call('/api/public/order/apply', params);
  }

  /**
   * params: merchantOrderNo, network, asset, cryptoAmount, toAddress, notifyUrl, [attach]
   * On NETWORK_ERROR the payout may already be on-chain: retry only with the same merchantOrderNo.
   */
  createWithdraw(params) {
    return this._call('/api/public/withdraw/apply', params);
  }

  /** Orders created in [startTime, endTime] (Unix seconds, <= 7 days). */
  queryOrders(startTime, endTime, pageNo = 1, pageSize = 15) {
    return this._call('/api/public/order/filterquery', { startTime, endTime, pageNo, pageSize });
  }

  /** Payouts created in [startTime, endTime] (Unix seconds, <= 7 days). */
  queryWithdraws(startTime, endTime, pageNo = 1, pageSize = 15) {
    return this._call('/api/public/withdraw/filterquery', { startTime, endTime, pageNo, pageSize });
  }

  /** body: raw request body (string or Buffer). Returns the callback fields. */
  verifyOrderNotify(body) {
    return this._verify(body, ORDER_NOTIFY_FIELDS);
  }

  verifyWithdrawNotify(body) {
    return this._verify(body, WITHDRAW_NOTIFY_FIELDS);
  }

  async _call(path, params) {
    const body = {};
    for (const [k, v] of Object.entries(params)) body[k] = String(v);
    body.appId = this.appId;
    const signed = {};
    for (const f of SIGN_FIELDS[path]) signed[f] = body[f] ?? '';
    body.signature = sign(signed, this.appSecret);

    let res;
    let raw;
    try {
      res = await fetch(this.baseUrl + path, {
        method: 'POST',
        // Cloudflare may block default client UAs.
        headers: { 'Content-Type': 'application/json', 'User-Agent': 'ucashier-sdk-nodejs/1.0' },
        body: JSON.stringify(body),
        signal: AbortSignal.timeout(this.timeoutMs),
      });
      raw = await res.text();
    } catch (e) {
      throw new UcashierError('NETWORK_ERROR', e.message);
    }

    let env = null;
    try {
      env = JSON.parse(raw);
    } catch (e) { /* handled below */ }
    if (!env || !env.code) throw new UcashierError(`HTTP_${res.status}`, raw.slice(0, 512));
    if (env.code !== '100000') {
      const detail = typeof env.data === 'string' && env.data ? `: ${env.data}` : '';
      throw new UcashierError(env.code, (env.message || '') + detail, env.requestId || '');
    }
    return env.data;
  }

  _verify(body, fields) {
    let data = null;
    try {
      data = JSON.parse(body.toString());
    } catch (e) { /* handled below */ }
    if (!data || typeof data !== 'object' || Array.isArray(data)) {
      throw new UcashierError('INVALID_NOTIFY', 'body is not a JSON object');
    }
    const signed = {};
    for (const f of fields) signed[f] = data[f] == null ? '' : String(data[f]);
    if (signed.appId !== this.appId) throw new UcashierError('INVALID_NOTIFY', 'appId mismatch');
    const expected = Buffer.from(sign(signed, this.appSecret));
    const actual = Buffer.from(String(data.signature || ''));
    if (expected.length !== actual.length || !crypto.timingSafeEqual(expected, actual)) {
      throw new UcashierError('INVALID_NOTIFY', 'invalid signature');
    }
    return data;
  }
}

module.exports = { TEST, RELEASE, NOTIFY_ACK, UcashierClient, UcashierError, sign };
