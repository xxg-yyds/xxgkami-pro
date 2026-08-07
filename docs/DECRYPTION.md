# 小小怪卡密系统 Pro — 解密对接手册

> 本文档包含在其他服务器对接、解密开放 API 所需的**全部密钥与代码**。  
> 接口说明见 [OPEN_API.md](./OPEN_API.md)。

---

## 1. 环境与地址

| 项目 | 值 |
|------|-----|
| 后端 Base URL | `https://xxg-backend.xxgkami.com` |
| 获取公钥 | `GET https://xxg-backend.xxgkami.com/api/open/crypto` |
| 加密验权 | `POST https://xxg-backend.xxgkami.com/api/open/verify` |
| 加密查询 | `POST https://xxg-backend.xxgkami.com/api/open/private-check` |
| 明文查询 | `POST https://xxg-backend.xxgkami.com/api/open/public-check`（无需解密） |

---

## 2. 生产环境密钥（与服务器一致）

### 2.1 AES 密钥（解密 `data` 字段）

| 项目 | 值 |
|------|-----|
| 环境变量名 | `AES_SECRET_KEY` |
| Hex 字符串（64 字符） | `ecd63a84fba26da8d4de9c29bf654eff2aa3806104aeea458e11fce84ba49a07` |
| 字节长度 | 32 字节 |
| 算法 | AES-256-GCM |
| 服务端存储 | Cloudflare Worker Secret `AES_SECRET_KEY` |

对接时在**你的服务端**配置：

```bash
# Linux / Docker 环境变量示例
export AES_SECRET_KEY_HEX=ecd63a84fba26da8d4de9c29bf654eff2aa3806104aeea458e11fce84ba49a07
```

### 2.2 RSA 公钥（验证 `sign` 签名）

| 项目 | 值 |
|------|-----|
| 环境变量名 | `RSA_PUBLIC_KEY`（可选，也可硬编码 PEM） |
| SHA256 指纹 | `db959ecc141c77ed68c07e3216c72843e1086dddb98de05c4d3d582a93baa186` |
| 验签算法 | RSA-SHA256 |
| 签名原文 | `{timestamp}.{data}`（字符串拼接，中间一个点） |

**完整 PEM（与线上一致，2026-07-27 已校验）：**

```
-----BEGIN PUBLIC KEY-----
MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEAq3/In2LrHyxmq0Vxx486
5kjGRDZmXK1Mr63eGQeGAlLAtH3VUkM9JhzQCauleluMEJqb2KycExg51MU4EADQ
i6I7N4QzCP8DujdZhMd0V3W8sx7hRwL6im6BVuwySuAxBBYN7kCkCzHXoYSmw6EE
oJ4IBK6Hx/W7JWFdw8CwgUeD3YS+uhHLEtBy9oHZ1kyyU+1svDFfalycPZT0ijXQ
h9T0sPKEoHjlDgYf6XdMb7B7wWt/CNSEv17MB3zO51T5QJPvjsdOiLHWm18k4i84
Yh72Y3hTnkYSjCAjnFQNPIbpgNUV4lR8gXpnc8AAc0Ms0cULBbN8jdUYbTXF6N3A
JwIDAQAB
-----END PUBLIC KEY-----
```

### 2.3 密钥关系

| 密钥 | 你方是否需要 | 用途 |
|------|--------------|------|
| AES 密钥（上表 hex） | **必须** | 解密响应 `data` |
| RSA 公钥（上表 PEM） | **必须** | 验证响应 `sign` |
| RSA 私钥 | 不需要 | 仅服务端签名 |
| API Token（`xxgk_...`） | verify 接口需要 | 请求参数，非解密密钥 |

### 2.4 线上校验公钥是否变更

```bash
curl -s https://xxg-backend.xxgkami.com/api/open/crypto | node -e "
const crypto=require('crypto');
let d='';
process.stdin.on('data',c=>d+=c);
process.stdin.on('end',()=>{
  const j=JSON.parse(d);
  const k=crypto.createPublicKey(j.public_key);
  const fp=crypto.createHash('sha256').update(k.export({type:'spki',format:'der'})).digest('hex');
  console.log('fingerprint:', fp);
  console.log('match:', fp==='db959ecc141c77ed68c07e3216c72843e1086dddb98de05c4d3d582a93baa186');
});
"
```

