
package com.vamshi.pragent.github;
import com.vamshi.pragent.config.AppProperties; import io.jsonwebtoken.Jwts;
import org.springframework.stereotype.Component; import org.springframework.web.client.RestClient;
import java.security.*; import java.security.spec.PKCS8EncodedKeySpec; import java.time.*; import java.util.*;
/** GitHub App auth: signs a short-lived RS256 JWT with the App private key,
 *  then exchanges it for a per-installation access token (1h). Tokens are
 *  cached until shortly before expiry. See docs/GITHUB-APP-SETUP.md. */
@Component public class GitHubAppAuth {
  private final AppProperties props; private final RestClient http;
  private record Cached(long installationId, String token, Instant expiresAt){}
  private volatile Cached cache;
  public GitHubAppAuth(AppProperties props){ this.props=props; this.http=RestClient.create(); }
  public PrivateKey loadPrivateKey() throws Exception {
    String pem=props.github().privateKeyPem().replace("\\n","\n")
      .replace("-----BEGIN PRIVATE KEY-----","").replace("-----END PRIVATE KEY-----","")
      .replace("-----BEGIN RSA PRIVATE KEY-----","").replace("-----END RSA PRIVATE KEY-----","").replaceAll("\\s","");
    byte[] der=Base64.getDecoder().decode(pem);
    return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der)); }
  public String appJwt() throws Exception {
    Instant now=Instant.now();
    return Jwts.builder().issuer(props.github().appId())
      .issuedAt(Date.from(now.minusSeconds(60))).expiration(Date.from(now.plusSeconds(540)))
      .signWith(loadPrivateKey(), Jwts.SIG.RS256).compact(); }
  @SuppressWarnings("unchecked")
  public synchronized String installationToken(long installationId) throws Exception {
    if(cache!=null && cache.installationId()==installationId && cache.expiresAt().isAfter(Instant.now().plusSeconds(120))) return cache.token();
    Map<String,Object> res=http.post().uri(props.github().apiBase()+"/app/installations/"+installationId+"/access_tokens")
      .header("Authorization","Bearer "+appJwt()).header("Accept","application/vnd.github+json").retrieve().body(Map.class);
    String token=(String)res.get("token");
    Instant exp=Instant.parse((String)res.get("expires_at"));
    cache=new Cached(installationId, token, exp); return token; }
}
