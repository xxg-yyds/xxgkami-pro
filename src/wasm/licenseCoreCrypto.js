/**
 * 授权响应解密（Web Crypto 实现）
 * 生产环境请运行 npm run build:license-wasm 生成 Wasm 模块替代本文件逻辑
 */
const AES_SECRET_KEY_HEX = 'ecd63a84fba26da8d4de9c29bf654eff2aa3806104aeea458e11fce84ba49a07'
const RSA_PUBLIC_KEY_PEM = `-----BEGIN PUBLIC KEY-----
MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEAq3/In2LrHyxmq0Vxx486
5kjGRDZmXK1Mr63eGQeGAlLAtH3VUkM9JhzQCauleluMEJqb2KycExg51MU4EADQ
i6I7N4QzCP8DujdZhMd0V3W8sx7hRwL6im6BVuwySuAxBBYN7kCkCzHXoYSmw6EE
oJ4IBK6Hx/W7JWFdw8CwgUeD3YS+uhHLEtBy9oHZ1kyyU+1svDFfalycPZT0ijXQ
h9T0sPKEoHjlDgYf6XdMb7B7wWt/CNSEv17MB3zO51T5QJPvjsdOiLHWm18k4i84
Yh72Y3hTnkYSjCAjnFQNPIbpgNUV4lR8gXpnc8AAc0Ms0cULBbN8jdUYbTXF6N3A
JwIDAQAB
-----END PUBLIC KEY-----`

function hexToBytes(hex) {
  const out = new Uint8Array(hex.length / 2)
  for (let i = 0; i < out.length; i++) {
    out[i] = parseInt(hex.slice(i * 2, i * 2 + 2), 16)
  }
  return out
}

function pemToArrayBuffer(pem) {
  const b64 = pem.replace(/-----[^-]+-----/g, '').replace(/\s/g, '')
  const binary = atob(b64)
  const bytes = new Uint8Array(binary.length)
  for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i)
  return bytes.buffer
}

function base64ToBytes(b64) {
  const binary = atob(b64)
  const bytes = new Uint8Array(binary.length)
  for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i)
  return bytes
}

let rsaPublicKeyPromise = null

async function getRsaPublicKey() {
  if (!rsaPublicKeyPromise) {
    rsaPublicKeyPromise = crypto.subtle.importKey(
      'spki',
      pemToArrayBuffer(RSA_PUBLIC_KEY_PEM),
      { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' },
      false,
      ['verify']
    )
  }
  return rsaPublicKeyPromise
}

export function normalizeLicenseCode(code) {
  return String(code || '')
    .trim()
    .toUpperCase()
    .replace(/[^A-Z0-9-]/g, '')
}

export async function decryptApiResponse(body, maxSkewSec = 300) {
  const timestamp = Number(body.timestamp)
  const dataB64 = String(body.data || '')
  const signB64 = String(body.sign || '')
  const now = Math.floor(Date.now() / 1000)
  if (Math.abs(now - timestamp) > maxSkewSec) {
    throw new Error('响应时间戳无效或已过期')
  }

  const signContent = new TextEncoder().encode(`${timestamp}.${dataB64}`)
  const signature = base64ToBytes(signB64)
  const publicKey = await getRsaPublicKey()
  const validSign = await crypto.subtle.verify(
    'RSASSA-PKCS1-v1_5',
    publicKey,
    signature,
    signContent
  )
  if (!validSign) throw new Error('RSA 签名校验失败')

  const raw = base64ToBytes(dataB64)
  if (raw.length < 28) throw new Error('data 载荷过短')
  const iv = raw.slice(0, 12)
  const authTag = raw.slice(12, 28)
  const ciphertext = raw.slice(28)
  const sealed = new Uint8Array(ciphertext.length + authTag.length)
  sealed.set(ciphertext, 0)
  sealed.set(authTag, ciphertext.length)

  const aesKey = await crypto.subtle.importKey(
    'raw',
    hexToBytes(AES_SECRET_KEY_HEX),
    'AES-GCM',
    false,
    ['decrypt']
  )
  const plaintext = await crypto.subtle.decrypt(
    { name: 'AES-GCM', iv, tagLength: 128 },
    aesKey,
    sealed
  )
  const payload = JSON.parse(new TextDecoder().decode(plaintext))
  if (Number(payload.timestamp) !== Number(timestamp)) {
    throw new Error(`内外层 timestamp 不一致 (outer=${timestamp}, inner=${payload.timestamp})`)
  }
  return payload
}
