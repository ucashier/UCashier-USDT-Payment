import unittest

from ucashier import UcashierClient, UcashierError, TEST, sign

APP_ID = "k-mch8x2k1p4q9"
APP_SECRET = "sk-w7Kp2nQm4xR9aB3c"
NOTIFY_URL = "https://merchant.example.com/ucashier/notify"
ORDER_NOTIFY = ('{"appId":"k-mch8x2k1p4q9","orderNo":"U260822101500123456","merchantOrderNo":"ORD-20260822-0001",'
                '"network":"TRC","asset":"USDT","cryptoAmount":"10.9900","paidCryptoAmount":"10.9900","fee":"0.1099",'
                '"paidFee":"0.1099","status":"success","createdAt":"1787364900","completedAt":"1787365020",'
                '"attach":"uid=42","signature":"C7C1D43872C30AE1CE35B3FF37F105AA"}')


class UcashierTest(unittest.TestCase):
    def test_sign(self):
        self.assertEqual(sign({"appId": APP_ID, "merchantOrderNo": "ORD-20260822-0001", "network": "TRC", "asset": "USDT",
                               "amount": "10.99", "currency": "USD", "notifyUrl": NOTIFY_URL}, APP_SECRET),
                         "07BA8514788F143D2437E0D6F4C028D0")
        self.assertEqual(sign({"appId": APP_ID, "merchantOrderNo": "WD-20260822-0001", "network": "TRC", "asset": "USDT",
                               "cryptoAmount": "45.6", "toAddress": "TExampleReceiverAddressxxxxxxxxxxxxx",
                               "notifyUrl": NOTIFY_URL}, APP_SECRET),
                         "482A151DDB90D66BE03F2983E79854F5")
        self.assertEqual(sign({"appId": APP_ID, "pageNo": "1", "pageSize": "15", "startTime": "1724371200",
                               "endTime": "1724976000"}, APP_SECRET),
                         "3BAC9058C582DD193B2215F3D101AB7F")

    def test_verify_notify(self):
        client = UcashierClient(APP_ID, APP_SECRET, TEST)
        self.assertEqual(client.verify_order_notify(ORDER_NOTIFY)["status"], "success")
        tampered = ORDER_NOTIFY.replace('"paidCryptoAmount":"10.9900"', '"paidCryptoAmount":"99.9900"')
        with self.assertRaises(UcashierError):
            client.verify_order_notify(tampered)


if __name__ == "__main__":
    unittest.main()
