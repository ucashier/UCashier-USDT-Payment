"""Minimal UCashier merchant open API client (Python 3.7+, stdlib only)."""

import hashlib
import hmac
import json
import urllib.error
import urllib.request

TEST = "https://api-beta.ucashier.ink"
RELEASE = "https://api.ucashier.ink"
NOTIFY_ACK = '{"status":"success"}'  # respond with this after handling a callback

_SIGN_FIELDS = {
    "/api/public/order/apply": ["appId", "merchantOrderNo", "network", "asset", "amount", "currency", "notifyUrl"],
    "/api/public/withdraw/apply": ["appId", "merchantOrderNo", "network", "asset", "cryptoAmount", "toAddress", "notifyUrl"],
    "/api/public/order/filterquery": ["appId", "pageNo", "pageSize", "startTime", "endTime"],
    "/api/public/withdraw/filterquery": ["appId", "pageNo", "pageSize", "startTime", "endTime"],
}
_ORDER_NOTIFY_FIELDS = ["appId", "orderNo", "merchantOrderNo", "network", "asset", "cryptoAmount",
                        "paidCryptoAmount", "fee", "paidFee", "status", "createdAt", "completedAt"]
_WITHDRAW_NOTIFY_FIELDS = ["appId", "orderNo", "merchantOrderNo", "network", "asset", "cryptoAmount",
                           "toAddress", "status", "createdAt", "completedAt"]


class UcashierError(Exception):
    """code: server code (e.g. "100010"), NETWORK_ERROR (result unknown),
    HTTP_<status> (unexpected response) or INVALID_NOTIFY."""

    def __init__(self, code, message, request_id=""):
        super().__init__("{} {}".format(code, message))
        self.code = code
        self.message = message
        self.request_id = request_id


def sign(params, secret):
    """Uppercase hex HMAC-MD5 of "k1=v1&k2=v2" (keys in ASCII order, raw values)."""
    text = "&".join("{}={}".format(k, params[k]) for k in sorted(params))
    return hmac.new(secret.encode(), text.encode(), hashlib.md5).hexdigest().upper()


class UcashierClient:
    def __init__(self, app_id, app_secret, base_url=TEST, timeout=60):
        self.app_id = app_id
        self.app_secret = app_secret
        self.base_url = base_url
        self.timeout = timeout

    def create_order(self, params):
        """params: merchantOrderNo, network, asset, amount, currency, notifyUrl, [redirectUrl, attach]."""
        return self._call("/api/public/order/apply", params)

    def create_withdraw(self, params):
        """params: merchantOrderNo, network, asset, cryptoAmount, toAddress, notifyUrl, [attach].
        On NETWORK_ERROR the payout may already be on-chain: retry only with the same merchantOrderNo."""
        return self._call("/api/public/withdraw/apply", params)

    def query_orders(self, start_time, end_time, page_no=1, page_size=15):
        """Orders created in [start_time, end_time] (Unix seconds, <= 7 days)."""
        return self._call("/api/public/order/filterquery", _page(start_time, end_time, page_no, page_size))

    def query_withdraws(self, start_time, end_time, page_no=1, page_size=15):
        """Payouts created in [start_time, end_time] (Unix seconds, <= 7 days)."""
        return self._call("/api/public/withdraw/filterquery", _page(start_time, end_time, page_no, page_size))

    def verify_order_notify(self, body):
        """body: raw request body (bytes or str). Returns the callback fields."""
        return self._verify(body, _ORDER_NOTIFY_FIELDS)

    def verify_withdraw_notify(self, body):
        return self._verify(body, _WITHDRAW_NOTIFY_FIELDS)

    def _call(self, path, params):
        body = {k: str(v) for k, v in params.items()}
        body["appId"] = self.app_id
        body["signature"] = sign({f: body.get(f, "") for f in _SIGN_FIELDS[path]}, self.app_secret)
        req = urllib.request.Request(self.base_url + path, data=json.dumps(body).encode(), method="POST",
                                     headers={"Content-Type": "application/json",
                                              # Cloudflare blocks the default Python-urllib UA.
                                              "User-Agent": "ucashier-sdk-python/1.0"})
        try:
            with urllib.request.urlopen(req, timeout=self.timeout) as resp:
                status, raw = resp.status, resp.read()
        except urllib.error.HTTPError as e:
            status, raw = e.code, e.read()
        except OSError as e:
            raise UcashierError("NETWORK_ERROR", str(e))

        try:
            env = json.loads(raw)
        except ValueError:
            env = None
        if not isinstance(env, dict) or not env.get("code"):
            raise UcashierError("HTTP_{}".format(status), raw[:512].decode("utf-8", "replace"))
        if env["code"] != "100000":
            msg = env.get("message", "")
            if isinstance(env.get("data"), str) and env["data"]:
                msg += ": " + env["data"]
            raise UcashierError(env["code"], msg, env.get("requestId", ""))
        return env.get("data")

    def _verify(self, body, fields):
        try:
            data = json.loads(body)
        except ValueError:
            data = None
        if not isinstance(data, dict):
            raise UcashierError("INVALID_NOTIFY", "body is not a JSON object")
        signed = {f: "" if data.get(f) is None else str(data[f]) for f in fields}
        if signed["appId"] != self.app_id:
            raise UcashierError("INVALID_NOTIFY", "appId mismatch")
        if not hmac.compare_digest(sign(signed, self.app_secret), str(data.get("signature", ""))):
            raise UcashierError("INVALID_NOTIFY", "invalid signature")
        return data


def _page(start_time, end_time, page_no, page_size):
    return {"startTime": int(start_time), "endTime": int(end_time), "pageNo": int(page_no), "pageSize": int(page_size)}