输出 `match: true` 表示公钥未变，仍可使用本文档 PEM。

---

## 3. 加密响应结构

`verify`、`private-check` 的 HTTP Body **始终是**：

```json
{
  "timestamp": 1785067363,
  "data": "Base64字符串",
  "sign": "Base64字符串"
}
```

| 字段 | 说明 |
|------|------|
| `timestamp` | Unix 秒级时间戳，防重放，允许 ±300 秒 |
| `data` | Base64( IV 12字节 + AuthTag 16字节 + AES-GCM密文 ) |
| `sign` | Base64( RSA-SHA256( `{timestamp}.{data}` ) ) |

### data 二进制布局

```
偏移 0   : IV         12 字节
偏移 12  : AuthTag    16 字节
偏移 28  : Ciphertext 剩余全部字节
         ↑ 整体 Base64 编码 = data 字段
```

### 算法参数

| 参数 | 值 |
|------|-----|
| 对称加密 | AES-256-GCM |
| IV 长度 | 12 字节 |
| AuthTag 长度 | 16 字节 |
| 签名算法 | RSA-SHA256 |
| 签名内容 | 字符串 `{timestamp}.{data}` |
| 时间戳误差 | 300 秒 |

---

## 4. 解密流程（必须按顺序）

```
1. 读取 timestamp、data、sign
2. 校验 |本地Unix秒 - timestamp| ≤ 300
3. signContent = `${timestamp}.${data}`
4. RSA 公钥验证 sign（RSA-SHA256）
5. raw = Base64Decode(data)
6. iv = raw[0:12], authTag = raw[12:28], ciphertext = raw[28:]
7. plaintext = AES-256-GCM-Decrypt(key=aesKey, iv, ciphertext, authTag)
8. payload = JSON.parse(plaintext)
9. 断言 payload.timestamp === 外层 timestamp
10. 读取 payload.valid 作为业务结果
```

任一步失败 → 拒绝该响应，不得信任 `valid`。

---

## 5. 解密后字段说明

### verify 解密字段

| 字段 | 类型 | 说明 |
|------|------|------|
| `valid` | boolean | 是否验证通过 |
| `message` | string | 结果描述 |
| `expires_at` | string | 过期时间 ISO8601（成功时） |
| `username` | string | 用户名（成功时） |
| `used_at` | string | 本次验证时间（成功时） |
| `is_banned` | boolean | 是否封禁 |
| `ban_type` | string | `user` / `license`（失败时） |
| `banned_at` | string | 封禁时间 |
| `timestamp` | number | 内层时间戳 |

### private-check 解密字段

| 字段 | 类型 | 说明 |
|------|------|------|
| `valid` | boolean | 授权是否有效 |
| `message` | string | 结果描述 |
| `code` | string | 授权码 |
| `server_ip` | string | 绑定 IP |
| `username` | string | 用户名 |
| `expires_at` | string | 过期时间 |
| `is_expired` | boolean | 是否过期 |
| `is_banned` | boolean | 是否封禁 |
| `license_banned` | boolean | 授权是否封禁 |
| `user_banned` | boolean | 用户是否封禁 |
| `banned_at` | string \| null | 封禁时间 |
| `is_used` | boolean | 是否曾被 verify 使用 |
| `last_used_at` | string \| null | 最后 verify 时间 |
| `created_at` | string | 创建时间 |
| `timestamp` | number | 内层时间戳 |

---

## 6. Node.js 完整示例（可直接运行）

