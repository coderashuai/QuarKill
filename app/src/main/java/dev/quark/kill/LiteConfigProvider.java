package dev.quark.kill;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import java.util.Map;

public final class LiteConfigProvider extends ContentProvider {
 static final String AUTH = "dev.quark.kill.panel.config";
 static final Uri FLAGS_URI = Uri.parse("content://" + AUTH + "/flags");
 static SharedPreferences preferences(Context context) {
  return context.getSharedPreferences("flags", Context.MODE_PRIVATE);
 }

 static synchronized void migrate(Context context) {
  SharedPreferences prefs = preferences(context);
  Map<String, ?> snapshot = prefs.getAll();
  if (Boolean.TRUE.equals(snapshot.get("independent_flags_migrated"))) return;
  SharedPreferences.Editor edit = prefs.edit();
  for (String key : ConfigFlags.KEYS) {
   if (!(snapshot.get(key) instanceof Boolean)) edit.putBoolean(key, ConfigFlags.value(snapshot, key));
  }
  edit.putBoolean("independent_flags_migrated", true).apply();
 }

 static void notifyChanged(Context context) {
  context.getContentResolver().notifyChange(FLAGS_URI, null);
 }

 @Override public boolean onCreate() {
  migrate(getContext());
  return true;
 }

 @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
  if (!FLAGS_URI.equals(uri) || projection == null || projection.length == 0 ||
      projection.length > ConfigFlags.KEYS.length) return null;
  for (String key : projection) if (!ConfigFlags.known(key)) return null;
  Map<String, ?> snapshot = preferences(getContext()).getAll();
  Object[] row = new Object[projection.length];
  for (int i = 0; i < projection.length; i++) row[i] = ConfigFlags.value(snapshot, projection[i]) ? 1 : 0;
  if ("com.quark.browser".equals(getCallingPackage())) {
   SharedPreferences status = getContext().getSharedPreferences("status", Context.MODE_PRIVATE);
   long now = System.currentTimeMillis();
   if (now - status.getLong("lastRead", 0L) >= 5000L)
    status.edit().putLong("lastRead", now).apply();
  }
  MatrixCursor cursor = new MatrixCursor(projection, 1);
  cursor.addRow(row);
  return cursor;
 }

 @Override public String getType(Uri uri) { return "vnd.android.cursor.item/vnd.quarklite.flag"; }
 @Override public Uri insert(Uri u, ContentValues v) { throw new UnsupportedOperationException(); }
 @Override public int delete(Uri u, String s, String[] a) { throw new UnsupportedOperationException(); }
 @Override public int update(Uri u, ContentValues v, String s, String[] a) { throw new UnsupportedOperationException(); }
}
