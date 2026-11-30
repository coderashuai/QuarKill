package dev.quark.kill;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Runs on a host JDK with ConfigFlags.java and requires no Android runtime. */
public final class ConfigFlagsTest {
 public static void main(String[] args) {
  Set<String> seen = new HashSet<>();
  for (String key : ConfigFlags.KEYS) {
   check(key.matches("[a-z]+(_[a-z]+)*"), key + " spelling");
   check(seen.add(key), key + " unique");
   check(ConfigFlags.known(key), key + " registered");
   check(ConfigFlags.value(Map.of(), key) == "enabled".equals(key), key + " default");
   Map<String, Object> settings = new HashMap<>();
   settings.put(key, !"enabled".equals(key));
   for (String other : ConfigFlags.KEYS) {
    if (key.equals(other)) continue;
    // A migrated installation explicitly stores every new flag.
    settings.put(other, "enabled".equals(other));
   }
   for (String other : ConfigFlags.KEYS)
    check(ConfigFlags.value(settings, other) == (key.equals(other) != "enabled".equals(other)),
        key + " independent of " + other);
  }
  migrate("plus", "voice", "camera");
  migrate("swipe", "dots");
  migrate("profile_cards", "profile_ads", "profile_welfare", "profile_welfare_farm", "profile_novel");
  migrate("lock_ui_settings", "lock_ai_tasks", "lock_screenshot_tools", "lock_recent_navigation");
  migrate("dns", "ad_dns");
  migrate("webads", "web_ads");
  check(!ConfigFlags.value(Map.of("block_security", true), "url_security_diagnostics"),
      "global bypass does not migrate into diagnostics");
  check(!ConfigFlags.value(Map.of("voice", "invalid", "plus", false), "voice"), "malformed legacy value");
  System.out.println("PASS " + seen.size() + " unique defaults, per-key independence and legacy migration");
 }

 private static void migrate(String old, String... keys) {
  for (String key : keys) {
   check(ConfigFlags.value(Map.of(old, true), key), old + " migration to " + key);
   check(!ConfigFlags.value(Map.of(old, true, key, false), key), key + " saved false wins");
   check(ConfigFlags.value(Map.of(old, false, key, true), key), key + " saved true wins");
  }
 }

 private static void check(boolean condition, String description) {
  if (!condition) throw new AssertionError(description);
 }
}
