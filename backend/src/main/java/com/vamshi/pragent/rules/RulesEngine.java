package com.vamshi.pragent.rules;

import com.vamshi.pragent.diff.DiffParser.FileDiff;
import com.vamshi.pragent.diff.DiffParser.NewLine;
import com.vamshi.pragent.domain.Enums.Category;
import com.vamshi.pragent.domain.Enums.Severity;
import com.vamshi.pragent.review.FindingDraft;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static java.util.regex.Pattern.CASE_INSENSITIVE;

/**
 * Checks that need no AI. They read files the AI could not, and look for secrets in all of them.
 *
 * The website runs the same checks in the browser (frontend/src/review/checks.ts). Both have to
 * give the answers in src/test/resources/checks.json.
 */
@Component
public class RulesEngine {
  private static final Pattern KEY = Pattern.compile("\\bAKIA[0-9A-Z]{16}\\b|\\bgh[pousr]_[A-Za-z0-9]{36,}|\\bgithub_pat_[A-Za-z0-9_]{50,}"
      + "|\\bsk-(?=[A-Za-z0-9_-]*\\d)[A-Za-z0-9_-]{20,}|\\bxox[abprs]-[A-Za-z0-9-]{10,}|\\bAIza[0-9A-Za-z_-]{35}|-----BEGIN [A-Z ]*PRIVATE KEY-----");
  private static final Pattern SECRET = Pattern.compile(
      "\\b([\\w.-]*(?:password|passwd|secret|api[_-]?key|token)\\w*)[\"']?\\s*[:=]\\s*([\"'])([^\"'\\s]{6,})\\2", CASE_INSENSITIVE);
  private static final Pattern PLACEHOLDER = Pattern.compile(
      "^(\\$|\\{|<|%|your|change|example|placeholder|xxx|\\*\\*\\*|test|dummy|fake|sample|todo|env[.:])", CASE_INSENSITIVE);
  private static final String STATEMENT = "\\b(?:select\\s[^\"`]*\\sfrom|insert\\s+into|update\\s+[\\w.]+\\s+set|delete\\s+from)\\b";
  private static final Pattern SQL = Pattern.compile("\"[^\"]*" + STATEMENT + "[^\"]*\"\\s*\\+\\s*[\\w(]"
      + "|'[^']*" + STATEMENT + "[^']*'\\s*\\+\\s*[\\w(]|`[^`]*" + STATEMENT + "[^`]*\\$\\{"
      + "|\\bf\"[^\"]*" + STATEMENT + "[^\"]*\\{|\\bf'[^']*" + STATEMENT + "[^']*\\{", CASE_INSENSITIVE);
  private static final Pattern MESSAGE = Pattern.compile("\\b(?:log|logger|console)\\.\\w+\\(|(?:Exception|Error)\\(");
  private static final Pattern HTML = Pattern.compile(
      "\\.innerHTML\\s*\\+?=(?!=)(?!\\s*(?:\"[^\"]*\"|'[^']*'|`[^`$]*`)\\s*;?\\s*$)|dangerouslySetInnerHTML");
  private static final Pattern NO_TLS = Pattern.compile(
      "rejectUnauthorized\\s*:\\s*false|\\bverify\\s*=\\s*False\\b|InsecureSkipVerify\\s*:\\s*true|NODE_TLS_REJECT_UNAUTHORIZED");
  private static final Pattern EMPTY_CATCH = Pattern.compile("\\bcatch\\s*(?:\\([^)]*\\))?\\s*\\{\\s*\\}|^\\s*except\\b[^:]*:\\s*pass\\s*$");
  private static final Pattern OPEN_CATCH = Pattern.compile("\\bcatch\\s*(?:\\([^)]*\\))?\\s*\\{\\s*$");
  private static final Pattern OPEN_EXCEPT = Pattern.compile("^\\s*except\\b[^:]*:\\s*$");
  private static final Pattern STRING_COMPARE = Pattern.compile("([\\w.]+(?:\\(\\))?)\\s*(==|!=)\\s*(\"[^\"]*\")");
  private static final Pattern MONEY = Pattern.compile(
      "\\b(?:double|float)\\s+\\w*(?:price|amount|total|cost|balance|tax)\\w*\\b", CASE_INSENSITIVE);
  private static final Pattern BARE_GET = Pattern.compile(
      "\\b(?:find\\w*|max|min|reduce|Optional\\.\\w+)\\([^;]*\\)\\.get\\(\\)");
  private static final Pattern LOOP = Pattern.compile("\\b(?:for|while)\\s*(?:await\\s*)?\\(|\\.forEach\\(|^\\s*(?:for|while)\\b.*:\\s*$");
  private static final Pattern LOOKUP = Pattern.compile(
      "\\b\\w*(?:repository|repo|dao|jdbctemplate|entitymanager|client|db|prisma)\\.(?:\\w+\\.)?(?:find|get|query|load|fetch|select|save|insert|update|delete)\\w*\\("
      + "|\\bawait\\s+fetch\\(", CASE_INSENSITIVE);
  private static final Pattern WRITE = Pattern.compile("\\b\\w*(?:repository|repo|dao)\\.(?:save|delete)\\w*\\(", CASE_INSENSITIVE);
  private static final Pattern DEBUG = Pattern.compile("\\bSystem\\.(?:out|err)\\.print|\\.printStackTrace\\(\\)|\\bconsole\\.log\\(|^\\s*debugger\\b|\\bbreakpoint\\(\\)|\\bpdb\\.set_trace\\(");
  private static final Pattern COMMENT = Pattern.compile("^\\s*(?://|\\*|/\\*|<!--|#(?!\\[))");
  private static final Pattern SCRIPT = Pattern.compile("(^|/)(scripts?|bin|tools)/|\\.config\\.\\w+$");
  /** Below this, a change without a test is not worth a remark. */
  private static final int LINES_THAT_NEED_A_TEST = 10;

