package com.vamshi.pragent.indexing;

import com.vamshi.pragent.domain.RepoChunk;
import com.vamshi.pragent.domain.RepositoryRecord;
import com.vamshi.pragent.repo.RepoChunkRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Shows the AI how this repository already does things: for a changed OrderController, the start of
 * another controller. Only for repositories that turned on learn_from_repo.
 */
@Service
public class PatternRetriever {
  private static final Pattern KIND = Pattern.compile("([A-Z][a-z]+)(?:\\.\\w+)+$");
  private static final int MAX_EXAMPLES = 3;
  private static final int MAX_LENGTH = 700;
  private final RepoChunkRepository chunks;

  public PatternRetriever(RepoChunkRepository chunks) { this.chunks = chunks; }

  public String contextFor(RepositoryRecord repo, List<String> changed) {
    var kinds = new LinkedHashSet<String>();
    for (String path : changed) {
      var kind = KIND.matcher(path);
      if (kind.find()) kinds.add(path.substring(kind.start(1))); // Controller.java
    }
    var examples = new ArrayList<RepoChunk>();
    for (String kind : kinds) {
      if (examples.size() == MAX_EXAMPLES) break;
      chunks.findByRepositoryAndChunkIndexAndFilePathEndingWith(repo, 0, kind, PageRequest.of(0, MAX_EXAMPLES)).stream()
          .filter(chunk -> !changed.contains(chunk.filePath)).findFirst().ifPresent(examples::add);
    }
    var text = new StringBuilder();
    for (var example : examples)
      text.append("--- ").append(example.filePath).append('\n')
          .append(example.content, 0, Math.min(MAX_LENGTH, example.content.length())).append('\n');
    return text.toString();
  }
}