```javascript
import crypto from 'crypto';

// ========== 密钥配置 ==========
const AES_SECRET_KEY_HEX = 'ecd63a84fba26da8d4de9c29bf654eff2aa3806104aeea458e11fce84ba49a07';
const RSA_PUBLIC_KEY_PEM = `-----BEGIN PUBLIC KEY-----
MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEAq3/In2LrHyxmq0Vxx486
5kjGRDZmXK1Mr63eGQeGAlLAtH3VUkM9JhzQCauleluMEJqb2KycExg51MU4EADQ
i6I7N4QzCP8DujdZhMd0V3W8sx7hRwL6im6BVuwySuAxBBYN7kCkCzHXoYSmw6EE
oJ4IBK6Hx/W7JWFdw8CwgUeD3YS+uhHLEtBy9oHZ1kyyU+1svDFfalycPZT0ijXQ
h9T0sPKEoHjlDgYf6XdMb7B7wWt/CNSEv17MB3zO51T5QJPvjsdOiLHWm18k4i84
Yh72Y3hTnkYSjCAjnFQNPIbpgNUV4lR8gXpnc8AAc0Ms0cULBbN8jdUYbTXF6N3A
JwIDAQAB
-----END PUBLIC KEY-----`;
const API_BASE = 'https://xxg-backend.xxgkami.com';

// ========== 解密函数 ==========
export function decryptApiResponse({ timestamp, data, sign }, maxSkewSec = 300) {
  const now = Math.floor(Date.now() / 1000);
  if (Math.abs(now - Number(timestamp)) > maxSkewSec) {
    throw new Error('响应时间戳无效或已过期');
  }

  const signContent = `${timestamp}.${data}`;
  const validSign = crypto.verify(
    'RSA-SHA256',
    Buffer.from(signContent, 'utf8'),
    RSA_PUBLIC_KEY_PEM,
    Buffer.from(sign, 'base64')
  );
  if (!validSign) throw new Error('RSA 签名校验失败');

  const buf = Buffer.from(data, 'base64');
  const iv = buf.subarray(0, 12);
  const authTag = buf.subarray(12, 28);
  const ciphertext = buf.subarray(28);

  const aesKey = Buffer.from(AES_SECRET_KEY_HEX, 'hex');
  const decipher = crypto.createDecipheriv('aes-256-gcm', aesKey, iv);
  decipher.setAuthTag(authTag);
  const decrypted = Buffer.concat([
    decipher.update(ciphertext),
    decipher.final(),
  ]).toString('utf8');

  const payload = JSON.parse(decrypted);
  if (payload.timestamp !== Number(timestamp)) {
    throw new Error('内外层 timestamp 不一致');
  }
  return payload;
}

// ========== verify 调用 ==========
export async function verifyLicense(serverIp, code, token) {
  const res = await fetch(`${API_BASE}/api/open/verify`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({
      server_ip: serverIp,
      code,
      token,
      time: Math.floor(Date.now() / 1000),
    }),
  });
  return decryptApiResponse(await res.json());
}

// ========== private-check 调用 ==========
export async function privateCheck(serverIp, code) {
  const res = await fetch(`${API_BASE}/api/open/private-check`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({
      server_ip: serverIp,
      code,
      time: Math.floor(Date.now() / 1000),
    }),
  });
  return decryptApiResponse(await res.json());
}
```

---

## 7. Python 完整示例

```python
import json
import time
import base64
import requests
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import padding
from cryptography.hazmat.primitives.ciphers.aead import AESGCM

AES_SECRET_KEY_HEX = "ecd63a84fba26da8d4de9c29bf654eff2aa3806104aeea458e11fce84ba49a07"
RSA_PUBLIC_KEY_PEM = b"""-----BEGIN PUBLIC KEY-----
MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEAq3/In2LrHyxmq0Vxx486
5kjGRDZmXK1Mr63eGQeGAlLAtH3VUkM9JhzQCauleluMEJqb2KycExg51MU4EADQ
i6I7N4QzCP8DujdZhMd0V3W8sx7hRwL6im6BVuwySuAxBBYN7kCkCzHXoYSmw6EE
oJ4IBK6Hx/W7JWFdw8CwgUeD3YS+uhHLEtBy9oHZ1kyyU+1svDFfalycPZT0ijXQ
h9T0sPKEoHjlDgYf6XdMb7B7wWt/CNSEv17MB3zO51T5QJPvjsdOiLHWm18k4i84
Yh72Y3hTnkYSjCAjnFQNPIbpgNUV4lR8gXpnc8AAc0Ms0cULBbN8jdUYbTXF6N3A
JwIDAQAB
-----END PUBLIC KEY-----"""
API_BASE = "https://xxg-backend.xxgkami.com"

public_key = serialization.load_pem_public_key(RSA_PUBLIC_KEY_PEM)
aes_key = bytes.fromhex(AES_SECRET_KEY_HEX)

def decrypt_api_response(body: dict, max_skew_sec: int = 300) -> dict:
    timestamp = int(body["timestamp"])
    data_b64 = body["data"]
    sign_b64 = body["sign"]

    now = int(time.time())
    if abs(now - timestamp) > max_skew_sec:
        raise ValueError("响应时间戳无效或已过期")

    sign_content = f"{timestamp}.{data_b64}".encode("utf-8")
    public_key.verify(
        base64.b64decode(sign_b64),
        sign_content,
        padding.PKCS1v15(),
        hashes.SHA256(),
    )

    raw = base64.b64decode(data_b64)
    iv, auth_tag, ciphertext = raw[:12], raw[12:28], raw[28:]
    plaintext = AESGCM(aes_key).decrypt(iv + ciphertext + auth_tag, None)
    payload = json.loads(plaintext.decode("utf-8"))

    if payload.get("timestamp") != timestamp:
        raise ValueError("内外层 timestamp 不一致")
    return payload

def verify_license(server_ip: str, code: str, token: str) -> dict:
    resp = requests.post(
        f"{API_BASE}/api/open/verify",
        json={
            "server_ip": server_ip,
            "code": code,
            "token": token,
            "time": int(time.time()),
        },
        timeout=15,
    )
    return decrypt_api_response(resp.json())

def private_check(server_ip: str, code: str) -> dict:
    resp = requests.post(
        f"{API_BASE}/api/open/private-check",
        json={
            "server_ip": server_ip,
            "code": code,
            "time": int(time.time()),
        },
        timeout=15,
    )
    return decrypt_api_response(resp.json())
```

