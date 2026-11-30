package dev.quark.kill;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Persisted flag names, defaults and migration from previous panel releases. */
final class ConfigFlags {
 private static final Map<String, Boolean> DEFAULTS;
 static {
  Map<String, Boolean> defaults = new LinkedHashMap<>();
  defaults.put("enabled", true);
  for (String key : new String[]{"diagnostic", "plus", "voice", "camera", "ai", "swipe",
    "dots", "novel", "cloud", "home_modules", "profile_ads", "profile_welfare",
    "profile_welfare_farm", "profile_novel", "lock_ai_tasks", "lock_screenshot_tools",
    "lock_recent_navigation", "update", "summer_task", "cloud_play_hint",
    "url_security_diagnostics", "ad_dns", "web_ads"}) {
   defaults.put(key, false);
  }
  DEFAULTS = Collections.unmodifiableMap(defaults);
 }
 static final String[] KEYS = DEFAULTS.keySet().toArray(new String[0]);

 static boolean known(String key) {
  return DEFAULTS.containsKey(key);
 }

 static boolean value(Map<String, ?> stored, String key) {
  Object current = stored.get(key);
  if (current instanceof Boolean) return (Boolean) current;
  // Existing per-feature values take precedence over old grouped switches.
  String legacy;
  switch (key) {
   case "voice": case "camera": legacy = "plus"; break;
   case "dots": legacy = "swipe"; break;
   case "profile_ads": case "profile_welfare": case "profile_welfare_farm":
   case "profile_novel": legacy = "profile_cards"; break;
   case "lock_ai_tasks": case "lock_screenshot_tools":
   case "lock_recent_navigation": legacy = "lock_ui_settings"; break;
   case "ad_dns": legacy = "dns"; break;
   case "web_ads": legacy = "webads"; break;
   default: return Boolean.TRUE.equals(DEFAULTS.get(key));
  }
  Object previous = stored.get(legacy);
  return previous instanceof Boolean ? (Boolean) previous : Boolean.TRUE.equals(DEFAULTS.get(key));
 }

}
