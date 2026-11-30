import pathlib
import re

root = pathlib.Path(__file__).resolve().parents[1]
java = root / "app/src/main/java/dev/quark/kill"
panel = (java / "SettingsActivity.java").read_text(encoding="utf-8")
config = (java / "ConfigFlags.java").read_text(encoding="utf-8")
hooks = (java / "QuarkLiteHook.java").read_text(encoding="utf-8")
keys = {"enabled", *re.findall(r'"([a-z_]+)"', config.split('DEFAULTS = Collections')[0])}
switches = re.findall(r'addSwitch\(\w+, "([^"]+)"', panel)
assert set(switches) == keys and len(switches) == len(keys)
assert 'prefs.edit().putBoolean(key, checked).apply();' in panel
assert panel.count('LiteConfigProvider.notifyChanged(this);') == 2
assert 'Boolean.TRUE.equals(snapshot.get("enabled")) && Boolean.TRUE.equals(snapshot.get(key))' in hooks
assert 'request.isForMainFrame()' in hooks
assert 'context.getContentResolver().registerContentObserver' in hooks
assert 'flags = next;' in hooks and 'next.clear();' in hooks
for key in keys:
    assert f'"{key}"' in hooks, key
for forbidden in ('block_security', 'unlock_av', 'onReceivedSslError', 'native_set_missile_enable'):
    assert forbidden not in hooks and forbidden not in panel
print(f"PASS {len(keys)} matching controls and hooks, notification, master gate, and WebView main-frame guard")
