// Package ucashier is a minimal client for the UCashier merchant open API.
package ucashier

import (
	"bytes"
	"crypto/hmac"
	"crypto/md5"
	"encoding/hex"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"sort"
	"strconv"
	"strings"
	"time"
)

const (
	Test      = "https://api-beta.ucashier.ink"
	Release   = "https://api.ucashier.ink"
	NotifyAck = `{"status":"success"}` // respond with this after handling a callback
)

var signFields = map[string][]string{
	"/api/public/order/apply":          {"appId", "merchantOrderNo", "network", "asset", "amount", "currency", "notifyUrl"},
	"/api/public/withdraw/apply":       {"appId", "merchantOrderNo", "network", "asset", "cryptoAmount", "toAddress", "notifyUrl"},
	"/api/public/order/filterquery":    {"appId", "pageNo", "pageSize", "startTime", "endTime"},
	"/api/public/withdraw/filterquery": {"appId", "pageNo", "pageSize", "startTime", "endTime"},
}

var (
	orderNotifyFields    = []string{"appId", "orderNo", "merchantOrderNo", "network", "asset", "cryptoAmount", "paidCryptoAmount", "fee", "paidFee", "status", "createdAt", "completedAt"}
	withdrawNotifyFields = []string{"appId", "orderNo", "merchantOrderNo", "network", "asset", "cryptoAmount", "toAddress", "status", "createdAt", "completedAt"}
)

// Error.Code is the server code (e.g. "100010"), "NETWORK_ERROR" (result unknown),
// "HTTP_<status>" (unexpected response) or "INVALID_NOTIFY".
type Error struct {
	Code      string
	Message   string
	RequestID string
}

func (e *Error) Error() string { return "ucashier: " + e.Code + " " + e.Message }

type Client struct {
	AppID     string
	AppSecret string
	BaseURL   string
	HTTP      *http.Client
}

// NewClient: baseURL is ucashier.Test or ucashier.Release.
func NewClient(appID, appSecret, baseURL string) *Client {
	return &Client{AppID: appID, AppSecret: appSecret, BaseURL: baseURL, HTTP: &http.Client{Timeout: 60 * time.Second}}
}

// CreateOrder params: merchantOrderNo, network, asset, amount, currency, notifyUrl, [redirectUrl, attach].
func (c *Client) CreateOrder(params map[string]string) (map[string]any, error) {
	return c.call("/api/public/order/apply", params)
}

// CreateWithdraw params: merchantOrderNo, network, asset, cryptoAmount, toAddress, notifyUrl, [attach].
// On NETWORK_ERROR the payout may already be on-chain: retry only with the same merchantOrderNo.
func (c *Client) CreateWithdraw(params map[string]string) (map[string]any, error) {
	return c.call("/api/public/withdraw/apply", params)
}

// QueryOrders pages orders created in [startTime, endTime] (Unix seconds, <= 7 days).
func (c *Client) QueryOrders(startTime, endTime int64, pageNo, pageSize int) (map[string]any, error) {
	return c.call("/api/public/order/filterquery", pageParams(startTime, endTime, pageNo, pageSize))
}

// QueryWithdraws pages payouts created in [startTime, endTime] (Unix seconds, <= 7 days).
func (c *Client) QueryWithdraws(startTime, endTime int64, pageNo, pageSize int) (map[string]any, error) {
	return c.call("/api/public/withdraw/filterquery", pageParams(startTime, endTime, pageNo, pageSize))
}

// VerifyOrderNotify checks a collection callback body and returns its fields.
func (c *Client) VerifyOrderNotify(body []byte) (map[string]any, error) {
	return c.verify(body, orderNotifyFields)
}

// VerifyWithdrawNotify checks a payout callback body and returns its fields.
func (c *Client) VerifyWithdrawNotify(body []byte) (map[string]any, error) {
	return c.verify(body, withdrawNotifyFields)
}

// Sign returns uppercase hex HMAC-MD5 of "k1=v1&k2=v2" (keys in ASCII order, raw values).
func Sign(params map[string]string, secret string) string {
	keys := make([]string, 0, len(params))
	for k := range params {
		keys = append(keys, k)
	}
	sort.Strings(keys)
	pairs := make([]string, len(keys))
	for i, k := range keys {
		pairs[i] = k + "=" + params[k]
	}
	mac := hmac.New(md5.New, []byte(secret))
	mac.Write([]byte(strings.Join(pairs, "&")))
	return strings.ToUpper(hex.EncodeToString(mac.Sum(nil)))
}

func pageParams(startTime, endTime int64, pageNo, pageSize int) map[string]string {
	return map[string]string{
		"startTime": strconv.FormatInt(startTime, 10),
		"endTime":   strconv.FormatInt(endTime, 10),
		"pageNo":    strconv.Itoa(pageNo),
		"pageSize":  strconv.Itoa(pageSize),
	}
}

func (c *Client) call(path string, params map[string]string) (map[string]any, error) {
	body := map[string]string{}
	for k, v := range params {
		body[k] = v
	}
	body["appId"] = c.AppID
	signed := map[string]string{}
	for _, f := range signFields[path] {
		signed[f] = body[f]
	}
	body["signature"] = Sign(signed, c.AppSecret)

	payload, _ := json.Marshal(body)
	req, err := http.NewRequest(http.MethodPost, c.BaseURL+path, bytes.NewReader(payload))
	if err != nil {
		return nil, err
	}
	req.Header.Set("Content-Type", "application/json")
	// Cloudflare may block default client UAs.
	req.Header.Set("User-Agent", "ucashier-sdk-go/1.0")
	resp, err := c.HTTP.Do(req)
	if err != nil {
		return nil, &Error{Code: "NETWORK_ERROR", Message: err.Error()}
	}
	defer resp.Body.Close()
	raw, err := io.ReadAll(resp.Body)
	if err != nil {
		return nil, &Error{Code: "NETWORK_ERROR", Message: err.Error()}
	}

	var env struct {
		Code      string          `json:"code"`
		Message   string          `json:"message"`
		Data      json.RawMessage `json:"data"`
		RequestID string          `json:"requestId"`
	}
	if json.Unmarshal(raw, &env) != nil || env.Code == "" {
		return nil, &Error{Code: fmt.Sprintf("HTTP_%d", resp.StatusCode), Message: string(raw)}
	}
	if env.Code != "100000" {
		msg := env.Message
		var detail string
		if json.Unmarshal(env.Data, &detail) == nil && detail != "" {
			msg += ": " + detail
		}
		return nil, &Error{Code: env.Code, Message: msg, RequestID: env.RequestID}
	}
	var data map[string]any
	_ = json.Unmarshal(env.Data, &data)
	return data, nil
}

func (c *Client) verify(body []byte, fields []string) (map[string]any, error) {
	var m map[string]any
	if json.Unmarshal(body, &m) != nil || m == nil {
		return nil, &Error{Code: "INVALID_NOTIFY", Message: "body is not a JSON object"}
	}
	signed := map[string]string{}
	for _, f := range fields {
		signed[f] = str(m[f])
	}
	if signed["appId"] != c.AppID {
		return nil, &Error{Code: "INVALID_NOTIFY", Message: "appId mismatch"}
	}
	if !hmac.Equal([]byte(Sign(signed, c.AppSecret)), []byte(str(m["signature"]))) {
		return nil, &Error{Code: "INVALID_NOTIFY", Message: "invalid signature"}
	}
	return m, nil
}

func str(v any) string {
	if v == nil {
		return ""
	}
	if s, ok := v.(string); ok {
		return s
	}
	return fmt.Sprint(v)
}
