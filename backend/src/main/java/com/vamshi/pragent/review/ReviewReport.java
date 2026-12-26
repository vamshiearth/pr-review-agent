package com.vamshi.pragent.review;

import com.vamshi.pragent.diff.DiffParser.FileDiff;
import com.vamshi.pragent.domain.Enums.Severity;
import com.vamshi.pragent.domain.Finding;
import com.vamshi.pragent.domain.ReviewTrace;

import java.util.*;
import java.util.stream.Collectors;

/** What people read on GitHub: one summary, and comments on the lines they are about. */
final class ReviewReport {
  private static final Map<Severity, String> NAMES = Map.of(Severity.BLOCKER, "Blocker", Severity.WARNING, "Warning", Severity.NIT, "Nit");
  private static final int MAX_LISTED = 40;

  private final int risk;
  private final List<Finding> findings;
  private final ReviewTrace trace;
  private final List<String> configProblems;
  private final String link;
  private final List<Finding> inline;

  /** @param link the review in the dashboard, or null */
  ReviewReport(int risk, List<Finding> findings, ReviewTrace trace, List<FileDiff> files, List<String> configProblems,
               String link, int maxComments) {
    this.risk = risk;
    this.findings = findings.stream().sorted(Comparator.comparing((Finding f) -> f.severity)).toList();
    this.trace = trace;
    this.configProblems = configProblems;
    this.link = link;
    var added = files.stream().collect(Collectors.toMap(FileDiff::path,
        file -> file.addedLines().stream().map(line -> line.newLine()).collect(Collectors.toSet()), (a, b) -> b));
    // GitHub only takes comments on lines of the diff. What was said in an earlier review is not said again.
    this.inline = this.findings.stream()
        .filter(f -> !f.carried && f.line != null && added.getOrDefault(f.filePath, Set.of()).contains(f.line))
        .limit(maxComments).toList();
  }

  List<Map<String, Object>> comments() {
    return inline.stream().sorted(Comparator.comparing((Finding f) -> f.filePath).thenComparing(f -> f.line)).map(f -> {
      String body = "**" + NAMES.get(f.severity) + "** · " + f.message;
      if (f.suggestedFix != null && !f.suggestedFix.isBlank()) body += "\n\n```suggestion\n" + f.suggestedFix + "\n```";
      return Map.<String, Object>of("path", f.filePath, "line", f.line, "side", "RIGHT", "body", body);
    }).toList();
  }

  /** @param withComments false when GitHub did not take the comments, so everything has to be in the text */
  String body(boolean withComments) {
    var text = new StringBuilder("## Risk ").append(risk).append(" out of 100\n\n").append(headline());
    if (!trace.fixed().isEmpty())
      text.append("\n\nSince the last review: **").append(trace.fixed().size()).append(" fixed**.");

    var rest = findings.stream().filter(f -> !withComments || !inline.contains(f)).toList();
    list(text, "Not tied to one line, or too many for comments", rest.stream().filter(f -> !f.carried).toList());
    list(text, "Said before, and still there", rest.stream().filter(f -> f.carried).toList());

    text.append("\n\n").append(whoRead());
    if (!configProblems.isEmpty()) {
      text.append("\n\nPart of `.pr-agent.yaml` was not used:");
      configProblems.forEach(problem -> text.append("\n- ").append(problem));
    }
    if (link != null) text.append("\n\n[See the whole review](").append(link).append(")");
    return text.append("\n\n<sub>This is advice, not an approval. A person decides.</sub>").toString();
  }

  private String headline() {
    if (trace.files().isEmpty()) return "Nothing to read: every changed file is generated, a picture, or ignored by your settings.";
    if (findings.isEmpty()) return "Nothing to report in " + count(trace.files().size(), "file") + ".";
    var parts = new ArrayList<String>();
    for (var severity : Severity.values()) {
      long n = findings.stream().filter(f -> f.severity == severity).count();
      if (n > 0) parts.add("**" + count(n, NAMES.get(severity).toLowerCase(Locale.ROOT)) + "**");
    }
    return String.join(" · ", parts) + " in " + count(trace.files().size(), "file") + ".";
  }

  private static void list(StringBuilder text, String title, List<Finding> findings) {
    if (findings.isEmpty()) return;
    text.append("\n\n<details><summary>").append(title).append(" (").append(findings.size()).append(")</summary>\n");
    findings.stream().limit(MAX_LISTED).forEach(f -> text.append("\n- **").append(NAMES.get(f.severity)).append("** `")
        .append(f.filePath).append(f.line == null ? "" : ":" + f.line).append("` ").append(f.message.replaceAll("\\s+", " ")));
    if (findings.size() > MAX_LISTED) text.append("\n- and ").append(findings.size() - MAX_LISTED).append(" more");
    text.append("\n\n</details>");
  }

  /** Always says who did the reading, so nobody trusts a check that did not happen. */
  private String whoRead() {
    var c = trace.coverage();
    if (c.reviewedFiles() == 0) return "";
    String text;
    if (!trace.llmConfigured()) text = "The AI is switched off, so fixed checks read every file.";
    else if (c.rulesFiles() == 0) text = who() + " read " + every(c.reviewedFiles()) + ".";
    else {
      text = c.llmFiles() == 0 ? who() + " did not answer, so fixed checks read " + every(c.reviewedFiles())
          : who() + " read " + c.llmFiles() + " of " + c.reviewedFiles() + " files. Fixed checks read the other " + c.rulesFiles();
      text += " (" + reason() + ").";
    }
    int left = trace.eligibleFiles() == null ? 0 : trace.eligibleFiles() - c.reviewedFiles();
    if (left > 0) text += " " + count(left, "more file") + (left == 1 ? " was" : " were") + " not read, because a review stops at " + c.reviewedFiles() + ".";
    return text;
  }

  private String who() {
    var readers = trace.files().stream().map(ReviewTrace.FileResult::reader).filter(Objects::nonNull).distinct().toList();
    return readers.size() == 1 && !readers.getFirst().equals("AI") ? readers.getFirst() : "The AI";
  }

  private String reason() {
    var failures = trace.files().stream().filter(file -> file.failure() != null)
        .collect(Collectors.groupingBy(ReviewReport::why, Collectors.counting()));
    return failures.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse("no answer");
  }

  static String why(ReviewTrace.FileResult file) {
    if (Integer.valueOf(429).equals(file.httpStatus()) || "PROVIDER_COOLDOWN".equals(file.failure())) return "its quota is used up for now";
    return switch (file.failure()) {
      case "INVALID_RESPONSE" -> "its answer could not be read";
      case "TRANSPORT_ERROR" -> "it could not be reached";
      case "TIME_LIMIT" -> "it took too long";
      default -> "it had an error";
    };
  }

  private static String every(int files) { return files == 1 ? "the file" : files == 2 ? "both files" : "all " + files + " files"; }

  private static String count(long n, String what) { return n + " " + what + (n == 1 ? "" : "s"); }
}
