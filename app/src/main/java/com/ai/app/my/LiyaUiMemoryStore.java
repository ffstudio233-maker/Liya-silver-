package com.ai.app.my;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;

/**
 * Persistent SQLite App UI Memory Store for Liya Baby (com.ai.app.my).
 *
 * Memorizes every app screen Liya visits:
 * - Elements (text, description, hint, viewId, bounds, center coords, clickable/editable/scrollable)
 * - Action transitions (clicking element X on screen A navigates to screen B)
 * - Custom human/AI notes (how an app behaves, where settings/hidden buttons live)
 *
 * Includes built-in rich UI guides for MT Manager, Sketchware Pro, WhatsApp,
 * Chrome, YouTube, Android Settings, and Google Apps.
 * Sketchware Pro compatible (Java 7/8, zero lambdas).
 */
public class LiyaUiMemoryStore extends SQLiteOpenHelper {

    private static final String DB_NAME = "liya_ui_memory.db";
    private static final int DB_VERSION = 1;

    private static final String TABLE_SCREENS = "ui_screens";
    private static final String TABLE_ELEMENTS = "ui_elements";
    private static final String TABLE_TRANSITIONS = "ui_transitions";
    private static final String TABLE_NOTES = "ui_notes";

    private static volatile LiyaUiMemoryStore instance;

    public static synchronized LiyaUiMemoryStore getInstance(Context ctx) {
        if (instance == null && ctx != null) {
            instance = new LiyaUiMemoryStore(ctx.getApplicationContext());
        }
        return instance;
    }

    private LiyaUiMemoryStore(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE_SCREENS + " ("
                + "pkg TEXT NOT NULL,"
                + "screen_key TEXT NOT NULL,"
                + "app_label TEXT,"
                + "detected_screen TEXT,"
                + "element_count INTEGER DEFAULT 0,"
                + "seen_count INTEGER DEFAULT 1,"
                + "last_seen_ms INTEGER DEFAULT 0,"
                + "PRIMARY KEY (pkg, screen_key))");

