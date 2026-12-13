
package com.vamshi.pragent;
import com.vamshi.pragent.github.WebhookSignatureVerifier; import org.junit.jupiter.api.Test;
import javax.crypto.Mac; import javax.crypto.spec.SecretKeySpec; import java.nio.charset.StandardCharsets; import java.util.HexFormat;
import static org.junit.jupiter.api.Assertions.*;
class WebhookSignatureVerifierTest {
  String sign(String secret, byte[] body) throws Exception { var m=Mac.getInstance("HmacSHA256");
    m.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8),"HmacSHA256"));
    return "sha256="+HexFormat.of().formatHex(m.doFinal(body)); }
  @Test void acceptsValidSignature() throws Exception { var v=new WebhookSignatureVerifier(); byte[] b="{}".getBytes();
    assertTrue(v.verify("s3cret", b, sign("s3cret", b))); }
  @Test void rejectsTamperedBodyAndMissingHeader() throws Exception { var v=new WebhookSignatureVerifier(); byte[] b="{}".getBytes();
    assertFalse(v.verify("s3cret", "{tampered}".getBytes(), sign("s3cret", b)));
    assertFalse(v.verify("s3cret", b, null)); assertFalse(v.verify("", b, sign("x", b))); }
}
