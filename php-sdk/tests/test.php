<?php

// php tests/test.php

require __DIR__ . '/../src/UcashierClient.php';
require __DIR__ . '/../src/UcashierException.php';

use Ucashier\Sdk\UcashierClient;
use Ucashier\Sdk\UcashierException;

$appId = 'k-mch8x2k1p4q9';
$secret = 'sk-w7Kp2nQm4xR9aB3c';
$notifyUrl = 'https://merchant.example.com/ucashier/notify';
$orderNotify = '{"appId":"k-mch8x2k1p4q9","orderNo":"U260822101500123456","merchantOrderNo":"ORD-20260822-0001","network":"TRC","asset":"USDT","cryptoAmount":"10.9900","paidCryptoAmount":"10.9900","fee":"0.1099","paidFee":"0.1099","status":"success","createdAt":"1787364900","completedAt":"1787365020","attach":"uid=42","signature":"C7C1D43872C30AE1CE35B3FF37F105AA"}';

function check($ok, $name)
{
    echo ($ok ? 'ok   ' : 'FAIL ') . $name . "\n";
    if (!$ok) {
        exit(1);
    }
}

check(UcashierClient::sign(['appId' => $appId, 'merchantOrderNo' => 'ORD-20260822-0001', 'network' => 'TRC', 'asset' => 'USDT', 'amount' => '10.99', 'currency' => 'USD', 'notifyUrl' => $notifyUrl], $secret) === '07BA8514788F143D2437E0D6F4C028D0', 'sign order apply');
check(UcashierClient::sign(['appId' => $appId, 'merchantOrderNo' => 'WD-20260822-0001', 'network' => 'TRC', 'asset' => 'USDT', 'cryptoAmount' => '45.6', 'toAddress' => 'TExampleReceiverAddressxxxxxxxxxxxxx', 'notifyUrl' => $notifyUrl], $secret) === '482A151DDB90D66BE03F2983E79854F5', 'sign withdraw apply');
check(UcashierClient::sign(['appId' => $appId, 'pageNo' => '1', 'pageSize' => '15', 'startTime' => '1724371200', 'endTime' => '1724976000'], $secret) === '3BAC9058C582DD193B2215F3D101AB7F', 'sign filterquery');

$client = new UcashierClient($appId, $secret);
check($client->verifyOrderNotify($orderNotify)['status'] === 'success', 'verify notify');
try {
    $client->verifyOrderNotify(str_replace('"paidCryptoAmount":"10.9900"', '"paidCryptoAmount":"99.9900"', $orderNotify));
    check(false, 'tampered notify rejected');
} catch (UcashierException $e) {
    check($e->errorCode === 'INVALID_NOTIFY', 'tampered notify rejected');
}
