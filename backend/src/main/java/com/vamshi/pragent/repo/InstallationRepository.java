package com.vamshi.pragent.repo;
import com.vamshi.pragent.domain.Installation; import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
public interface InstallationRepository extends JpaRepository<Installation,Long>{ Optional<Installation> findByGithubInstallationId(Long id); }
