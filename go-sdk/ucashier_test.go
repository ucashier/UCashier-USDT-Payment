package ucashier

import (
	"strings"
	"testing"
)

const (
	appID     = "k-mch8x2k1p4q9"
	appSecret = "sk-w7Kp2nQm4xR9aB3c"
	notifyURL = "https://merchant.example.com/ucashier/notify"
)

const orderNotify = `{"appId":"k-mch8x2k1p4q9","orderNo":"U260822101500123456","merchantOrderNo":"ORD-20260822-0001","network":"TRC","asset":"USDT","cryptoAmount":"10.9900","paidCryptoAmount":"10.9900","fee":"0.1099","paidFee":"0.1099","status":"success","createdAt":"1787364900","completedAt":"1787365020","attach":"uid=42","signature":"C7C1D43872C30AE1CE35B3FF37F105AA"}`

func TestSign(t *testing.T) {
	cases := map[string]map[string]string{
		"07BA8514788F143D2437E0D6F4C028D0": {"appId": appID, "merchantOrderNo": "ORD-20260822-0001", "network": "TRC", "asset": "USDT", "amount": "10.99", "currency": "USD", "notifyUrl": notifyURL},
		"482A151DDB90D66BE03F2983E79854F5": {"appId": appID, "merchantOrderNo": "WD-20260822-0001", "network": "TRC", "asset": "USDT", "cryptoAmount": "45.6", "toAddress": "TExampleReceiverAddressxxxxxxxxxxxxx", "notifyUrl": notifyURL},
		"3BAC9058C582DD193B2215F3D101AB7F": {"appId": appID, "pageNo": "1", "pageSize": "15", "startTime": "1724371200", "endTime": "1724976000"},
	}
	for want, params := range cases {
		if got := Sign(params, appSecret); got != want {
			t.Errorf("got %s want %s", got, want)
		}
	}
}

func TestVerifyNotify(t *testing.T) {
	c := NewClient(appID, appSecret, Test)
	n, err := c.VerifyOrderNotify([]byte(orderNotify))
	if err != nil || n["status"] != "success" {
		t.Fatalf("valid notify rejected: %v", err)
	}
	tampered := strings.Replace(orderNotify, `"paidCryptoAmount":"10.9900"`, `"paidCryptoAmount":"99.9900"`, 1)
	if _, err := c.VerifyOrderNotify([]byte(tampered)); err == nil {
		t.Fatal("tampered notify accepted")
	}
}
