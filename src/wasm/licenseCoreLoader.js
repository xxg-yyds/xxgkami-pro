let wasmModule = null
let wasmInitPromise = null
let webCryptoFallbackPromise = null

async function loadWebCryptoFallback() {
  if (!webCryptoFallbackPromise) {
    webCryptoFallbackPromise = import('./licenseCoreCrypto.js')
  }
  return webCryptoFallbackPromise
}

async function loadWasmModule() {
  if (wasmModule) return wasmModule
  if (!wasmInitPromise) {
    wasmInitPromise = (async () => {
      try {
        const pkg = await import('./pkg/license_core.js')
        await pkg.default()
        wasmModule = pkg
        return wasmModule
      } catch (error) {
        console.warn('[license] Wasm 模块不可用，使用 Web Crypto 回退:', error?.message || error)
        wasmModule = null
        return null
      }
    })()
  }
  return wasmInitPromise
}

async function decryptWithWasm(wasm, body, maxSkewSec) {
  const json = wasm.decrypt_api_response_with_skew(
    BigInt(Math.trunc(Number(body.timestamp))),
    String(body.data || ''),
    String(body.sign || ''),
    BigInt(Math.trunc(Number(maxSkewSec)))
  )
  return JSON.parse(json)
}

export async function getLicenseCrypto() {
  const wasm = await loadWasmModule()
  const fallback = await loadWebCryptoFallback()

  if (wasm) {
    return {
      kind: 'wasm',
      normalizeLicenseCode(code) {
        return wasm.normalize_license_code(String(code || ''))
      },
      async decryptApiResponse(body, maxSkewSec = 300) {
        try {
          return await decryptWithWasm(wasm, body, maxSkewSec)
        } catch (error) {
          console.warn('[license] Wasm 解密失败，尝试 Web Crypto 回退:', error?.message || error)
          return fallback.decryptApiResponse(body, maxSkewSec)
        }
      }
    }
  }

  return {
    kind: 'webcrypto',
    normalizeLicenseCode: fallback.normalizeLicenseCode,
    decryptApiResponse: fallback.decryptApiResponse
  }
}