依赖：`pip install cryptography requests`

---

## 8. PHP 完整示例

```php
<?php
const AES_SECRET_KEY_HEX = 'ecd63a84fba26da8d4de9c29bf654eff2aa3806104aeea458e11fce84ba49a07';
const RSA_PUBLIC_KEY_PEM = <<<'PEM'
-----BEGIN PUBLIC KEY-----
MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEAq3/In2LrHyxmq0Vxx486
5kjGRDZmXK1Mr63eGQeGAlLAtH3VUkM9JhzQCauleluMEJqb2KycExg51MU4EADQ
i6I7N4QzCP8DujdZhMd0V3W8sx7hRwL6im6BVuwySuAxBBYN7kCkCzHXoYSmw6EE
oJ4IBK6Hx/W7JWFdw8CwgUeD3YS+uhHLEtBy9oHZ1kyyU+1svDFfalycPZT0ijXQ
h9T0sPKEoHjlDgYf6XdMb7B7wWt/CNSEv17MB3zO51T5QJPvjsdOiLHWm18k4i84
Yh72Y3hTnkYSjCAjnFQNPIbpgNUV4lR8gXpnc8AAc0Ms0cULBbN8jdUYbTXF6N3A
JwIDAQAB
-----END PUBLIC KEY-----
PEM;
const API_BASE = 'https://xxg-backend.xxgkami.com';

function decryptApiResponse(array $body, int $maxSkewSec = 300): array {
    $timestamp = (int)$body['timestamp'];
    $data = $body['data'];
    $sign = base64_decode($body['sign']);

    if (abs(time() - $timestamp) > $maxSkewSec) {
        throw new Exception('响应时间戳无效或已过期');
    }

    $signContent = $timestamp . '.' . $data;
    $pubKey = openssl_pkey_get_public(RSA_PUBLIC_KEY_PEM);
    $ok = openssl_verify($signContent, $sign, $pubKey, OPENSSL_ALGO_SHA256);
    if ($ok !== 1) {
        throw new Exception('RSA 签名校验失败');
    }

    $raw = base64_decode($data);
    $iv = substr($raw, 0, 12);
    $tag = substr($raw, 12, 16);
    $ciphertext = substr($raw, 28);
    $aesKey = hex2bin(AES_SECRET_KEY_HEX);

    $plaintext = openssl_decrypt(
        $ciphertext,
        'aes-256-gcm',
        $aesKey,
        OPENSSL_RAW_DATA,
        $iv,
        $tag
    );
    if ($plaintext === false) {
        throw new Exception('AES 解密失败');
    }

    $payload = json_decode($plaintext, true);
    if (($payload['timestamp'] ?? null) !== $timestamp) {
        throw new Exception('内外层 timestamp 不一致');
    }
    return $payload;
}

function verifyLicense(string $serverIp, string $code, string $token): array {
    $ch = curl_init(API_BASE . '/api/open/verify');
    curl_setopt_array($ch, [
        CURLOPT_POST => true,
        CURLOPT_RETURNTRANSFER => true,
        CURLOPT_HTTPHEADER => ['Content-Type: application/json'],
        CURLOPT_POSTFIELDS => json_encode([
            'server_ip' => $serverIp,
            'code' => $code,
            'token' => $token,
            'time' => time(),
        ]),
    ]);
    $resp = curl_exec($ch);
    curl_close($ch);
    return decryptApiResponse(json_decode($resp, true));
}
```

