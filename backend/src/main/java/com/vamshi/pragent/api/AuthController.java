package com.vamshi.pragent.api;
import com.vamshi.pragent.config.AppProperties; import com.vamshi.pragent.domain.AppUser; import com.vamshi.pragent.repo.*;
import org.springframework.http.*; import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*; import org.springframework.web.client.RestClient;
import java.net.URI; import java.net.URLEncoder; import java.nio.charset.StandardCharsets;
import java.time.Instant; import java.util.*;
/** GitHub OAuth sign-in: identity/profile only. The read API stays public
 *  (see DashboardController); a successful sign-in issues a random session
 *  token stored on the user row and handed back via the #auth= fragment. */
@RestController @CrossOrigin(origins="*")
public class AuthController {
  private final AppProperties props; private final AppUserRepository users;
  public AuthController(AppProperties props, AppUserRepository users){ this.props=props; this.users=users; }
  private static String enc(String s){ return URLEncoder.encode(s, StandardCharsets.UTF_8); }
  @GetMapping("/auth/github") public ResponseEntity<?> github(){
    var o=props.oauth();
    if(o==null||!o.configured()) return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
      .contentType(MediaType.APPLICATION_JSON).body(Map.of("error","oauth not configured"));
    String url="https://github.com/login/oauth/authorize?client_id="+enc(o.clientId())
      +"&scope=read:user&redirect_uri="+enc(o.apiBase()+"/auth/callback");
    return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(url)).build(); }
  @GetMapping("/auth/callback") @Transactional public ResponseEntity<Void> callback(@RequestParam String code){
    var o=props.oauth(); String front=o.frontendUrl();
    try{
      Map<?,?> tok=RestClient.create().post().uri("https://github.com/login/oauth/access_token")
        .header("Accept","application/json")
        .body(Map.of("client_id",o.clientId(),"client_secret",o.clientSecret(),"code",code))
        .retrieve().body(Map.class);
      String access=tok==null? null: (String)tok.get("access_token");
      if(access==null) throw new IllegalStateException("no access_token in GitHub response");
      Map<?,?> me=RestClient.create().get().uri("https://api.github.com/user")
        .header("Authorization","Bearer "+access).header("Accept","application/vnd.github+json")
        .retrieve().body(Map.class);
      Long gid=((Number)me.get("id")).longValue();
      AppUser u=users.findByGithubId(gid).orElseGet(AppUser::new);
      u.githubId=gid; u.login=(String)me.get("login"); u.name=(String)me.get("name"); u.avatarUrl=(String)me.get("avatar_url");
      u.sessionToken=UUID.randomUUID().toString(); u.lastLoginAt=Instant.now();
      users.save(u);
      return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(front+"/#auth="+u.sessionToken)).build();
    }catch(Exception e){ return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(front+"/#auth-error")).build(); } }
  private Optional<AppUser> byToken(String auth){
    if(auth==null||!auth.startsWith("Bearer ")) return Optional.empty();
    return users.findBySessionToken(auth.substring(7)); }
  @GetMapping("/api/me") public ResponseEntity<?> me(@RequestHeader(value="Authorization",required=false) String auth){
    return byToken(auth).<ResponseEntity<?>>map(u->ResponseEntity.ok(Map.of("login",u.login,
      "name",u.name==null?"":u.name,"avatarUrl",u.avatarUrl==null?"":u.avatarUrl)))
      .orElseGet(()->ResponseEntity.status(HttpStatus.UNAUTHORIZED).build()); }
  @PostMapping("/api/auth/logout") @Transactional public ResponseEntity<?> logout(@RequestHeader(value="Authorization",required=false) String auth){
    byToken(auth).ifPresent(u->{ u.sessionToken=null; users.save(u); });
    return ResponseEntity.ok(Map.of()); }
}
