package com.ai.app.my;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.Settings;
import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Direct File-System & Coding Toolkit for Sketchware Pro & MT Manager workflows.
 *
 * Allows Liya Baby to read, write, patch, search, duplicate/clone, and inspect
 * real project files on storage (/storage/emulated/0/.sketchware/, /MT2/, etc.)
 * with automatic .bak safety backups before overwriting existing files.
 * Sketchware Pro compatible (Java 7/8, zero lambdas).
 */
public class LiyaCodeFileTools {

    private static final int MAX_READ_BYTES = 240000;
    private static final int MAX_DIR_ITEMS = 120;
    private static final int MAX_FIND_RESULTS = 80;

    public static boolean hasAllFilesAccess() {
        if (Build.VERSION.SDK_INT >= 30) {
            return Environment.isExternalStorageManager();
        }
        return true;
    }

    public static void openAllFilesAccessSettings(Context ctx) {
        if (ctx == null) return;
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                Intent i = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
                i.setData(Uri.parse("package:" + ctx.getPackageName()));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
            }
        } catch (Exception e) {
            try {
                if (Build.VERSION.SDK_INT >= 30) {
                    Intent i = new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    ctx.startActivity(i);
                }
            } catch (Exception ignored) {}
        }
    }

    public static String execute(Context ctx, String action, String path, String content,
                                 String targetOrDest, String replacement, int startLine,
                                 int endLine, boolean useRegex) {
        String a = action != null ? action.trim().toLowerCase(Locale.ROOT) : "";
        if ("check_storage".equals(a) || "storage_status".equals(a)) {
            return checkStorageStatus(ctx);
        }
        if ("open_storage_permission".equals(a)) {
            openAllFilesAccessSettings(ctx);
            return "{\"status\":\"opened_settings\",\"message\":\"All Files Access settings opened. Enable it for Liya Baby.\"}";
        }
        if (!hasAllFilesAccess()) {
            return "{\"status\":\"permission_needed\",\"message\":\"All Files Access (MANAGE_EXTERNAL_STORAGE) is not enabled. Call code_files(action='open_storage_permission') or enable it in Settings.\"}";
        }

        try {
            if ("list_sketchware_projects".equals(a) || "sketchware_projects".equals(a)) {
                return listSketchwareProjects();
            }
            if ("list_dir".equals(a) || "ls".equals(a)) {
                return listDir(resolvePath(path));
            }
            if ("find_files".equals(a) || "search_files".equals(a)) {
                return findFiles(resolvePath(path), !TextUtils.isEmpty(targetOrDest) ? targetOrDest : content);
            }
            if ("file_info".equals(a) || "stat".equals(a)) {
                return fileInfo(resolvePath(path));
            }
            if ("read_file".equals(a) || "read".equals(a)) {
                return readFile(resolvePath(path), startLine, endLine);
            }
            if ("write_file".equals(a) || "write".equals(a)) {
                return writeFile(resolvePath(path), content != null ? content : "", false);
            }
            if ("append_file".equals(a) || "append".equals(a)) {
                return writeFile(resolvePath(path), content != null ? content : "", true);
            }
            if ("patch_file".equals(a) || "replace_text".equals(a)) {
                return patchFile(resolvePath(path), targetOrDest, replacement != null ? replacement : "", useRegex);
            }
            if ("copy_path".equals(a) || "duplicate".equals(a) || "clone_path".equals(a)) {
                return copyPath(resolvePath(path), resolvePath(targetOrDest));
            }
            if ("move_rename".equals(a) || "move".equals(a) || "rename".equals(a)) {
                return moveOrRename(resolvePath(path), resolvePath(targetOrDest));
            }
            if ("mkdir".equals(a) || "create_dir".equals(a)) {
                File f = resolvePath(path);
                boolean ok = f.exists() || f.mkdirs();
                return new JSONObject().put("status", ok ? "ok" : "error").put("path", f.getAbsolutePath()).toString();
            }
            if ("delete_path".equals(a) || "delete".equals(a)) {
                return deletePath(resolvePath(path));
            }
            return "{\"status\":\"error\",\"message\":\"Unknown code_files action: " + safeJson(a) + "\"}";
        } catch (Exception e) {
            return "{\"status\":\"error\",\"message\":\"" + safeJson(e.getMessage()) + "\"}";
        }
    }

    private static String checkStorageStatus(Context ctx) {
        try {
            File ext = Environment.getExternalStorageDirectory();
            File swDir = new File(ext, ".sketchware");
            File mtDir = new File(ext, "MT2");
            JSONObject root = new JSONObject();
            root.put("status", "ok");
            root.put("all_files_access", hasAllFilesAccess());
            root.put("storage_root", ext.getAbsolutePath());
            root.put("sketchware_dir_exists", swDir.exists());
            root.put("sketchware_path", swDir.getAbsolutePath());
            root.put("mt_manager_dir_exists", mtDir.exists());
            root.put("mt_manager_path", mtDir.getAbsolutePath());
            return root.toString();
        } catch (Exception e) {
            return "{\"status\":\"error\",\"message\":\"" + safeJson(e.getMessage()) + "\"}";
        }
    }

    private static File resolvePath(String raw) {
        File ext = Environment.getExternalStorageDirectory();
        String p = raw != null ? raw.trim() : "";
        if (p.isEmpty() || "root".equalsIgnoreCase(p) || "storage".equalsIgnoreCase(p)) {
            return ext;
        }
        String low = p.toLowerCase(Locale.ROOT);
        if (low.equals("sketchware") || low.equals(".sketchware")) {
            return new File(ext, ".sketchware");
        }
        if (low.startsWith("sketchware/")) {
            return new File(ext, ".sketchware/" + p.substring("sketchware/".length()));
        }
        if (low.equals("mysc")) {
            return new File(ext, ".sketchware/mysc");
        }
        if (low.equals("mt2") || low.equals("mt")) {
            return new File(ext, "MT2");
        }
        if (low.startsWith("mt2/")) {
            return new File(ext, "MT2/" + p.substring("mt2/".length()));
        }
        if (low.equals("downloads") || low.equals("download")) {
            return new File(ext, "Download");
        }
        if (p.startsWith("/")) {
            return new File(p);
        }
        return new File(ext, p);
    }

    private static boolean isProtectedRoot(File f) {
        if (f == null) return true;
        try {
            String abs = f.getCanonicalPath();
            String ext = Environment.getExternalStorageDirectory().getCanonicalPath();
            return "/".equals(abs) || abs.equals(ext) || "/storage".equals(abs)
                    || "/storage/emulated".equals(abs) || "/system".equals(abs)
                    || "/data".equals(abs) || abs.equals(ext + "/.sketchware");
        } catch (Exception e) {
            return true;
        }
    }

    private static String listDir(File dir) throws Exception {
        JSONObject root = new JSONObject();
        if (!dir.exists()) {
            return root.put("status", "not_found").put("path", dir.getAbsolutePath()).toString();
        }
        if (!dir.isDirectory()) {
            return fileInfo(dir);
        }
        File[] list = dir.listFiles();
        if (list == null) {
            return root.put("status", "error").put("message", "Cannot read directory: " + dir.getAbsolutePath()).toString();
        }
        Arrays.sort(list, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                if (a.isDirectory() && !b.isDirectory()) return -1;
                if (!a.isDirectory() && b.isDirectory()) return 1;
                return a.getName().compareToIgnoreCase(b.getName());
            }
        });

        JSONArray items = new JSONArray();
        int count = Math.min(list.length, MAX_DIR_ITEMS);
        for (int i = 0; i < count; i++) {
            File f = list[i];
            JSONObject o = new JSONObject();
            o.put("name", f.getName());
            o.put("is_dir", f.isDirectory());
            if (!f.isDirectory()) o.put("size", f.length());
            items.put(o);
        }
        root.put("status", "ok");
        root.put("path", dir.getAbsolutePath());
        root.put("total", list.length);
        root.put("truncated", list.length > MAX_DIR_ITEMS);
        root.put("items", items);
        return root.toString();
    }

    private static String findFiles(File baseDir, String nameQuery) throws Exception {
        JSONObject root = new JSONObject();
        JSONArray matches = new JSONArray();
        String q = nameQuery != null ? nameQuery.trim().toLowerCase(Locale.ROOT) : "";
        if (!baseDir.exists() || !baseDir.isDirectory()) {
            return root.put("status", "not_found").put("path", baseDir.getAbsolutePath()).toString();
        }
        searchRecursive(baseDir, q, matches, 0);
        root.put("status", "ok");
        root.put("base", baseDir.getAbsolutePath());
        root.put("query", q);
        root.put("count", matches.length());
        root.put("matches", matches);
        return root.toString();
    }

    private static void searchRecursive(File dir, String lowerQuery, JSONArray out, int depth) {
        if (depth > 6 || out.length() >= MAX_FIND_RESULTS) return;
        File[] list = dir.listFiles();
        if (list == null) return;
        for (int i = 0; i < list.length && out.length() < MAX_FIND_RESULTS; i++) {
            File f = list[i];
            String n = f.getName().toLowerCase(Locale.ROOT);
            if (lowerQuery.isEmpty() || n.contains(lowerQuery)) {
                try {
                    JSONObject o = new JSONObject();
                    o.put("path", f.getAbsolutePath());
                    o.put("is_dir", f.isDirectory());
                    if (!f.isDirectory()) o.put("size", f.length());
                    out.put(o);
                } catch (Exception ignored) {}
            }
            if (f.isDirectory() && !n.equals(".git") && !n.equals("node_modules")) {
                searchRecursive(f, lowerQuery, out, depth + 1);
            }
        }
    }

    private static String fileInfo(File f) throws Exception {
        JSONObject o = new JSONObject();
        o.put("status", f.exists() ? "ok" : "not_found");
        o.put("path", f.getAbsolutePath());
        o.put("exists", f.exists());
        o.put("is_dir", f.isDirectory());
        o.put("size", f.exists() ? f.length() : 0);
        o.put("last_modified_ms", f.exists() ? f.lastModified() : 0);
        return o.toString();
    }

    private static String readFile(File f, int startLine, int endLine) throws Exception {
        JSONObject root = new JSONObject();
        if (!f.exists() || !f.isFile()) {
            return root.put("status", "not_found").put("path", f.getAbsolutePath()).toString();
        }
        int sLine = startLine > 0 ? startLine : 1;
        int eLine = endLine > 0 ? Math.max(sLine, endLine) : (sLine + 249);

        StringBuilder sb = new StringBuilder();
        int totalLines = 0;
        int returnedLines = 0;
        BufferedReader br = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8));
        try {
            String line;
            while ((line = br.readLine()) != null) {
                totalLines++;
                if (totalLines >= sLine && totalLines <= eLine && sb.length() < MAX_READ_BYTES) {
                    sb.append(totalLines).append(": ").append(line).append("\n");
                    returnedLines++;
                }
            }
        } finally {
            br.close();
        }
        root.put("status", "ok");
        root.put("path", f.getAbsolutePath());
        root.put("total_lines", totalLines);
        root.put("start_line", sLine);
        root.put("returned_lines", returnedLines);
        root.put("size", f.length());
        root.put("content", sb.toString());
        return root.toString();
    }

    private static void createBackupIfExists(File f) {
        if (!f.exists() || !f.isFile() || f.length() > 5 * 1024 * 1024) return;
        try {
            File bak = new File(f.getAbsolutePath() + ".bak");
            copyFileBinary(f, bak);
        } catch (Exception ignored) {}
    }

    private static String writeFile(File f, String content, boolean append) throws Exception {
        File parent = f.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        if (!append && f.exists()) {
            createBackupIfExists(f);
        }
        OutputStreamWriter w = new OutputStreamWriter(new FileOutputStream(f, append), StandardCharsets.UTF_8);
        try {
            w.write(content);
            w.flush();
        } finally {
            w.close();
        }
        return new JSONObject()
                .put("status", "ok")
                .put("path", f.getAbsolutePath())
                .put("mode", append ? "append" : "write")
                .put("bytes", f.length())
                .toString();
    }

    private static String patchFile(File f, String target, String replacement, boolean useRegex) throws Exception {
        if (!f.exists() || !f.isFile()) {
            return new JSONObject().put("status", "not_found").put("path", f.getAbsolutePath()).toString();
        }
        if (TextUtils.isEmpty(target)) {
            return new JSONObject().put("status", "error").put("message", "target text to replace is required").toString();
        }
        if (f.length() > 2 * 1024 * 1024) {
            return new JSONObject().put("status", "error").put("message", "File too large (>2MB) for in-memory patch").toString();
        }

        String raw = readRawUtf8(f);
        String updated;
        int replacements = 0;
        if (useRegex) {
            Pattern p = Pattern.compile(target, Pattern.DOTALL);
            java.util.regex.Matcher m = p.matcher(raw);
            StringBuffer sb = new StringBuffer();
            while (m.find()) {
                replacements++;
                m.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(replacement));
            }
            m.appendTail(sb);
            updated = sb.toString();
        } else {
            int idx = 0;
            while ((idx = raw.indexOf(target, idx)) != -1) {
                replacements++;
                idx += target.length();
            }
            updated = raw.replace(target, replacement);
        }

        if (replacements == 0) {
            return new JSONObject()
                    .put("status", "no_match")
                    .put("path", f.getAbsolutePath())
                    .put("message", "Target snippet not found in file.")
                    .toString();
        }
        createBackupIfExists(f);
        OutputStreamWriter w = new OutputStreamWriter(new FileOutputStream(f, false), StandardCharsets.UTF_8);
        try {
            w.write(updated);
            w.flush();
        } finally {
            w.close();
        }
        return new JSONObject()
                .put("status", "ok")
                .put("path", f.getAbsolutePath())
                .put("replacements", replacements)
                .put("backup", f.getAbsolutePath() + ".bak")
                .toString();
    }

    private static String copyPath(File src, File dst) throws Exception {
        if (!src.exists()) {
            return new JSONObject().put("status", "not_found").put("path", src.getAbsolutePath()).toString();
        }
        if (dst == null) {
            return new JSONObject().put("status", "error").put("message", "Destination path required").toString();
        }
        if (src.isDirectory()) {
            copyDirRecursive(src, dst);
        } else {
            if (dst.getParentFile() != null && !dst.getParentFile().exists()) {
                dst.getParentFile().mkdirs();
            }
            copyFileBinary(src, dst);
        }
        return new JSONObject()
                .put("status", "ok")
                .put("from", src.getAbsolutePath())
                .put("to", dst.getAbsolutePath())
                .toString();
    }

    private static void copyDirRecursive(File src, File dst) throws Exception {
        if (!dst.exists()) dst.mkdirs();
        File[] children = src.listFiles();
        if (children == null) return;
        for (File c : children) {
            File target = new File(dst, c.getName());
            if (c.isDirectory()) copyDirRecursive(c, target);
            else copyFileBinary(c, target);
        }
    }

    private static void copyFileBinary(File src, File dst) throws Exception {
        FileInputStream in = new FileInputStream(src);
        FileOutputStream out = new FileOutputStream(dst);
        try {
            byte[] buf = new byte[16384];
            int len;
            while ((len = in.read(buf)) > 0) {
                out.write(buf, 0, len);
            }
            out.flush();
        } finally {
            try { in.close(); } catch (Exception ignored) {}
            try { out.close(); } catch (Exception ignored) {}
        }
    }

    private static String moveOrRename(File src, File dst) throws Exception {
        if (!src.exists()) {
            return new JSONObject().put("status", "not_found").put("path", src.getAbsolutePath()).toString();
        }
        if (isProtectedRoot(src)) {
            return new JSONObject().put("status", "blocked").put("message", "Cannot move protected root directory").toString();
        }
        if (dst.getParentFile() != null && !dst.getParentFile().exists()) {
            dst.getParentFile().mkdirs();
        }
        boolean ok = src.renameTo(dst);
        if (!ok) {
            copyPath(src, dst);
            deleteRecursive(src);
            ok = dst.exists();
        }
        return new JSONObject()
                .put("status", ok ? "ok" : "error")
                .put("from", src.getAbsolutePath())
                .put("to", dst.getAbsolutePath())
                .toString();
    }

    private static String deletePath(File f) throws Exception {
        if (!f.exists()) {
            return new JSONObject().put("status", "not_found").put("path", f.getAbsolutePath()).toString();
        }
        if (isProtectedRoot(f)) {
            return new JSONObject().put("status", "blocked").put("message", "Refusing to delete protected root directory").toString();
        }
        boolean ok = deleteRecursive(f);
        return new JSONObject()
                .put("status", ok ? "ok" : "error")
                .put("deleted", f.getAbsolutePath())
                .toString();
    }

    private static boolean deleteRecursive(File f) {
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) {
                for (File c : children) deleteRecursive(c);
            }
        }
        return f.delete();
    }

    private static String listSketchwareProjects() throws Exception {
        File ext = Environment.getExternalStorageDirectory();
        File listDir = new File(ext, ".sketchware/mysc/list");
        File dataDir = new File(ext, ".sketchware/data");
        JSONObject root = new JSONObject();
        JSONArray projects = new JSONArray();

        if (!listDir.exists() || !listDir.isDirectory()) {
            return root.put("status", "not_found")
                    .put("message", "Sketchware Pro project folder not found at " + listDir.getAbsolutePath())
                    .toString();
        }

        File[] dirs = listDir.listFiles();
        if (dirs != null) {
            Arrays.sort(dirs, new Comparator<File>() {
                @Override
                public int compare(File a, File b) {
                    return Long.compare(b.lastModified(), a.lastModified());
                }
            });
            for (int i = 0; i < dirs.length && i < 60; i++) {
                File pDir = dirs[i];
                if (!pDir.isDirectory()) continue;
                String id = pDir.getName();
                JSONObject po = new JSONObject();
                po.put("id", id);
                po.put("list_path", pDir.getAbsolutePath());
                po.put("data_path", new File(dataDir, id).getAbsolutePath());
                File projFile = new File(pDir, "project");
                if (projFile.exists()) {
                    po.put("has_project_meta", true);
                    po.put("meta_size", projFile.length());
                }
                File customJava = new File(dataDir, id + "/files/java");
                File customRes = new File(dataDir, id + "/files/resource");
                po.put("has_custom_java", customJava.exists());
                po.put("has_custom_res", customRes.exists());
                projects.put(po);
            }
        }
        root.put("status", "ok");
        root.put("count", projects.length());
        root.put("projects", projects);
        return root.toString();
    }

    private static String readRawUtf8(File f) throws Exception {
        StringBuilder sb = new StringBuilder();
        BufferedReader br = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8));
        try {
            char[] buf = new char[8192];
            int n;
            while ((n = br.read(buf)) > 0) {
                sb.append(buf, 0, n);
            }
        } finally {
            br.close();
        }
        return sb.toString();
    }

    private static String safeJson(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "'").replace("\n", " ").replace("\r", " ");
    }
}
