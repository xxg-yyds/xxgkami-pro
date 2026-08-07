package org.xxg.backend.backend.util;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.Map;

/**
 * 小小怪授权开放 API 响应解密（AES-256-GCM + RSA-SHA256）
 * 算法与 docs/DECRYPTION.md 一致
 */
public final class XxgkamiLicenseCrypto {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private XxgkamiLicenseCrypto() {
    }

    public static JsonNode decryptApiResponse(Map<String, Object> body, String aesHex, String rsaPem, int maxSkewSec)
            throws Exception {
        long timestamp = Long.parseLong(String.valueOf(body.get("timestamp")));
        String data = String.valueOf(body.get("data"));
        String sign = String.valueOf(body.get("sign"));

        long now = System.currentTimeMillis() / 1000;
        if (Math.abs(now - timestamp) > maxSkewSec) {
            throw new IllegalStateException("响应时间戳无效或已过期");
        }

        String signContent = timestamp + "." + data;
        Signature verifier = Signature.getInstance("SHA256withRSA");
        verifier.initVerify(loadPublicKey(rsaPem));
        verifier.update(signContent.getBytes(StandardCharsets.UTF_8));
        if (!verifier.verify(Base64.getDecoder().decode(sign))) {
            throw new IllegalStateException("RSA 签名校验失败");
        }

        byte[] raw = Base64.getDecoder().decode(data);
        if (raw.length < 28) {
            throw new IllegalStateException("data 载荷过短");
        }
        byte[] iv = copy(raw, 0, 12);
        byte[] tag = copy(raw, 12, 16);
        byte[] ciphertext = copy(raw, 28, raw.length - 28);

        byte[] aesKey = hexToBytes(aesHex);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(aesKey, "AES"), new GCMParameterSpec(128, iv));
        byte[] combined = new byte[ciphertext.length + tag.length];
        System.arraycopy(ciphertext, 0, combined, 0, ciphertext.length);
        System.arraycopy(tag, 0, combined, ciphertext.length, tag.length);
        String plaintext = new String(cipher.doFinal(combined), StandardCharsets.UTF_8);

        JsonNode payload = MAPPER.readTree(plaintext);
        long innerTs = readTimestamp(payload.get("timestamp"));
        if (innerTs != timestamp) {
            throw new IllegalStateException("内外层 timestamp 不一致 (outer=" + timestamp + ", inner=" + innerTs + ")");
        }
        return payload;
    }

    private static long readTimestamp(JsonNode node) {
        if (node == null || node.isNull()) {
            throw new IllegalStateException("missing inner timestamp");
        }
        if (node.isIntegralNumber()) {
            return node.asLong();
        }
        if (node.isFloatingPointNumber()) {
            return (long) node.asDouble();
        }
        if (node.isTextual()) {
            return Long.parseLong(node.asText().trim());
        }
        throw new IllegalStateException("invalid inner timestamp");
    }

    private static PublicKey loadPublicKey(String pem) throws Exception {
        String b64 = pem.replaceAll("-----.*-----", "").replaceAll("\\s", "");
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
