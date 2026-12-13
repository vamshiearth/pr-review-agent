package com.vamshi.pragent.repo;
import com.vamshi.pragent.domain.AppUser; import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
public interface AppUserRepository extends JpaRepository<AppUser,Long>{
  Optional<AppUser> findByGithubId(Long id); Optional<AppUser> findBySessionToken(String t); }
