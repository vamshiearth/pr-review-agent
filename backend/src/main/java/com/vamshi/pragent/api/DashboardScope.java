package com.vamshi.pragent.api;
import com.vamshi.pragent.config.AppProperties; import com.vamshi.pragent.domain.AppUser; import com.vamshi.pragent.repo.AppUserRepository;
import org.springframework.stereotype.Component;
import java.util.Optional;
/** Decides whose installations a dashboard request may see.
 *
 *  The dashboard read API used to return every installation's data to
 *  anyone ("public for the portfolio demo"). Now that the GitHub App is
 *  public and strangers can install it, that would leak other people's
 *  repo names, PR titles and findings. Scoping rule:
 *   - a request carrying a valid GitHub OAuth session token sees ONLY the
 *     installations whose account login is that user's GitHub login;
 *   - any other request (anonymous, or an invalid/expired token) sees ONLY
 *     the app owner's own installations, so the portfolio demo keeps
 *     working without exposing anyone else.
 *  Installations are matched to users by GitHub login
 *  (Installation.accountLogin vs AppUser.login, case-insensitive), which is
 *  the owner link the data model already carries. */
@Component
public class DashboardScope {
  static final String DEFAULT_OWNER_LOGIN = "vamshiearth";
  private final AppUserRepository users; private final String ownerLogin;
  public DashboardScope(AppUserRepository users, AppProperties props){
    this.users = users;
    String configured = props.dashboard() == null ? null : props.dashboard().ownerLogin();
    this.ownerLogin = (configured == null || configured.isBlank()) ? DEFAULT_OWNER_LOGIN : configured.trim();
  }
  /** The GitHub login whose installations the caller may see. Never null:
   *  the signed-in user's own login, or the owner's login when anonymous. */
  public String visibleAccountLogin(String authorizationHeader){
    return byToken(authorizationHeader).map(u -> u.login).orElse(ownerLogin);
  }
  public String ownerLogin(){ return ownerLogin; }
  private Optional<AppUser> byToken(String auth){
    if(auth == null || !auth.startsWith("Bearer ")) return Optional.empty();
    return users.findBySessionToken(auth.substring(7));
  }
}
