<?php

namespace Ucashier\Sdk;

/**
 * Minimal UCashier merchant open API client (PHP 7.2+, ext-curl, ext-json).
 */
class UcashierClient
{
    const TEST = 'https://api-beta.ucashier.ink';
    const RELEASE = 'https://api.ucashier.ink';
    /** Respond with this after handling a callback. */
    const NOTIFY_ACK = '{"status":"success"}';

    const SIGN_FIELDS = [
        '/api/public/order/apply' => ['appId', 'merchantOrderNo', 'network', 'asset', 'amount', 'currency', 'notifyUrl'],
        '/api/public/withdraw/apply' => ['appId', 'merchantOrderNo', 'network', 'asset', 'cryptoAmount', 'toAddress', 'notifyUrl'],
        '/api/public/order/filterquery' => ['appId', 'pageNo', 'pageSize', 'startTime', 'endTime'],
        '/api/public/withdraw/filterquery' => ['appId', 'pageNo', 'pageSize', 'startTime', 'endTime'],
    ];
    const ORDER_NOTIFY_FIELDS = ['appId', 'orderNo', 'merchantOrderNo', 'network', 'asset', 'cryptoAmount',
        'paidCryptoAmount', 'fee', 'paidFee', 'status', 'createdAt', 'completedAt'];
    const WITHDRAW_NOTIFY_FIELDS = ['appId', 'orderNo', 'merchantOrderNo', 'network', 'asset', 'cryptoAmount',
        'toAddress', 'status', 'createdAt', 'completedAt'];

    private $appId;
    private $appSecret;
    private $baseUrl;
    private $timeout;

    public function __construct(string $appId, string $appSecret, string $baseUrl = self::TEST, int $timeout = 60)
    {
        $this->appId = $appId;
        $this->appSecret = $appSecret;
        $this->baseUrl = $baseUrl;
        $this->timeout = $timeout;
    }

    /** $params: merchantOrderNo, network, asset, amount, currency, notifyUrl, [redirectUrl, attach] */
    public function createOrder(array $params)
    {
        return $this->call('/api/public/order/apply', $params);
    }

    /**
     * $params: merchantOrderNo, network, asset, cryptoAmount, toAddress, notifyUrl, [attach]
     * On NETWORK_ERROR the payout may already be on-chain: retry only with the same merchantOrderNo.
     */
    public function createWithdraw(array $params)
    {
        return $this->call('/api/public/withdraw/apply', $params);
    }

    /** Orders created in [startTime, endTime] (Unix seconds, <= 7 days). */
    public function queryOrders(int $startTime, int $endTime, int $pageNo = 1, int $pageSize = 15)
    {
        return $this->call('/api/public/order/filterquery', compact('startTime', 'endTime', 'pageNo', 'pageSize'));
    }

    /** Payouts created in [startTime, endTime] (Unix seconds, <= 7 days). */
    public function queryWithdraws(int $startTime, int $endTime, int $pageNo = 1, int $pageSize = 15)
    {
        return $this->call('/api/public/withdraw/filterquery', compact('startTime', 'endTime', 'pageNo', 'pageSize'));
    }

    /** $body: raw request body, e.g. file_get_contents('php://input'). Returns the callback fields. */
    public function verifyOrderNotify(string $body): array
    {
        return $this->verify($body, self::ORDER_NOTIFY_FIELDS);
    }

    public function verifyWithdrawNotify(string $body): array
    {
        return $this->verify($body, self::WITHDRAW_NOTIFY_FIELDS);
    }

    /** Uppercase hex HMAC-MD5 of "k1=v1&k2=v2" (keys in ASCII order, raw values). */
    public static function sign(array $params, string $secret): string
    {
        ksort($params, SORT_STRING);
        $pairs = [];
        foreach ($params as $k => $v) {
            $pairs[] = $k . '=' . $v;
        }
        return strtoupper(hash_hmac('md5', implode('&', $pairs), $secret));
    }

    private function call(string $path, array $params)
    {
        $body = array_map('strval', $params);
        $body['appId'] = $this->appId;
        $signed = [];
        foreach (self::SIGN_FIELDS[$path] as $f) {
            $signed[$f] = isset($body[$f]) ? $body[$f] : '';
        }
        $body['signature'] = self::sign($signed, $this->appSecret);

        $ch = curl_init($this->baseUrl . $path);
        curl_setopt_array($ch, [
            CURLOPT_POST => true,
            CURLOPT_POSTFIELDS => json_encode($body, JSON_UNESCAPED_SLASHES | JSON_UNESCAPED_UNICODE),
            // Cloudflare may block requests without a client UA.
            CURLOPT_HTTPHEADER => ['Content-Type: application/json', 'User-Agent: ucashier-sdk-php/1.0'],
            CURLOPT_RETURNTRANSFER => true,
            CURLOPT_TIMEOUT => $this->timeout,
        ]);
        $raw = curl_exec($ch);
        if ($raw === false) {
            throw new UcashierException('NETWORK_ERROR', curl_error($ch));
        }
        $status = curl_getinfo($ch, CURLINFO_HTTP_CODE);

        $env = json_decode($raw, true);
        if (!is_array($env) || empty($env['code'])) {
            throw new UcashierException('HTTP_' . $status, substr($raw, 0, 512));
        }
        if ($env['code'] !== '100000') {
            $msg = isset($env['message']) ? $env['message'] : '';
            if (isset($env['data']) && is_string($env['data']) && $env['data'] !== '') {
                $msg .= ': ' . $env['data'];
            }
            throw new UcashierException($env['code'], $msg, isset($env['requestId']) ? $env['requestId'] : '');
        }
        return isset($env['data']) ? $env['data'] : null;
    }

    private function verify(string $body, array $fields): array
    {
        $data = json_decode($body, true);
        if (!is_array($data) || array_values($data) === $data) {
            throw new UcashierException('INVALID_NOTIFY', 'body is not a JSON object');
        }
        $signed = [];
        foreach ($fields as $f) {
            $signed[$f] = isset($data[$f]) ? (string) $data[$f] : '';
        }
        if ($signed['appId'] !== $this->appId) {
            throw new UcashierException('INVALID_NOTIFY', 'appId mismatch');
        }
        $signature = isset($data['signature']) ? (string) $data['signature'] : '';
        if (!hash_equals(self::sign($signed, $this->appSecret), $signature)) {
            throw new UcashierException('INVALID_NOTIFY', 'invalid signature');
        }
        return $data;
    }
}
