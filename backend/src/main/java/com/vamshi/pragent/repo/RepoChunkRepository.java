package com.vamshi.pragent.repo;
import com.vamshi.pragent.domain.*; import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface RepoChunkRepository extends JpaRepository<RepoChunk,Long>{
  List<RepoChunk> findByRepository(RepositoryRecord r); void deleteByRepository(RepositoryRecord r);
  List<RepoChunk> findByRepositoryAndContentContainingIgnoreCase(RepositoryRecord r,String q);
  List<RepoChunk> findByRepositoryAndContentContainingIgnoreCase(RepositoryRecord r,String q,Pageable p);
  boolean existsByRepository(RepositoryRecord r); }
