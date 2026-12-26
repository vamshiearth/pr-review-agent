package com.vamshi.pragent.diff;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Splits a unified diff into files and gives every line its number in the new version, which is
 * what an inline comment needs.
 */
@Component
public class DiffParser {
  private static final Pattern HUNK = Pattern.compile("^@@ -\\d+(?:,\\d+)? \\+(\\d+)(?:,\\d+)? @@");
  private static final Pattern SKIPPED = Pattern.compile("(?i)"
      + "\\.(lock|map|snap|svg|png|jpe?g|gif|webp|ico|pdf|zip|jar|class|woff2?|ttf|min\\.(js|css))$"
      + "|(^|/)(package-lock\\.json|npm-shrinkwrap\\.json|pnpm-lock\\.yaml|go\\.sum)$"
      + "|(^|/)(node_modules|generated|vendor|dist|target)/");
  private static final Pattern TEST = Pattern.compile("(?i)"
      + "(^|/)(tests?|__tests__|spec|e2e|fixtures?|testdata)/|[._-](test|spec)\\.\\w+$|(^|/)test_[^/]*\\.py$|/conftest\\.py$");
  private static final Pattern JVM_TEST = Pattern.compile("(Tests?|IT|Spec)\\.(java|kt|groovy|scala)$");
  private static final Pattern CODE = Pattern.compile("\\.(java|kt|scala|groovy|[cm]?[jt]sx?|vue|svelte|py|go|rb|php|cs|rs|swift)$");

  /** A line that was added, with its number in the new version. */
  public record DiffLine(int newLine, String content) {}

  /** A line of the new version as the diff shows it: added, or there for context. */
  public record NewLine(int number, String text, boolean added) {}

  public record FileDiff(String path, List<DiffLine> addedLines, String patch) {
    public static FileDiff of(String path, String patch) {
      return new FileDiff(path, lines(patch).stream().filter(NewLine::added)
          .map(line -> new DiffLine(line.number(), line.text())).toList(), patch);
    }

    public List<NewLine> newSide() {
      var lines = lines(patch);
      return !lines.isEmpty() ? lines
          : addedLines.stream().map(line -> new NewLine(line.newLine(), line.content(), true)).toList();
    }

    /** The patch with the line number in front of each line, so a reader does not have to count. */
    public String numbered() {
      var out = new StringBuilder();
      int next = -1;
      for (String line : patch.split("\n")) {
        var hunk = HUNK.matcher(line);
        if (hunk.find()) {
          next = Integer.parseInt(hunk.group(1));
          out.append(line).append('\n');
        } else if (next < 0) {
          out.append(line).append('\n');
        } else if (line.startsWith("-")) {
          out.append("     ").append(line).append('\n');
        } else if (!line.startsWith("\\")) {
          out.append(String.format("%4d ", next++)).append(line).append('\n');
        }
      }
      return out.toString();
    }

    public boolean isTest() { return TEST.matcher(path).find() || JVM_TEST.matcher(path).find(); }

    public boolean isCode() { return CODE.matcher(path).find(); }
  }

  private static List<NewLine> lines(String patch) {
    var out = new ArrayList<NewLine>();
    int next = -1;
    for (String line : patch.split("\n")) {
      var hunk = HUNK.matcher(line);
      if (hunk.find()) next = Integer.parseInt(hunk.group(1));
      else if (next < 0 || line.startsWith("-") || line.startsWith("\\")) continue;
      else if (line.startsWith("+")) out.add(new NewLine(next++, line.substring(1), true));
      else out.add(new NewLine(next++, line.isEmpty() ? "" : line.substring(1), false));
    }
    return out;
  }

  public List<FileDiff> parse(String diff) {
    var files = new ArrayList<FileDiff>();
    if (diff == null || diff.isBlank()) return files;
    String path = null;
    boolean inHunk = false;
    var patch = new StringBuilder();
    for (String raw : diff.split("\n")) {
      String line = raw.endsWith("\r") ? raw.substring(0, raw.length() - 1) : raw;
      // Deleted and binary files have no "+++ b/" line, so a new section always ends the last one.
      if (line.startsWith("diff --git ")) {
        if (path != null) files.add(FileDiff.of(path, patch.toString()));
        path = null;
        inHunk = false;
        patch.setLength(0);
      } else if (!inHunk && line.startsWith("+++ ")) {
        path = newPath(line.substring(4));
      } else if (path != null) {
        inHunk |= HUNK.matcher(line).find();
        if (inHunk) patch.append(line).append('\n');
      }
    }
    if (path != null) files.add(FileDiff.of(path, patch.toString()));
    return files;
  }

  /** Git puts names with special letters in quotes and writes the letters as octal bytes. */
  private static String newPath(String name) {
    name = name.strip();
    if (name.length() > 1 && name.startsWith("\"") && name.endsWith("\"")) name = unquote(name.substring(1, name.length() - 1));
    return name.startsWith("b/") ? name.substring(2) : null;
  }

  private static String unquote(String name) {
    var bytes = new java.io.ByteArrayOutputStream();
    for (int i = 0; i < name.length(); i++) {
      char c = name.charAt(i);
      if (c != '\\' || i + 1 == name.length()) {
        bytes.writeBytes(String.valueOf(c).getBytes(java.nio.charset.StandardCharsets.UTF_8));
      } else if (i + 3 < name.length() && name.substring(i + 1, i + 4).matches("[0-3][0-7]{2}")) {
        bytes.write(Integer.parseInt(name.substring(i + 1, i + 4), 8));
        i += 3;
      } else {
        bytes.write(name.charAt(++i));
      }
    }
    return bytes.toString(java.nio.charset.StandardCharsets.UTF_8);
  }

  /** Lock files, generated files and pictures are not worth anyone's reading time. */
  public boolean isReviewable(String path) { return !SKIPPED.matcher(path).find(); }
}
