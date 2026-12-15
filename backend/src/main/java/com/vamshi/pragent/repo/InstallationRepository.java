package com.vamshi.pragent.repo;
import com.vamshi.pragent.domain.Installation; import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List; import java.util.Optional;
public interface InstallationRepository extends JpaRepository<Installation,Long>{
  Optional<Installation> findByGithubInstallationId(Long id);
  /** Installations owned by one GitHub account login (case-insensitive:
   *  GitHub logins are case-insensitive). This is the dashboard scoping key. */
  List<Installation> findByAccountLoginIgnoreCase(String accountLogin); }
