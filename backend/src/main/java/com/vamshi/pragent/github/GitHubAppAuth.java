package com.vamshi.pragent.github;
import com.vamshi.pragent.config.AppProperties;
import io.jsonwebtoken.Jwts;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import java.security.*;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
/** GitHub App auth: signs a short-lived RS256 JWT with the App private key,
 *  then exchanges it for a per-installation access token (1h). Tokens are
 *  cached per installation until shortly before expiry. See docs/GITHUB-APP-SETUP.md. */
@Component
public class GitHubAppAuth {
  private final AppProperties props;
  private final RestClient http;
  private record Cached(String token, Instant expiresAt) {
    boolean usable(){ return expiresAt.isAfter(Instant.now().plusSeconds(120)); } }
  private final Map<Long,Cached> cache=new ConcurrentHashMap<>();
  private final Map<Long,Object> locks=new ConcurrentHashMap<>();
  public GitHubAppAuth(AppProperties props) { this.props=props; this.http=RestClient.builder().requestFactory(GitHubClient.FACTORY).build(); }
  public PrivateKey loadPrivateKey() throws Exception {
    String pem=props.github().privateKeyPem().replace("\\n","\n")
      .replace("-----BEGIN PRIVATE KEY-----","").replace("-----END PRIVATE KEY-----","")
      .replace("-----BEGIN RSA PRIVATE KEY-----","").replace("-----END RSA PRIVATE KEY-----","").replaceAll("\\s","");
    byte[] der=Base64.getDecoder().decode(pem);
    try{ return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der)); }
    catch(java.security.spec.InvalidKeySpecException e){
      // GitHub issues PKCS#1 keys ("BEGIN RSA PRIVATE KEY"); PKCS8EncodedKeySpec
      // only accepts PKCS#8, so wrap the PKCS#1 DER in a PKCS#8 PrivateKeyInfo envelope.
      return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(wrapPkcs1(der))); } }
  static byte[] wrapPkcs1(byte[] pkcs1){
    byte[] algId={(byte)0x30,(byte)0x0d,(byte)0x06,(byte)0x09,(byte)0x2a,(byte)0x86,(byte)0x48,(byte)0x86,(byte)0xf7,(byte)0x0d,(byte)0x01,(byte)0x01,(byte)0x01,(byte)0x05,(byte)0x00};
    byte[] version={(byte)0x02,(byte)0x01,(byte)0x00};
    byte[] octet=concat(new byte[]{(byte)0x04}, derLen(pkcs1.length), pkcs1);
    byte[] body=concat(version, algId, octet);
    return concat(new byte[]{(byte)0x30}, derLen(body.length), body); }
  static byte[] derLen(int n){
    if(n<128) return new byte[]{(byte)n};
    if(n<256) return new byte[]{(byte)0x81,(byte)n};
    return new byte[]{(byte)0x82,(byte)(n>>8),(byte)n}; }
  static byte[] concat(byte[]... parts){
    int total=0; for(var p:parts) total+=p.length;
    byte[] out=new byte[total]; int o=0;
    for(var p:parts){ System.arraycopy(p,0,out,o,p.length); o+=p.length; }
    return out; }
  public String appJwt() throws Exception {
    Instant now=Instant.now();
    return Jwts.builder().issuer(props.github().appId())
      .issuedAt(Date.from(now.minusSeconds(60))).expiration(Date.from(now.plusSeconds(540)))
      .signWith(loadPrivateKey(), Jwts.SIG.RS256).compact(); }
  @SuppressWarnings("unchecked")
  public String installationToken(long installationId) throws Exception {
    Cached hit=cache.get(installationId);
    if(hit!=null && hit.usable()) return hit.token();
    // Lock per installation: one slow token request must not hold up other accounts.
    synchronized(locks.computeIfAbsent(installationId, id->new Object())){
      hit=cache.get(installationId);
      if(hit!=null && hit.usable()) return hit.token();
      Map<String,Object> res=http.post().uri(props.github().apiBase()+"/app/installations/"+installationId+"/access_tokens")
        .header("Authorization","Bearer "+appJwt()).header("Accept","application/vnd.github+json").retrieve().body(Map.class);
      var fresh=new Cached((String)res.get("token"), Instant.parse((String)res.get("expires_at")));
      cache.put(installationId, fresh); return fresh.token(); } }
}
