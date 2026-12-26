package com.vamshi.pragent.indexing;

import com.vamshi.pragent.domain.RepoChunk;
import com.vamshi.pragent.domain.RepositoryRecord;
import com.vamshi.pragent.github.GitHubClient;
import com.vamshi.pragent.repo.RepoChunkRepository;
import com.vamshi.pragent.repo.RepositoryRecordRepository;
import com.vamshi.pragent.rules.PrAgentConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Keeps the start of up to 40 source files, so that reviews can compare new code with old code.
 * It does this only when a repository asks for it with learn_from_repo, once a week, after a
 * review. Turning the setting off deletes what was kept.
 */
@Service
public class RepoIndexer {
  private static final Logger log = LoggerFactory.getLogger(RepoIndexer.class);
  private static final Duration FRESH = Duration.ofDays(7);
  private static final int MAX_FILES = 40;
  static final int CHUNK = 1500;
  private static final int MAX_CHUNKS = 2;

  private final RepoChunkRepository chunks;
  private final RepositoryRecordRepository repositories;
  private final GitHubClient gh;
  private final TransactionTemplate transaction;

  public RepoIndexer(RepoChunkRepository chunks, RepositoryRecordRepository repositories, GitHubClient gh,
                     TransactionTemplate transaction) {
    this.chunks = chunks;
    this.repositories = repositories;
    this.gh = gh;
    this.transaction = transaction;
  }

  public void refresh(Long repositoryId) {
    var repo = repositories.findById(repositoryId).orElse(null);
    if (repo == null) return;
    boolean wanted = PrAgentConfig.parse(repo.configText).learnFromRepo();
    if (!wanted && repo.indexedAt == null) return;
    if (wanted && repo.indexedAt != null && repo.indexedAt.isAfter(Instant.now().minus(FRESH))) return;
    try {
      var fresh = wanted ? read(repo) : List.<RepoChunk>of();
      transaction.executeWithoutResult(status -> {
        chunks.deleteByRepository(repo);
        chunks.saveAll(fresh);
        repositories.rememberIndexed(repo.id, wanted ? Instant.now() : null);
      });
      log.info("repository_indexed id={} chunks={}", repo.id, fresh.size());
    } catch (Exception ex) {
      log.warn("index_failed id={} exception={}", repo.id, ex.getClass().getSimpleName());
    }
  }

  private List<RepoChunk> read(RepositoryRecord repo) throws Exception {
    long installation = repo.installation.githubInstallationId;
    var paths = gh.listFiles(installation, repo.fullName, repo.defaultBranch).stream()
        .filter(path -> path.matches(".*\\.(java|kt|tsx?|jsx?|py|go)"))
        .filter(path -> !path.matches("(?i).*(test|spec|node_modules|generated).*")).limit(MAX_FILES).toList();
    var out = new ArrayList<RepoChunk>();
    for (String path : paths) {
      String content = gh.fetchFileContent(installation, repo.fullName, path, repo.defaultBranch);
      if (content == null) continue;
      var parts = chunk(content, CHUNK);
      for (int i = 0; i < Math.min(MAX_CHUNKS, parts.size()); i++) {
        var chunk = new RepoChunk();
        chunk.repository = repo;
        chunk.filePath = path;
        chunk.chunkIndex = i;
        chunk.content = parts.get(i);
        chunk.contentHash = HexFormat.of().formatHex(
            MessageDigest.getInstance("SHA-256").digest(parts.get(i).getBytes(StandardCharsets.UTF_8)));
        out.add(chunk);
      }
    }
    return out;
  }

  public static List<String> chunk(String content, int size) {
    var out = new ArrayList<String>();
    for (int i = 0; i < content.length(); i += size) out.add(content.substring(i, Math.min(content.length(), i + size)));
    return out;
  }
}
