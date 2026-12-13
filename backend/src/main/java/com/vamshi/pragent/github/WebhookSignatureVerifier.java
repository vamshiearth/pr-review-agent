
package com.vamshi.pragent.github;
import org.springframework.stereotype.Component;
import javax.crypto.Mac; import javax.crypto.spec.SecretKeySpec; import java.nio.charset.StandardCharsets; import java.security.MessageDigest; import java.util.HexFormat;
/** Verifies GitHub's X-Hub-Signature-256 (HMAC-SHA256 of the raw body). */
@Component public class WebhookSignatureVerifier {
  public boolean verify(String secret, byte[] rawBody, String signatureHeader){
    if(secret==null||secret.isBlank()||signatureHeader==null||!signatureHeader.startsWith("sha256=")) return false;
    try{ var mac=Mac.getInstance("HmacSHA256"); mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8),"HmacSHA256"));
      String expected="sha256="+HexFormat.of().formatHex(mac.doFinal(rawBody));
      return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), signatureHeader.getBytes(StandardCharsets.UTF_8));
    }catch(Exception e){ return false; } }
}