  public List<FindingDraft> reviewFile(FileDiff file, PrAgentConfig config) {
    var found = new ArrayList<FindingDraft>();
    var lines = file.newSide();
    var loops = new Loops(file.path().endsWith(".py"));
    boolean test = file.isTest();
    boolean java = file.path().endsWith(".java");
    int debugLine = 0, debugLines = 0;

    for (int i = 0; i < lines.size(); i++) {
      NewLine line = lines.get(i);
      String text = line.text();
      if (i > 0 && line.number() != lines.get(i - 1).number() + 1) loops.reset();
      boolean comment = COMMENT.matcher(text).find();
      String repeated = comment ? "" : loops.repeated(text);
      if (!line.added()) continue;
      var add = new Adder(found, file.path(), line.number());

      if (KEY.matcher(text).find())
        add.finding(Severity.BLOCKER, Category.SECURITY, "This looks like a real key. Take it out and replace it where it was issued, because it stays in the Git history.");
      else if (!test && !comment) secret(file, text, add);
      if (comment || !file.isCode()) continue;

      if (!test) {
        if (SQL.matcher(text).find() && !MESSAGE.matcher(text).find())
          add.finding(Severity.BLOCKER, Category.SECURITY, "This SQL is glued together from text, so whoever controls the value controls the query. Pass it as a parameter.");
        if (HTML.matcher(text).find())
          add.finding(Severity.WARNING, Category.SECURITY, "If this text comes from a user, it can run as code in the page. Use textContent, or clean it first.",
              text.contains(".innerHTML") ? text.replaceFirst("\\.innerHTML", ".textContent") : null);
        if (NO_TLS.matcher(text).find())
          add.finding(Severity.BLOCKER, Category.SECURITY, "This turns off the check that the other side is who it says it is. Anyone in between can read and change the traffic.",
              text.contains("rejectUnauthorized") ? text.replaceFirst("(rejectUnauthorized\\s*:\\s*)false", "$1true")
                  : text.contains("verify") ? text.replaceFirst("(verify\\s*=\\s*)False", "$1True") : null);
        if (LOOKUP.matcher(repeated).find())
          add.finding(Severity.WARNING, Category.N_PLUS_ONE, "This asks once per item in the loop. A hundred items mean a hundred round trips. Ask for all of them before the loop.");
        if (java && MONEY.matcher(text).find())
          add.finding(Severity.WARNING, Category.CORRECTNESS, "A double can't hold every cent, so sums drift. Use BigDecimal, or whole cents in a long.");
      }
      String next = i + 1 < lines.size() ? lines.get(i + 1).text().strip() : "";
      boolean swallowed = EMPTY_CATCH.matcher(text).find() || OPEN_CATCH.matcher(text).find() && next.startsWith("}")
          || OPEN_EXCEPT.matcher(text).find() && next.equals("pass");
      if (swallowed)
        add.finding(Severity.WARNING, Category.CORRECTNESS, "The error disappears here, so nobody will know that it happened. Log it or handle it.");
      if (java) {
        Matcher compare = STRING_COMPARE.matcher(text);
        if (compare.find())
          add.finding(Severity.WARNING, Category.CORRECTNESS, compare.group(2) + " asks whether two Strings are the same object, not whether they say the same. Use equals.",
              compare.replaceFirst(Matcher.quoteReplacement(("!=".equals(compare.group(2)) ? "!" : "") + compare.group(3) + ".equals(" + compare.group(1) + ")")));
        if (!test && BARE_GET.matcher(text).find())
          add.finding(Severity.WARNING, Category.NULL_SAFETY, "When nothing is found, get() throws. Say what should happen then, with orElseThrow or orElse.",
              text.replaceFirst("\\.get\\(\\)", ".orElseThrow()"));
        if (file.path().endsWith("Controller.java") && WRITE.matcher(text).find())
          add.finding(Severity.WARNING, Category.TRANSACTION, "A controller writes to the database here. If a later step fails, this write stays. Move it into a service method with @Transactional.");
      }
      if (!test && !SCRIPT.matcher(file.path()).find() && DEBUG.matcher(text).find()) {
        if (debugLines++ == 0) debugLine = line.number();
      }
    }
    if (debugLines > 0)
      new Adder(found, file.path(), debugLine).finding(Severity.NIT, Category.STYLE, debugLines == 1 ? "Debug output is still in here."
          : "Debug output is still in here, and on " + (debugLines - 1) + (debugLines == 2 ? " more line." : " more lines."));
    return apply(found, config);
  }

