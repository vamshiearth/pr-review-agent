
package com.vamshi.pragent.rules;
import com.vamshi.pragent.domain.Enums; import org.yaml.snakeyaml.Yaml; import java.util.*;
/** Parses .pr-agent.yaml from the target repo root.
 *  Example:
 *    ignored_paths: ["**\\/generated\\/**", "docs/**"]
 *    severity_overrides: { SECURITY: BLOCKER }
 *    disabled_checks: [STYLE]
 *    min_severity: WARNING */
public record PrAgentConfig(List<String> ignoredPaths, Map<String,String> severityOverrides,
                            List<String> disabledChecks, String minSeverity) {
  public static PrAgentConfig defaults(){ return new PrAgentConfig(List.of(),Map.of(),List.of(),"NIT"); }
  @SuppressWarnings("unchecked")
  public static PrAgentConfig parse(String yamlText){
    if(yamlText==null||yamlText.isBlank()) return defaults();
    Object loaded=new Yaml().load(yamlText); if(!(loaded instanceof Map)) return defaults();
    Map<String,Object> m=(Map<String,Object>)loaded;
    List<String> ignored=m.get("ignored_paths") instanceof List<?> l? l.stream().map(String::valueOf).toList(): List.of();
    Map<String,String> over=new HashMap<>();
    if(m.get("severity_overrides") instanceof Map<?,?> om) om.forEach((k,v)->over.put(String.valueOf(k),String.valueOf(v)));
    List<String> dis=m.get("disabled_checks") instanceof List<?> l? l.stream().map(String::valueOf).toList(): List.of();
    return new PrAgentConfig(ignored, over, dis, String.valueOf(m.getOrDefault("min_severity","NIT"))); }
  public boolean isIgnored(String path){ return ignoredPaths.stream().anyMatch(g->globMatch(g,path)); }
  public boolean isDisabled(Enums.Category c){ return disabledChecks.contains(c.name()); }
  public Enums.Severity applyOverride(Enums.Category c, Enums.Severity s){
    String o=severityOverrides.get(c.name()); if(o==null) return s;
    try{ return Enums.Severity.valueOf(o.toUpperCase()); }catch(Exception e){ return s; } }
  public boolean belowMin(Enums.Severity s){ return s.ordinal() > Enums.Severity.valueOf(minSeverity.toUpperCase()).ordinal(); }
  static boolean globMatch(String glob,String path){
    String re=glob.replace(".","\\.").replace("**","§").replace("*","[^/]*").replace("§",".*").replace("?",".");
    return path.matches(re); }
}
