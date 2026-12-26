package com.vamshi.pragent.api;

import com.vamshi.pragent.config.AppProperties;
import com.vamshi.pragent.domain.*;
import com.vamshi.pragent.repo.InstallationRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

/**
 * Decides what a request may see. Anyone can install the app, so this keeps their data apart:
 *
 * - someone who signed in sees their own account, and organizations where they installed the app;
 * - everyone else sees the public repositories of the owner of this site, as an example.
 */
@Component
public class DashboardScope {
  private final InstallationRepository installations;
  private final Sessions sessions;
  private final String owner;

  public DashboardScope(InstallationRepository installations, Sessions sessions, AppProperties props) {
    this.installations = installations;
    this.sessions = sessions;
    String login = props.dashboard() == null ? null : props.dashboard().ownerLogin();
    this.owner = login == null || login.isBlank() ? "vamshiearth" : login.strip();
  }

  /** @param user null for a visitor */
  public record Viewer(AppUser user, List<Installation> installations) {
    public boolean signedIn() { return user != null; }

    public List<Long> ids() { return installations.stream().map(installation -> installation.id).toList(); }

    public boolean sees(RepositoryRecord repo) {
      return repo != null && repo.installation != null && ids().contains(repo.installation.id) && (signedIn() || !repo.isPrivate);
    }
  }

  public Viewer viewer(String authorization) {
    var user = sessions.user(authorization);
    if (user.isPresent()) return new Viewer(user.get(), installations.visibleTo(user.get().login));
    // Showing the example to someone whose session has ended would look like their own data.
    if (authorization != null && !authorization.isBlank()) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Please sign in again");
    return new Viewer(null, installations.findByAccountLoginIgnoreCaseAndRemovedAtIsNull(owner));
  }

  public String owner() { return owner; }
}
