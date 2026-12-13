
package com.vamshi.pragent.indexing;
import com.vamshi.pragent.domain.*; import com.vamshi.pragent.github.GitHubClient; import com.vamshi.pragent.repo.*;
import org.springframework.stereotype.Service; import org.springframework.transaction.annotation.Transactional;
import java.nio.charset.StandardCharsets; import java.security.MessageDigest; import java.util.*; import java.util.stream.*;
/** Repo learning, two modes (honest labelling everywhere):
 *  1) EMBEDDINGS mode (pragent.embedding.enabled=true + pgvector column added):
 *     chunks are stored for vector retrieval via EmbeddingService.
 *  2) SAMPLING fallback (default, works today with zero extra infra):
 *     PatternRetriever keyword-searches stored chunks sampled from the repo.
 *  Chunking here is shared by both modes. */
@Service public class RepoIndexer {
  private final RepoChunkRepository chunks; private final GitHubClient gh;
  public RepoIndexer(RepoChunkRepository c, GitHubClient g){ chunks=c; gh=g; }
  public static List<String> chunk(String content, int size){
    List<String> out=new ArrayList<>(); if(content==null) return out;
    for(int i=0;i<content.length();i+=size) out.add(content.substring(i,Math.min(content.length(),i+size))); return out; }
  static String sha(String s) throws Exception { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8))); }
  @Transactional public int indexRepository(long inst, RepositoryRecord repo, String ref) throws Exception {
    var files=gh.listRepoFiles(inst, repo.fullName, ref);
    List<String> candidates=files.stream().map(f->(String)f.get("path"))
      .filter(p->p!=null && (p.endsWith(".java")||p.endsWith(".ts")||p.endsWith(".tsx")||p.endsWith(".py")))
      .filter(p->!p.contains("test")&&!p.contains("node_modules")).limit(40).toList();
    chunks.deleteByRepository(repo); int n=0;
    for(String path: candidates){ String content=gh.fetchFileContent(inst, repo.fullName, path, ref); if(content==null) continue;
      var parts=chunk(content,1500);
      for(int i=0;i<parts.size();i++){ var c=new RepoChunk(); c.repository=repo; c.filePath=path; c.chunkIndex=i; c.content=parts.get(i); c.contentHash=sha(parts.get(i)); chunks.save(c); n++; } }
    return n; }
}
