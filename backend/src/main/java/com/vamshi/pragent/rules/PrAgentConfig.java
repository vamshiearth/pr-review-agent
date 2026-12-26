package com.vamshi.pragent.rules;

import com.vamshi.pragent.domain.Enums.Category;
import com.vamshi.pragent.domain.Enums.Severity;
import org.yaml.snakeyaml.Yaml;

import java.util.*;
import java.util.regex.Pattern;

/**
 * The house rules of a repository: the file .pr-agent.yaml in its root.
 *
 * A mistake in the file never stops a review. What can be read is used, and the rest is listed in
 * {@link #problems()}, which the review shows to the people who can fix it.
 */
public record PrAgentConfig(List<String> ignoredPaths, Map<Category, Severity> severityOverrides,
                            Set<Category> disabledChecks, Severity minSeverity, List<String> guidelines,
                            boolean learnFromRepo, List<String> problems) {
  public static final String FILE = ".pr-agent.yaml";
  private static final List<String> SETTINGS = List.of("ignored_paths", "severity_overrides", "disabled_checks",
      "min_severity", "guidelines", "learn_from_repo");
  private static final int MAX_GUIDELINES = 20;
  private static final int MAX_GUIDELINE_LENGTH = 300;

  public static PrAgentConfig defaults() { return defaults(List.of()); }

  private static PrAgentConfig defaults(List<String> problems) {
    return new PrAgentConfig(List.of(), Map.of(), Set.of(), Severity.NIT, List.of(), false, problems);
  }

  public static PrAgentConfig parse(String text) {
    if (text == null || text.isBlank()) return defaults();
    Object loaded;
    try {
      loaded = new Yaml().load(text);
    } catch (RuntimeException ex) {
      var mark = ex instanceof org.yaml.snakeyaml.error.MarkedYAMLException marked ? marked.getProblemMark() : null;
      return defaults(List.of("The file is not valid YAML" + (mark == null ? "" : ", see line " + (mark.getLine() + 1))));
    }
    if (loaded == null) return defaults();
    if (!(loaded instanceof Map<?, ?> settings)) return defaults(List.of("The file should be a list of settings, like min_severity: WARNING"));

    var problems = new ArrayList<String>();
    for (Object key : settings.keySet())
      if (!SETTINGS.contains(String.valueOf(key))) problems.add("There is no setting called " + key + closest(String.valueOf(key)));

    var overrides = new EnumMap<Category, Severity>(Category.class);
    Object raw = settings.get("severity_overrides");
    if (raw instanceof Map<?, ?> map) {
      map.forEach((name, level) -> {
        var category = read(Category.class, name, "check", problems);
        var severity = read(Severity.class, level, "severity", problems);
        if (category != null && severity != null) overrides.put(category, severity);
      });
    } else if (raw != null) {
      problems.add("severity_overrides needs one line per check, like SECURITY: BLOCKER");
    }

    var disabled = EnumSet.noneOf(Category.class);
    for (String name : list(settings, "disabled_checks", problems)) {
      var category = read(Category.class, name, "check", problems);
      if (category != null) disabled.add(category);
    }

    var min = settings.get("min_severity") == null ? null
        : read(Severity.class, settings.get("min_severity"), "severity", problems);
    var guidelines = list(settings, "guidelines", problems).stream().map(String::strip).filter(line -> !line.isEmpty())
        .map(line -> line.length() <= MAX_GUIDELINE_LENGTH ? line : line.substring(0, MAX_GUIDELINE_LENGTH)).toList();
    if (guidelines.size() > MAX_GUIDELINES) {
      problems.add("Only the first " + MAX_GUIDELINES + " guidelines are used");
      guidelines = guidelines.subList(0, MAX_GUIDELINES);
    }
    return new PrAgentConfig(list(settings, "ignored_paths", problems), Map.copyOf(overrides), Set.copyOf(disabled),
        min == null ? Severity.NIT : min, List.copyOf(guidelines),
        Boolean.TRUE.equals(settings.get("learn_from_repo")), List.copyOf(problems));
  }

  private static List<String> list(Map<?, ?> settings, String key, List<String> problems) {
    Object value = settings.get(key);
    if (value == null) return List.of();
    if (value instanceof List<?> items) return items.stream().filter(Objects::nonNull).map(String::valueOf).toList();
    if (value instanceof Map) {
      problems.add(key + " should be a list");
      return List.of();
    }
    return List.of(String.valueOf(value));
  }

  private static <T extends Enum<T>> T read(Class<T> type, Object value, String what, List<String> problems) {
    String name = String.valueOf(value).strip().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
    for (T item : type.getEnumConstants()) if (item.name().equals(name)) return item;
    problems.add("There is no " + what + " called " + value);
    return null;
  }

  private static String closest(String key) {
    String wanted = key.toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "");
    return SETTINGS.stream().filter(setting -> {
      String plain = setting.replace("_", "");
      return !wanted.isEmpty() && (plain.startsWith(wanted.substring(0, Math.min(4, wanted.length()))) || plain.endsWith(wanted));
    }).findFirst().map(setting -> ". Did you mean " + setting + "?").orElse("");
  }

  public boolean isIgnored(String path) { return ignoredPaths.stream().anyMatch(glob -> matches(glob, path)); }

  public boolean isDisabled(Category category) { return disabledChecks.contains(category); }

  public Severity applyOverride(Category category, Severity severity) {
    return severityOverrides.getOrDefault(category, severity);
  }

  public boolean belowMin(Severity severity) { return severity.ordinal() > minSeverity.ordinal(); }

  /** ** is any number of folders, * is anything inside one folder, ? is one letter. */
  static boolean matches(String glob, String path) {
    var regex = new StringBuilder();
    for (int i = 0; i < glob.length(); i++) {
      char c = glob.charAt(i);
      if (glob.startsWith("**/", i)) {
        regex.append("(?:.*/)?");
        i += 2;
      } else if (glob.startsWith("**", i)) {
        regex.append(".*");
        i++;
      } else if (c == '*') regex.append("[^/]*");
      else if (c == '?') regex.append("[^/]");
      else regex.append(Pattern.quote(String.valueOf(c)));
    }
    if (glob.endsWith("/")) regex.append(".*");
    return path.matches(regex.toString());
  }
}