  /** Remarks about the change as a whole. */
  public List<FindingDraft> reviewChange(List<FileDiff> files, PrAgentConfig config) {
    if (files.stream().anyMatch(file -> file.isTest() && !file.addedLines().isEmpty())) return List.of();
    var code = files.stream().filter(file -> file.isCode() && !file.addedLines().isEmpty()).toList();
    int lines = code.stream().mapToInt(file -> file.addedLines().size()).sum();
    if (lines < LINES_THAT_NEED_A_TEST) return List.of();
    var most = code.stream().max(Comparator.comparingInt(file -> file.addedLines().size())).orElseThrow();
    return apply(List.of(new FindingDraft(most.path(), null, Severity.NIT, Category.MISSING_TEST,
        lines + " lines of code are new or changed, and no test is. This file changed the most.", null)), config);
  }

  /** The part that has to be right even when the AI has read the file. */
  public List<FindingDraft> secrets(FileDiff file, PrAgentConfig config) {
    return reviewFile(file, config).stream().filter(draft -> draft.category() == Category.SECURITY && draft.severity() == Severity.BLOCKER).toList();
  }

  /** Severities, switched-off checks and the minimum, as the repository wants them. */
  public static List<FindingDraft> apply(List<FindingDraft> drafts, PrAgentConfig config) {
    return drafts.stream().filter(draft -> !config.isDisabled(draft.category()))
        .map(draft -> draft.withSeverity(config.applyOverride(draft.category(), draft.severity())))
        .filter(draft -> !config.belowMin(draft.severity())).toList();
  }

  private static void secret(FileDiff file, String text, Adder add) {
    Matcher match = SECRET.matcher(text);
    if (!match.find() || PLACEHOLDER.matcher(match.group(3)).find()) return;
    String name = match.group(1);
    // A password is suspicious as it is. "token" and "key" are also used for names, like "X-Auth-Token".
    if (!name.toLowerCase(Locale.ROOT).contains("passw") && !match.group(3).matches(".*\\d.*")) return;
    String variable = name.replaceFirst("^.*\\.", "").replace('-', '_').replaceAll("([a-z0-9])([A-Z])", "$1_$2").toUpperCase(Locale.ROOT);
    String path = file.path();
    String lookup = path.endsWith(".java") ? "System.getenv(\"" + variable + "\")"
        : path.matches(".*\\.[cm]?[jt]sx?") ? "process.env." + variable
        : path.endsWith(".py") ? "os.environ[\"" + variable + "\"]" : null;
    add.finding(Severity.BLOCKER, Category.SECURITY, "A secret in the code is a secret for everyone who can read the code. Read it from the environment, and replace this one if it was ever used.",
        lookup == null ? null : text.substring(0, match.start(2)) + lookup + text.substring(match.end(3) + 1));
  }

  private record Adder(List<FindingDraft> found, String path, int line) {
    void finding(Severity severity, Category category, String message) { finding(severity, category, message, null); }

    void finding(Severity severity, Category category, String message, String fix) {
      found.add(new FindingDraft(path, line, severity, category, message, fix));
    }
  }

  /** Knows which part of a line runs again and again: by the braces, or by the indent in Python. */
  private static final class Loops {
    private final Deque<Integer> starts = new ArrayDeque<>();
    private final boolean python;
    private int depth;
    private boolean nextLine;

    Loops(boolean python) { this.python = python; }

    void reset() {
      starts.clear();
      depth = 0;
      nextLine = false;
    }

    String repeated(String text) {
      if (text.isBlank()) return "";
      boolean opens = LOOP.matcher(text).find();
      if (python) {
        int indent = text.length() - text.stripLeading().length();
        while (!starts.isEmpty() && indent <= starts.peek()) starts.pop();
        boolean inside = !starts.isEmpty();
        if (opens) starts.push(indent);
        return inside ? text : "";
      }
      boolean inside = !starts.isEmpty() || nextLine;
      nextLine = opens && !text.contains("{") && text.strip().endsWith(")");
      if (opens && text.contains("{")) starts.push(depth);
      depth += (int) (text.chars().filter(c -> c == '{').count() - text.chars().filter(c -> c == '}').count());
      while (!starts.isEmpty() && depth <= starts.peek()) starts.pop();
      if (inside) return text;
      // What a loop goes through is asked for once. Only what it does with each item is repeated.
      int body = text.indexOf(".forEach(");
      return body < 0 ? "" : text.substring(body);
    }
  }
}
