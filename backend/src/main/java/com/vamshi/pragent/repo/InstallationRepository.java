package com.vamshi.pragent.repo;

import com.vamshi.pragent.domain.Installation;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.*;

public interface InstallationRepository extends JpaRepository<Installation, Long> {
  Optional<Installation> findByGithubInstallationId(Long id);

  /** What a person sees: their own account, and organizations where they installed the app. */
  @Query("""
      select i from Installation i where i.removedAt is null
        and (lower(i.accountLogin) = lower(:login) or lower(i.installedBy) = lower(:login)) order by i.id""")
  List<Installation> visibleTo(@Param("login") String login);

  List<Installation> findByAccountLoginIgnoreCaseAndRemovedAtIsNull(String accountLogin);

  List<Installation> findByRemovedAtBefore(Instant before);
}