        db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE_ELEMENTS + " ("
                + "pkg TEXT NOT NULL,"
                + "screen_key TEXT NOT NULL,"
                + "el_key TEXT NOT NULL,"
                + "type TEXT,"
                + "text_val TEXT,"
                + "desc_val TEXT,"
                + "hint_val TEXT,"
                + "view_id TEXT,"
                + "bounds TEXT,"
                + "cx INTEGER DEFAULT 0,"
                + "cy INTEGER DEFAULT 0,"
                + "flags TEXT,"
                + "seen_count INTEGER DEFAULT 1,"
                + "last_seen_ms INTEGER DEFAULT 0,"
                + "PRIMARY KEY (pkg, screen_key, el_key))");

        db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE_TRANSITIONS + " ("
                + "pkg TEXT NOT NULL,"
                + "from_screen TEXT NOT NULL,"
                + "action_name TEXT NOT NULL,"
                + "target_label TEXT NOT NULL,"
                + "to_pkg TEXT,"
                + "to_screen TEXT,"
                + "hit_count INTEGER DEFAULT 1,"
                + "last_seen_ms INTEGER DEFAULT 0,"
                + "PRIMARY KEY (pkg, from_screen, action_name, target_label))");

        db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE_NOTES + " ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "pkg TEXT NOT NULL,"
                + "screen_key TEXT,"
                + "note TEXT NOT NULL,"
                + "updated_ms INTEGER DEFAULT 0)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // Keep existing memorized data across upgrades
    }

    private static String safe(String s) {
        return s == null ? "" : s.trim();
    }

    private static String shortScreenKey(String cls) {
        String c = safe(cls);
        if (c.isEmpty()) return "unknown_screen";
        int idx = c.lastIndexOf('.');
        return idx >= 0 && idx + 1 < c.length() ? c.substring(idx + 1) : c;
    }

    private static String buildElementKey(String viewId, String text, String desc, String hint, String type, int cx, int cy) {
        if (!viewId.isEmpty()) {
            return "id:" + viewId.toLowerCase(Locale.ROOT);
        }
        String label = !text.isEmpty() ? text : (!desc.isEmpty() ? desc : hint);
        if (!label.isEmpty()) {
            String trimmed = label.length() > 48 ? label.substring(0, 48) : label;
            return "lbl:" + type + ":" + trimmed.toLowerCase(Locale.ROOT);
        }
        // Bucket unlabeled icon buttons into coarse 40px grid so memory deduplicates cleanly
        int bx = Math.round(cx / 40f) * 40;
        int by = Math.round(cy / 40f) * 40;
        return "xy:" + type + ":" + bx + "," + by;
    }

    public synchronized void rememberScreenSnapshot(String pkg, String appLabel, String screenClass,
                                                      String detectedScreen, JSONArray elements) {
        String p = safe(pkg);
        if (p.isEmpty()) return;
        String screenKey = shortScreenKey(screenClass);
        long now = System.currentTimeMillis();
        SQLiteDatabase db = null;
        try {
            db = getWritableDatabase();
            db.beginTransaction();

            int seen = 1;
            Cursor c = db.rawQuery("SELECT seen_count FROM " + TABLE_SCREENS
                    + " WHERE pkg=? AND screen_key=?", new String[]{p, screenKey});
            if (c != null) {
                try {
                    if (c.moveToFirst()) seen = c.getInt(0) + 1;
                } finally {
                    c.close();
                }
            }

            ContentValues sv = new ContentValues();
            sv.put("pkg", p);
            sv.put("screen_key", screenKey);
            sv.put("app_label", safe(appLabel));
            sv.put("detected_screen", safe(detectedScreen));
            sv.put("element_count", elements != null ? elements.length() : 0);
            sv.put("seen_count", seen);
            sv.put("last_seen_ms", now);
            db.insertWithOnConflict(TABLE_SCREENS, null, sv, SQLiteDatabase.CONFLICT_REPLACE);

            if (elements != null) {
                int limit = Math.min(elements.length(), 140);
                for (int i = 0; i < limit; i++) {
                    JSONObject el = elements.optJSONObject(i);
                    if (el == null) continue;
                    String type = safe(el.optString("type", ""));
                    String tVal = safe(el.optString("text", ""));
                    String dVal = safe(el.optString("desc", ""));
                    String hVal = safe(el.optString("hint", ""));
                    String vId = safe(el.optString("id", ""));
                    String bounds = safe(el.optString("bounds", ""));
                    int cx = el.optInt("cx", 0);
                    int cy = el.optInt("cy", 0);

                    StringBuilder flags = new StringBuilder();
                    if (el.optBoolean("clickable", false)) flags.append("click,");
                    if (el.optBoolean("long_clickable", false)) flags.append("long,");
                    if (el.optBoolean("editable", false)) flags.append("edit,");
                    if (el.optBoolean("scrollable", false)) flags.append("scroll,");
                    if (el.has("checked")) flags.append(el.optBoolean("checked", false) ? "checked," : "unchecked,");

                    String elKey = buildElementKey(vId, tVal, dVal, hVal, type, cx, cy);
                    if (tVal.length() > 140) tVal = tVal.substring(0, 140);
                    if (dVal.length() > 140) dVal = dVal.substring(0, 140);
                    if (hVal.length() > 100) hVal = hVal.substring(0, 100);

                    int elSeen = 1;
                    Cursor ec = db.rawQuery("SELECT seen_count FROM " + TABLE_ELEMENTS
                            + " WHERE pkg=? AND screen_key=? AND el_key=?",
                            new String[]{p, screenKey, elKey});
                    if (ec != null) {
                        try {
                            if (ec.moveToFirst()) elSeen = ec.getInt(0) + 1;
                        } finally {
                            ec.close();
                        }
                    }

                    ContentValues ev = new ContentValues();
                    ev.put("pkg", p);
                    ev.put("screen_key", screenKey);
                    ev.put("el_key", elKey);
                    ev.put("type", type);
                    ev.put("text_val", tVal);
                    ev.put("desc_val", dVal);
                    ev.put("hint_val", hVal);
                    ev.put("view_id", vId);
                    ev.put("bounds", bounds);
                    ev.put("cx", cx);
                    ev.put("cy", cy);
                    ev.put("flags", flags.toString());
                    ev.put("seen_count", elSeen);
                    ev.put("last_seen_ms", now);
                    db.insertWithOnConflict(TABLE_ELEMENTS, null, ev, SQLiteDatabase.CONFLICT_REPLACE);
                }
            }

            // Cap stored elements per screen to prevent unbounded DB growth
            db.execSQL("DELETE FROM " + TABLE_ELEMENTS + " WHERE pkg=? AND screen_key=? AND el_key NOT IN ("
                    + "SELECT el_key FROM " + TABLE_ELEMENTS + " WHERE pkg=? AND screen_key=? "
                    + "ORDER BY last_seen_ms DESC, seen_count DESC LIMIT 180)",
                    new Object[]{p, screenKey, p, screenKey});

            db.setTransactionSuccessful();
        } catch (Exception ignored) {
        } finally {
            if (db != null) {
                try { db.endTransaction(); } catch (Exception ignored) {}
            }
        }
    }

    public synchronized void recordTransition(String fromPkg, String fromScreenClass,
                                                String actionName, String targetLabel,
                                                String toPkg, String toScreenClass) {
        String p = safe(fromPkg);
        String tgt = safe(targetLabel);
        if (p.isEmpty() || tgt.isEmpty()) return;
        String fromKey = shortScreenKey(fromScreenClass);
        String toKey = shortScreenKey(toScreenClass);
        String act = safe(actionName).toLowerCase(Locale.ROOT);
        if (tgt.length() > 80) tgt = tgt.substring(0, 80);

        try {
            SQLiteDatabase db = getWritableDatabase();
            int hits = 1;
            Cursor c = db.rawQuery("SELECT hit_count FROM " + TABLE_TRANSITIONS
                    + " WHERE pkg=? AND from_screen=? AND action_name=? AND target_label=?",
                    new String[]{p, fromKey, act, tgt});
            if (c != null) {
                try {
                    if (c.moveToFirst()) hits = c.getInt(0) + 1;
                } finally {
                    c.close();
                }
            }
            ContentValues cv = new ContentValues();
            cv.put("pkg", p);
            cv.put("from_screen", fromKey);
            cv.put("action_name", act);
            cv.put("target_label", tgt);
            cv.put("to_pkg", safe(toPkg));
            cv.put("to_screen", toKey);
            cv.put("hit_count", hits);
            cv.put("last_seen_ms", System.currentTimeMillis());
            db.insertWithOnConflict(TABLE_TRANSITIONS, null, cv, SQLiteDatabase.CONFLICT_REPLACE);
        } catch (Exception ignored) {}
    }

    public synchronized String saveNote(String pkg, String screenKey, String note) {
        String p = safe(pkg);
        String n = safe(note);
        if (p.isEmpty() || n.isEmpty()) {
            return "{\"status\":\"error\",\"message\":\"Package and note are required.\"}";
        }
        try {
            SQLiteDatabase db = getWritableDatabase();
            ContentValues cv = new ContentValues();
            cv.put("pkg", p);
            cv.put("screen_key", safe(screenKey));
            cv.put("note", n);
            cv.put("updated_ms", System.currentTimeMillis());
            db.insert(TABLE_NOTES, null, cv);
            JSONObject out = new JSONObject();
            out.put("status", "saved");
            out.put("package", p);
            out.put("screen", safe(screenKey));
            out.put("note", n);
            return out.toString();
        } catch (Exception e) {
            return "{\"status\":\"error\",\"message\":\"" + safe(e.getMessage()).replace("\"", "'") + "\"}";
        }
    }

    public synchronized String listMemorizedAppsJson() {
        JSONObject root = new JSONObject();
        JSONArray apps = new JSONArray();
        try {
            SQLiteDatabase db = getReadableDatabase();
            Cursor c = db.rawQuery("SELECT pkg, MAX(app_label), COUNT(*), SUM(seen_count), MAX(last_seen_ms) "
                    + "FROM " + TABLE_SCREENS + " GROUP BY pkg ORDER BY MAX(last_seen_ms) DESC LIMIT 60", null);
            if (c != null) {
                try {
                    while (c.moveToNext()) {
                        JSONObject o = new JSONObject();
                        o.put("package", c.getString(0));
                        o.put("app_label", c.getString(1));
                        o.put("screens_learned", c.getInt(2));
                        o.put("total_visits", c.getInt(3));
                        o.put("last_seen_ms", c.getLong(4));
                        apps.put(o);
                    }
                } finally {
                    c.close();
                }
            }
            root.put("status", "ok");
            root.put("count", apps.length());
            root.put("memorized_apps", apps);
            root.put("built_in_guides", new JSONArray()
                    .put("MT Manager (bin.mt.plus)")
                    .put("Sketchware Pro (com.besome.sketch / pro.sketchware)")
                    .put("WhatsApp")
                    .put("Chrome")
                    .put("YouTube")
                    .put("Android Settings")
                    .put("Google Apps"));
        } catch (Exception e) {
            try {
                root.put("status", "error");
                root.put("message", e.getMessage());
            } catch (Exception ignored) {}
        }
        return root.toString();
    }

    public synchronized String queryAppMemoryJson(String queryPkgOrName, int maxElements) {
        JSONObject root = new JSONObject();
        String q = safe(queryPkgOrName);
        int elLimit = maxElements > 0 ? Math.min(maxElements, 120) : 60;
        try {
            SQLiteDatabase db = getReadableDatabase();
            String resolvedPkg = q;
            if (!q.contains(".")) {
                Cursor pc = db.rawQuery("SELECT pkg FROM " + TABLE_SCREENS
                        + " WHERE LOWER(app_label) LIKE ? OR LOWER(pkg) LIKE ? "
                        + "ORDER BY last_seen_ms DESC LIMIT 1",
                        new String[]{"%" + q.toLowerCase(Locale.ROOT) + "%", "%" + q.toLowerCase(Locale.ROOT) + "%"});
                if (pc != null) {
                    try {
                        if (pc.moveToFirst()) resolvedPkg = pc.getString(0);
                    } finally {
                        pc.close();
                    }
                }
            }

            root.put("query", q);
            root.put("package", resolvedPkg);
            root.put("built_in_guide", getBuiltInAppUiGuide(q + " " + resolvedPkg));

            JSONArray screens = new JSONArray();
            Cursor sc = db.rawQuery("SELECT screen_key, app_label, detected_screen, element_count, seen_count "
                    + "FROM " + TABLE_SCREENS + " WHERE pkg=? ORDER BY last_seen_ms DESC LIMIT 25",
                    new String[]{resolvedPkg});
            if (sc != null) {
                try {
                    while (sc.moveToNext()) {
                        JSONObject so = new JSONObject();
                        so.put("screen", sc.getString(0));
                        so.put("app_label", sc.getString(1));
                        so.put("detected", sc.getString(2));
                        so.put("elements", sc.getInt(3));
                        so.put("visits", sc.getInt(4));
                        screens.put(so);
                    }
                } finally {
                    sc.close();
                }
            }
            root.put("learned_screens", screens);

            JSONArray transitions = new JSONArray();
            Cursor tc = db.rawQuery("SELECT from_screen, action_name, target_label, to_pkg, to_screen, hit_count "
                    + "FROM " + TABLE_TRANSITIONS + " WHERE pkg=? ORDER BY hit_count DESC, last_seen_ms DESC LIMIT 40",
                    new String[]{resolvedPkg});
            if (tc != null) {
                try {
                    while (tc.moveToNext()) {
                        JSONObject to = new JSONObject();
                        to.put("from", tc.getString(0));
                        to.put("action", tc.getString(1));
                        to.put("target", tc.getString(2));
                        to.put("to_pkg", tc.getString(3));
                        to.put("to_screen", tc.getString(4));
                        to.put("hits", tc.getInt(5));
                        transitions.put(to);
                    }
                } finally {
                    tc.close();
                }
            }
            root.put("learned_transitions", transitions);

            JSONArray elements = new JSONArray();
            Cursor ec = db.rawQuery("SELECT screen_key, type, text_val, desc_val, view_id, bounds, cx, cy, flags, seen_count "
                    + "FROM " + TABLE_ELEMENTS + " WHERE pkg=? ORDER BY seen_count DESC, last_seen_ms DESC LIMIT ?",
                    new String[]{resolvedPkg, String.valueOf(elLimit)});
            if (ec != null) {
                try {
                    while (ec.moveToNext()) {
                        JSONObject eo = new JSONObject();
                        eo.put("screen", ec.getString(0));
                        eo.put("type", ec.getString(1));
                        if (!TextUtils.isEmpty(ec.getString(2))) eo.put("text", ec.getString(2));
                        if (!TextUtils.isEmpty(ec.getString(3))) eo.put("desc", ec.getString(3));
                        if (!TextUtils.isEmpty(ec.getString(4))) eo.put("id", ec.getString(4));
                        eo.put("bounds", ec.getString(5));
                        eo.put("cx", ec.getInt(6));
                        eo.put("cy", ec.getInt(7));
                        eo.put("flags", ec.getString(8));
                        eo.put("seen", ec.getInt(9));
                        elements.put(eo);
                    }
                } finally {
                    ec.close();
                }
            }
            root.put("learned_elements", elements);

            JSONArray notes = new JSONArray();
            Cursor nc = db.rawQuery("SELECT screen_key, note FROM " + TABLE_NOTES
                    + " WHERE pkg=? ORDER BY updated_ms DESC LIMIT 25", new String[]{resolvedPkg});
            if (nc != null) {
                try {
                    while (nc.moveToNext()) {
                        JSONObject no = new JSONObject();
                        if (!TextUtils.isEmpty(nc.getString(0))) no.put("screen", nc.getString(0));
                        no.put("note", nc.getString(1));
                        notes.put(no);
                    }
                } finally {
                    nc.close();
                }
            }
            root.put("saved_notes", notes);
            root.put("status", "ok");
        } catch (Exception e) {
            try {
                root.put("status", "error");
                root.put("message", e.getMessage());
            } catch (Exception ignored) {}
        }
        return root.toString();
    }

    public synchronized String forgetApp(String pkg) {
        String p = safe(pkg);
        if (p.isEmpty()) return "{\"status\":\"error\",\"message\":\"Package name required.\"}";
        try {
            SQLiteDatabase db = getWritableDatabase();
            db.delete(TABLE_SCREENS, "pkg=?", new String[]{p});
            db.delete(TABLE_ELEMENTS, "pkg=?", new String[]{p});
            db.delete(TABLE_TRANSITIONS, "pkg=?", new String[]{p});
            db.delete(TABLE_NOTES, "pkg=?", new String[]{p});
            return "{\"status\":\"ok\",\"message\":\"Forgot UI memory for " + p + "\"}";
        } catch (Exception e) {
            return "{\"status\":\"error\",\"message\":\"" + safe(e.getMessage()).replace("\"", "'") + "\"}";
        }
    }

    public static String getBuiltInAppUiGuide(String query) {
        String q = query != null ? query.toLowerCase(Locale.ROOT) : "";

        if (q.contains("mt") || q.contains("bin.mt.plus")) {
            return "MT MANAGER (bin.mt.plus) DETAILED UI MAP:\n"
                    + "- Dual-panel file manager: LEFT pane and RIGHT pane show independent folders. Active pane has highlighted path bar at top.\n"
                    + "- Top toolbar: Hamburger menu (left: Extract APK, Bookmark, Terminal, Settings, Text Editor, Tools), Search icon, Refresh, Sort, More (three dots).\n"
                    + "- Bottom toolbar: Plus/Add (+, new file/folder), Sync panes, Home/Bookmark, Select/Filter, Terminal/Compare.\n"
                    + "- Long-press any file/APK/folder -> context menu: Copy, Move, Rename, Delete, Properties, Permissions, Compress, View (for APK: opens APK archive to inspect classes.dex, AndroidManifest.xml, resources.arsc, res/, assets/), Function (Sign APK, Kill Signature, Clone/Duplicate APK, Decompile, Dex Editor Plus, ARSC Editor, XML Editor).\n"
                    + "- Cloning/Duplicating an APK: Long-press APK or tap APK -> Function -> APK Clone (change package name & app name) OR copy project files via code_files(action='copy_path').\n"
                    + "- Text/Code Editor: ALWAYS use screen_vision(action='capture_now') to read visual editor contents, line numbers & syntax errors because MT Manager uses a custom canvas editor! For project source files on storage, prefer code_files(read_file/write_file/patch_file) for 100% exact edits, then verify in MT Manager.";
        }

        if (q.contains("sketchware") || q.contains("com.besome.sketch") || q.contains("pro.sketchware")) {
            return "SKETCHWARE PRO DETAILED UI MAP:\n"
                    + "- Main Projects List: Bottom-right floating '+' button creates a NEW project (dialog asks App Name, Package Name, Project Name, Color Palette, Create App). Each project card shows icon, name, package, version, ID, and expand chevron/three-dot menu (Settings, Backup .swb, Export, Restore, Delete).\n"
                    + "- Inside a Project Editor: Top bar = Back, Project/Activity dropdown (e.g., main.xml / MainActivity.java), Undo, Redo, More (three dots -> View Source Code, Java Manager, Library, Local Library, AndroidManifest, AppCompat, ProGuard, Resource Manager, Image, Sound, Font, Permission, StringFog).\n"
                    + "- Three main tabs: VIEW (drag-and-drop XML layout palette on left, phone preview canvas in center, Properties panel at bottom when a widget is selected: width/height, padding, margin, gravity, background, text, textSize, textColor, id, convert/inject), EVENT (onCreate, widget onClick, Activity events, More Blocks), COMPONENT (Intent, SharedPreferences, Calendar, Vibrator, Timer, RequestNetwork, Firebase, MediaPlayer, Dialog, File, etc.).\n"
                    + "- Bottom bar: Run button (bottom-right) compiles APK with AAPT2/ECJ/D8/Sign; shows compile log dialog if errors occur — capture screenshot with screen_vision(capture_now) to read exact line errors and fix them!\n"
                    + "- Direct storage path: /storage/emulated/0/.sketchware/mysc/list/ (project metadata) & /storage/emulated/0/.sketchware/data/<project_id>/ (files/java, files/resource, view, logic, library). Prefer code_files(list_sketchware_projects) to inspect exact IDs & paths, combine direct file editing with visual Sketchware Pro verification & Run.";
        }

        if (q.contains("whatsapp")) {
            return "WHATSAPP UI MAP: Top-right has Camera, Search (search_button), and Three-dot Menu (More options -> New group, Linked devices, Settings). Bottom nav has Chats, Updates (Status/Channels), Communities, Calls. Inside a chat: Top bar has Back, Contact Name, Video Call, Voice Call, More options. Bottom has Emoji, Message box (id: entry), Attach (paperclip), Camera, Mic/Send (id: send).";
        }
        if (q.contains("chrome")) {
            return "CHROME UI MAP: Top has Home icon, Address/Search bar (id: url_bar / search_box_text), New Tab (+), Tab Switcher (square with number), Three-dot Menu (More options -> New tab, New incognito tab, History, Downloads, Bookmarks, Settings, Find in page, Desktop site). Settings contains Privacy and security, Search engine, Site settings, Passwords, Downloads, Theme.";
        }
        if (q.contains("youtube") || q.contains("music")) {
            return "YOUTUBE UI MAP: Top-right has Cast, Notifications, Search icon (search_button -> search_edit_text). Bottom nav has Home, Shorts, Create (+), Subscriptions, You (History, Playlists, Downloads, Settings). To change/pause/skip a playing song: use control_media tool (pause, play, next, prev, stop) or play_youtube_music for a new song.";
        }
        if (q.contains("settings")) {
            return "ANDROID SETTINGS UI MAP: Top has Search Settings bar (search_src_text). Main sections: Network & internet (Wi-Fi, Mobile data, Airplane, Hotspot), Connected devices (Bluetooth), Apps, Notifications, Battery, Storage, Sound & vibration, Display (Brightness, Auto-rotate, Dark theme), Security & privacy, Location, Accessibility, System.";
        }
        return "GENERAL APP UI MAP: Call read_screen (with full bounds & multi-window) AND screen_vision(action='capture_now') for visual icons or custom editors. Use ui_memory(action='get_app_memory') to check previously memorized buttons/transitions and ui_memory(action='save_note') to memorize new discoveries.";
    }
}