---

## 9. Go 完整示例

```go
package xxgkami

import (
	"crypto"
	"crypto/aes"
	"crypto/cipher"
	"crypto/rsa"
	"crypto/sha256"
	"crypto/x509"
	"encoding/base64"
	"encoding/hex"
	"encoding/json"
	"encoding/pem"
	"errors"
	"fmt"
	"math"
	"time"
)

const (
	aesSecretKeyHex = "ecd63a84fba26da8d4de9c29bf654eff2aa3806104aeea458e11fce84ba49a07"
	rsaPublicKeyPEM = `-----BEGIN PUBLIC KEY-----
MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEAq3/In2LrHyxmq0Vxx486
5kjGRDZmXK1Mr63eGQeGAlLAtH3VUkM9JhzQCauleluMEJqb2KycExg51MU4EADQ
i6I7N4QzCP8DujdZhMd0V3W8sx7hRwL6im6BVuwySuAxBBYN7kCkCzHXoYSmw6EE
oJ4IBK6Hx/W7JWFdw8CwgUeD3YS+uhHLEtBy9oHZ1kyyU+1svDFfalycPZT0ijXQ
h9T0sPKEoHjlDgYf6XdMb7B7wWt/CNSEv17MB3zO51T5QJPvjsdOiLHWm18k4i84
Yh72Y3hTnkYSjCAjnFQNPIbpgNUV4lR8gXpnc8AAc0Ms0cULBbN8jdUYbTXF6N3A
JwIDAQAB
-----END PUBLIC KEY-----`
)

type EncryptedResponse struct {
	Timestamp int64  `json:"timestamp"`
	Data      string `json:"data"`
	Sign      string `json:"sign"`
}

func decryptApiResponse(body EncryptedResponse, maxSkewSec int64) (map[string]any, error) {
	now := time.Now().Unix()
	if int64(math.Abs(float64(now-body.Timestamp))) > maxSkewSec {
		return nil, errors.New("响应时间戳无效或已过期")
	}

	signContent := fmt.Sprintf("%d.%s", body.Timestamp, body.Data)
	block, _ := pem.Decode([]byte(rsaPublicKeyPEM))
	pub, err := x509.ParsePKIXPublicKey(block.Bytes)
	if err != nil {
		return nil, err
	}
	rsaPub := pub.(*rsa.PublicKey)

	sig, _ := base64.StdEncoding.DecodeString(body.Sign)
	hash := sha256.Sum256([]byte(signContent))
	if rsa.VerifyPKCS1v15(rsaPub, crypto.SHA256, hash[:], sig) != nil {
		return nil, errors.New("RSA 签名校验失败")
	}

	raw, _ := base64.StdEncoding.DecodeString(body.Data)
	iv, tag, ciphertext := raw[:12], raw[12:28], raw[28:]

	aesKey, _ := hex.DecodeString(aesSecretKeyHex)
	blockAES, _ := aes.NewCipher(aesKey)
	gcm, _ := cipher.NewGCM(blockAES)
	plaintext, err := gcm.Open(nil, iv, append(ciphertext, tag...), nil)
	if err != nil {
		return nil, errors.New("AES 解密失败")
	}

	var payload map[string]any
	json.Unmarshal(plaintext, &payload)
	if int64(payload["timestamp"].(float64)) != body.Timestamp {
		return nil, errors.New("内外层 timestamp 不一致")
	}
	return payload, nil
}
```

---

## 10. Java 完整示例

