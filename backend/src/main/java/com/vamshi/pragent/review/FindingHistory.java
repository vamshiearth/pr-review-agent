package com.vamshi.pragent.review;

import com.vamshi.pragent.diff.DiffParser.FileDiff;
import com.vamshi.pragent.domain.Enums.Category;
import com.vamshi.pragent.domain.Enums.ScoringMode;
import com.vamshi.pragent.domain.Finding;
import com.vamshi.pragent.domain.ReviewTrace.Fixed;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Compares a review with the one before it on the same pull request: what is new, what was already
 * said and is still there, and what the author has fixed. So nobody reads the same remark twice.
 */
final class FindingHistory {
  record Result(List<Finding> findings, List<Fixed> fixed) {}

  private FindingHistory() {}

  static Result compare(List<Finding> before, List<Finding> now, List<FileDiff> files, Set<String> readByAi) {
    var lines = files.stream().collect(Collectors.toMap(FileDiff::path, FindingHistory::texts, (a, b) -> b));
    for (var finding : now) finding.fingerprint = fingerprint(finding, lines);

    var known = before.stream().map(finding -> finding.fingerprint).filter(Objects::nonNull).collect(Collectors.toSet());
    now.forEach(finding -> finding.carried = known.contains(finding.fingerprint));
    var current = now.stream().map(finding -> finding.fingerprint).collect(Collectors.toSet());

    var findings = new ArrayList<>(now);
    var fixed = new ArrayList<Fixed>();
    for (var old : before) {
      if (old.fingerprint == null || current.contains(old.fingerprint) || old.line == null) continue;
      Integer line = stillThere(old, lines.getOrDefault(old.filePath, Map.of()));
      if (line == null) {
        fixed.add(new Fixed(old.filePath, old.line, old.severity, old.category, old.message));
      } else if (old.engine == ScoringMode.LLM && !readByAi.contains(old.filePath)) {
        // The AI found it, the line is unchanged, and this time the AI could not look. It still counts.
        findings.add(copy(old, line));
      }
    }
    return new Result(findings, fixed);
  }

  private static Integer stillThere(Finding old, Map<Integer, String> lines) {
    return lines.entrySet().stream()
        .filter(line -> hash(old.filePath, old.category, line.getValue()).equals(old.fingerprint))
        .map(Map.Entry::getKey).min(Comparator.comparingInt(line -> Math.abs(line - old.line))).orElse(null);
  }

  private static String fingerprint(Finding finding, Map<String, Map<Integer, String>> lines) {
    String text = finding.line == null ? null : lines.getOrDefault(finding.filePath, Map.of()).get(finding.line);
    return hash(finding.filePath, finding.category, text != null ? text : "about:" + finding.line);
  }

  private static Map<Integer, String> texts(FileDiff file) {
    var out = new HashMap<Integer, String>();
    file.addedLines().forEach(line -> out.put(line.newLine(), line.content()));
    return out;
  }

  /** Indents and line numbers may change. The words have to stay the same. */
  private static String hash(String path, Category category, String text) {
    try {
      var digest = MessageDigest.getInstance("SHA-256");
      String key = path + '\n' + category + '\n' + text.strip().replaceAll("\\s+", " ");
      return HexFormat.of().formatHex(digest.digest(key.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException(ex);
    }
  }

  private static Finding copy(Finding old, Integer line) {
    var finding = new Finding();
    finding.reviewJob = null;
    finding.filePath = old.filePath;
    finding.line = line;
    finding.severity = old.severity;
    finding.category = old.category;
    finding.message = old.message;
    finding.suggestedFix = old.suggestedFix;
    finding.patternReference = old.patternReference;
    finding.engine = old.engine;
    finding.fingerprint = old.fingerprint;
    finding.carried = true;
    return finding;
  }
}
