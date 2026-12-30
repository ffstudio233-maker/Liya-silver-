package com.ai.app.my;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;

/**
 * Persistent Autonomous Task Checkpoint & Quiet Worker Engine for Liya Baby.
 *
 * Designed for long-running multi-step coding jobs (e.g., creating an entire app in
 * Sketchware Pro or cloning/patching an APK in MT Manager over minutes or hours).
 * Saves goal, ordered steps, statuses, notes, and quiet-mode flag to SharedPreferences
 * so even if Gemini Live WebSocket drops/reconnects, Liya automatically resumes from
 * the exact active step without losing track or babbling.
 * Sketchware Pro compatible (Java 7/8, zero lambdas).
 */
public class LiyaTaskEngine {

    private static final String PREFS_TASK = "liya_autonomous_task_prefs";
    private static final String KEY_STATE_JSON = "active_task_json";

    public static synchronized JSONObject loadState(Context ctx) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS_TASK, Context.MODE_PRIVATE);
            String raw = sp.getString(KEY_STATE_JSON, "");
            if (!TextUtils.isEmpty(raw)) {
                return new JSONObject(raw);
            }
        } catch (Exception ignored) {}
        return new JSONObject();
    }

    private static synchronized void saveState(Context ctx, JSONObject state) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS_TASK, Context.MODE_PRIVATE);
            sp.edit().putString(KEY_STATE_JSON, state.toString()).apply();
        } catch (Exception ignored) {}
    }

    public static synchronized boolean hasActiveRunningTask(Context ctx) {
        if (ctx == null) return false;
        JSONObject s = loadState(ctx);
        return "running".equalsIgnoreCase(s.optString("status", ""));
    }

    public static synchronized boolean isQuietModeActive(Context ctx) {
        if (ctx == null) return false;
        JSONObject s = loadState(ctx);
        return "running".equalsIgnoreCase(s.optString("status", "")) && s.optBoolean("quiet_mode", true);
    }

    public static synchronized String execute(Context ctx, String action, String goal,
                                               String stepsPipeOrJson, int stepIndex,
                                               String stepStatus, String note, boolean quietMode) {
        if (ctx == null) return "{\"status\":\"error\",\"message\":\"Context unavailable\"}";
        String a = action != null ? action.trim().toLowerCase(Locale.ROOT) : "get_status";
        try {
            if ("start_task".equals(a) || "start".equals(a)) {
                JSONObject st = new JSONObject();
                st.put("goal", goal != null ? goal.trim() : "");
                st.put("status", "running");
                st.put("quiet_mode", quietMode);
                st.put("started_ms", System.currentTimeMillis());
                st.put("updated_ms", System.currentTimeMillis());
                st.put("current_step", 1);
                st.put("last_note", note != null ? note.trim() : "");
                st.put("steps", parseStepsArray(stepsPipeOrJson));
                saveState(ctx, st);
                return st.toString();
            }

            if ("get_status".equals(a) || "status".equals(a)) {
                JSONObject st = loadState(ctx);
                if (st.length() == 0) {
                    return "{\"status\":\"idle\",\"message\":\"No active autonomous task.\"}";
                }
                long started = st.optLong("started_ms", 0L);
                if (started > 0L) {
                    st.put("elapsed_sec", Math.max(0L, (System.currentTimeMillis() - started) / 1000L));
                }
                return st.toString();
            }

            JSONObject st = loadState(ctx);
            if (st.length() == 0) {
                return "{\"status\":\"idle\",\"message\":\"No active task. Call start_task first.\"}";
            }

            if ("update_step".equals(a) || "checkpoint".equals(a)) {
                JSONArray steps = st.optJSONArray("steps");
                if (steps == null) {
                    steps = new JSONArray();
                    st.put("steps", steps);
                }
                int idx = stepIndex - 1;
                if (idx >= 0 && idx < steps.length()) {
                    JSONObject item = steps.getJSONObject(idx);
                    if (!TextUtils.isEmpty(stepStatus)) item.put("status", stepStatus.trim().toLowerCase(Locale.ROOT));
                    if (!TextUtils.isEmpty(note)) item.put("note", note.trim());
                    st.put("current_step", stepIndex);
                } else if (!TextUtils.isEmpty(note)) {
                    st.put("last_note", note.trim());
                }
                if (!TextUtils.isEmpty(note)) {
                    st.put("last_note", note.trim());
                }
                st.put("updated_ms", System.currentTimeMillis());
                saveState(ctx, st);
                return st.toString();
            }

            if ("add_step".equals(a)) {
                JSONArray steps = st.optJSONArray("steps");
                if (steps == null) {
                    steps = new JSONArray();
                    st.put("steps", steps);
                }
                JSONObject newStep = new JSONObject();
                newStep.put("id", steps.length() + 1);
                newStep.put("title", !TextUtils.isEmpty(goal) ? goal.trim() : (!TextUtils.isEmpty(note) ? note.trim() : "Step"));
                newStep.put("status", "pending");
                steps.put(newStep);
                st.put("updated_ms", System.currentTimeMillis());
                saveState(ctx, st);
                return st.toString();
            }

            if ("set_quiet_mode".equals(a)) {
                st.put("quiet_mode", quietMode);
                st.put("updated_ms", System.currentTimeMillis());
                saveState(ctx, st);
                return st.toString();
            }

            if ("pause_task".equals(a) || "pause".equals(a)) {
                st.put("status", "paused");
                if (!TextUtils.isEmpty(note)) st.put("last_note", note.trim());
                st.put("updated_ms", System.currentTimeMillis());
                saveState(ctx, st);
                return st.toString();
            }

            if ("resume_task".equals(a) || "resume".equals(a)) {
                st.put("status", "running");
                st.put("updated_ms", System.currentTimeMillis());
                saveState(ctx, st);
                return st.toString();
            }

            if ("finish_task".equals(a) || "complete".equals(a) || "clear".equals(a)) {
                st.put("status", "completed");
                if (!TextUtils.isEmpty(note)) st.put("last_note", note.trim());
                st.put("updated_ms", System.currentTimeMillis());
                saveState(ctx, st);
                return st.toString();
            }

            return "{\"status\":\"error\",\"message\":\"Unknown task_manager action: " + a + "\"}";
        } catch (Exception e) {
            return "{\"status\":\"error\",\"message\":\"" + (e.getMessage() != null ? e.getMessage().replace("\"", "'") : "error") + "\"}";
        }
    }

    private static JSONArray parseStepsArray(String raw) {
        JSONArray out = new JSONArray();
        if (raw == null || raw.trim().isEmpty()) return out;
        String trimmed = raw.trim();
        try {
            if (trimmed.startsWith("[")) {
                JSONArray src = new JSONArray(trimmed);
                for (int i = 0; i < src.length(); i++) {
                    JSONObject o = new JSONObject();
                    o.put("id", i + 1);
                    o.put("title", src.optString(i, "Step " + (i + 1)));
                    o.put("status", i == 0 ? "in_progress" : "pending");
                    out.put(o);
                }
                return out;
            }
        } catch (Exception ignored) {}

        String[] parts = trimmed.split("\\|");
        int idx = 1;
        for (String p : parts) {
            String t = p != null ? p.trim() : "";
            if (t.isEmpty()) continue;
            try {
                JSONObject o = new JSONObject();
                o.put("id", idx);
                o.put("title", t);
                o.put("status", idx == 1 ? "in_progress" : "pending");
                out.put(o);
                idx++;
            } catch (Exception ignored) {}
        }
        return out;
    }

    public static String buildResumePrompt(Context ctx) {
        if (!hasActiveRunningTask(ctx)) return "";
        JSONObject st = loadState(ctx);
        StringBuilder sb = new StringBuilder();
        sb.append("[AUTONOMOUS TASK ACTIVE — RESUME SILENTLY FROM EXACT CHECKPOINT]\n");
        sb.append("Goal: ").append(st.optString("goal", "")).append("\n");
        sb.append("Current Step: ").append(st.optInt("current_step", 1)).append("\n");
        if (!TextUtils.isEmpty(st.optString("last_note", ""))) {
            sb.append("Last Note: ").append(st.optString("last_note", "")).append("\n");
        }
        JSONArray steps = st.optJSONArray("steps");
        if (steps != null && steps.length() > 0) {
            sb.append("Steps:\n");
            for (int i = 0; i < steps.length(); i++) {
                JSONObject s = steps.optJSONObject(i);
                if (s == null) continue;
                sb.append("  ").append(s.optInt("id", i + 1))
                        .append(". [").append(s.optString("status", "pending")).append("] ")
                        .append(s.optString("title", ""));
                String n = s.optString("note", "");
                if (!n.isEmpty()) sb.append(" — ").append(n);
                sb.append("\n");
            }
        }
        if (st.optBoolean("quiet_mode", true)) {
            sb.append("QUIET WORKER MODE: Keep speaking to an absolute minimum. Do NOT narrate every click or re-introduce yourself. Continue executing tools step-by-step using screen_vision + read_screen + code_files until the entire goal is finished.\n");
        }
        return sb.toString();
    }
}