```java
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

public class XxgkamiDecrypt {
    private static final String AES_HEX =
        "ecd63a84fba26da8d4de9c29bf654eff2aa3806104aeea458e11fce84ba49a07";
    private static final String RSA_PEM = """
        -----BEGIN PUBLIC KEY-----
        MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEAq3/In2LrHyxmq0Vxx486
        5kjGRDZmXK1Mr63eGQeGAlLAtH3VUkM9JhzQCauleluMEJqb2KycExg51MU4EADQ
        i6I7N4QzCP8DujdZhMd0V3W8sx7hRwL6im6BVuwySuAxBBYN7kCkCzHXoYSmw6EE
        oJ4IBK6Hx/W7JWFdw8CwgUeD3YS+uhHLEtBy9oHZ1kyyU+1svDFfalycPZT0ijXQ
        h9T0sPKEoHjlDgYf6XdMb7B7wWt/CNSEv17MB3zO51T5QJPvjsdOiLHWm18k4i84
        Yh72Y3hTnkYSjCAjnFQNPIbpgNUV4lR8gXpnc8AAc0Ms0cULBbN8jdUYbTXF6N3A
        JwIDAQAB
        -----END PUBLIC KEY-----
        """;

    public static String decrypt(long timestamp, String data, String sign) throws Exception {
        long now = System.currentTimeMillis() / 1000;
        if (Math.abs(now - timestamp) > 300) {
            throw new RuntimeException("响应时间戳无效或已过期");
        }

        String signContent = timestamp + "." + data;
        Signature verifier = Signature.getInstance("SHA256withRSA");
        verifier.initVerify(loadPublicKey());
        verifier.update(signContent.getBytes(StandardCharsets.UTF_8));
        if (!verifier.verify(Base64.getDecoder().decode(sign))) {
            throw new RuntimeException("RSA 签名校验失败");
        }

        byte[] raw = Base64.getDecoder().decode(data);
        byte[] iv = copy(raw, 0, 12);
        byte[] tag = copy(raw, 12, 16);
        byte[] ciphertext = copy(raw, 28, raw.length - 28);

        byte[] aesKey = hexToBytes(AES_HEX);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(aesKey, "AES"),
            new GCMParameterSpec(128, iv));
        byte[] combined = new byte[ciphertext.length + tag.length];
        System.arraycopy(ciphertext, 0, combined, 0, ciphertext.length);
        System.arraycopy(tag, 0, combined, ciphertext.length, tag.length);
        return new String(cipher.doFinal(combined), StandardCharsets.UTF_8);
    }

    private static PublicKey loadPublicKey() throws Exception {
        String b64 = RSA_PEM.replaceAll("-----.*-----", "").replaceAll("\\s", "");
        byte[] der = Base64.getDecoder().decode(b64);
        return KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(der));
    }

    private static byte[] copy(byte[] src, int off, int len) {
        byte[] out = new byte[len];
        System.arraycopy(src, off, out, 0, len);
        return out;
    }

    private static byte[] hexToBytes(String hex) {
        byte[] out = new byte[hex.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }
}
```

---

## 11. 项目内置解密模块（与线上一致）

后端源码 `backend/src/crypto/response.js` 中的 `decryptApiResponse` 与本文档算法完全一致，本地测试可直接使用：

```bash
cd backend

# 需配置 backend/.env 的 AES_SECRET_KEY 与 keys/public.pem
node src/scripts/test-open-check.js https://xxg-backend.xxgkami.com 192.168.10.1 你的授权码
node src/scripts/test-verify-request.js
node src/scripts/test-crypto.js
```

---

## 12. 快速复制区

```
AES_SECRET_KEY_HEX=ecd63a84fba26da8d4de9c29bf654eff2aa3806104aeea458e11fce84ba49a07
RSA_FINGERPRINT=db959ecc141c77ed68c07e3216c72843e1086dddb98de05c4d3d582a93baa186
API_BASE=https://xxg-backend.xxgkami.com
TIMESTAMP_SKEW_SECONDS=300
SIGN_ALGORITHM=RSA-SHA256
ENCRYPT_ALGORITHM=AES-256-GCM
SIGN_CONTENT={timestamp}.{data}
```

---

## 13. 修订记录

| 版本 | 日期 | 说明 |
|------|------|------|
| v1.0 | 2026-07-27 | 初始版本，含生产 AES/RSA 密钥及 Node/Python/PHP/Go/Java 示例 |
