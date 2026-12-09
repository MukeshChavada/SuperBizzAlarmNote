using System.Text.Json;
using Microsoft.Data.Sqlite;
using SuperbizzAlarmNote.Core.Models;
using SuperbizzAlarmNote.Core.Services;

namespace SuperbizzAlarmNote.Core.Storage;

public sealed record AppSettingsSnapshot(
    long FirstLaunchUnixMs,
    bool IsProSubscribed,
    int DailyShiftDateInt,
    int DailyShiftMinutes,
    int DefaultSnoozeMinutes,
    bool RecordingSafeMode,
    bool EndOfDayReviewEnabled,
    int EndOfDayHour,
    int EndOfDayMinute,
    bool TemplatesSeeded
);

/// <summary>
/// Self-contained SQLite repository for Windows Desktop storing tasks, tickmark logs,
/// reusable routine templates, trial timestamps, and Microsoft Store license cache.
/// </summary>
public sealed class AppDatabase
{
    private readonly string _connectionString;
    private static readonly JsonSerializerOptions JsonOptions = new()
    {
        PropertyNamingPolicy = JsonNamingPolicy.CamelCase,
        WriteIndented = true
    };

    public AppDatabase(string dbFilePath)
    {
        var dir = Path.GetDirectoryName(dbFilePath);
        if (!string.IsNullOrWhiteSpace(dir))
        {
            Directory.CreateDirectory(dir);
        }
        _connectionString = new SqliteConnectionStringBuilder
        {
            DataSource = dbFilePath,
            Mode = SqliteOpenMode.ReadWriteCreate
        }.ToString();
        InitializeSchema();
    }

    public static string DefaultDatabasePath()
    {
        var root = Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
            "SuperbizzAlarmNote"
        );
        return Path.Combine(root, "superbizz_alarm_note.db");
    }

    private SqliteConnection OpenConnection()
    {
        var conn = new SqliteConnection(_connectionString);
        conn.Open();
        return conn;
    }

    private void InitializeSchema()
    {
        using var conn = OpenConnection();
        using var cmd = conn.CreateCommand();
        cmd.CommandText = """
            CREATE TABLE IF NOT EXISTS schedule_tasks (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                title TEXT NOT NULL,
                note TEXT NOT NULL DEFAULT '',
                checklist_json TEXT NOT NULL DEFAULT '[]',
                category TEXT NOT NULL DEFAULT 'Work',
                hour INTEGER NOT NULL,
                minute INTEGER NOT NULL,
                duration_minutes INTEGER NOT NULL DEFAULT 30,
                pre_alert_minutes INTEGER NOT NULL DEFAULT 0,
                repeat_rule TEXT NOT NULL DEFAULT 'Daily',
                custom_days_mask INTEGER NOT NULL DEFAULT 127,
                one_time_date_int INTEGER NULL,
                alert_mode TEXT NOT NULL DEFAULT 'SoundAndPopup',
                quick_link_url TEXT NOT NULL DEFAULT '',
                is_enabled INTEGER NOT NULL DEFAULT 1,
                created_at_unix_ms INTEGER NOT NULL
            );

            CREATE TABLE IF NOT EXISTS completion_logs (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                task_id INTEGER NOT NULL,
                task_title_snapshot TEXT NOT NULL,
                category_snapshot TEXT NOT NULL DEFAULT 'Work',
                date_int INTEGER NOT NULL,
                scheduled_hour INTEGER NOT NULL,
                scheduled_minute INTEGER NOT NULL,
                status TEXT NOT NULL DEFAULT 'Pending',
                completed_at_unix_ms INTEGER NULL,
                snooze_count INTEGER NOT NULL DEFAULT 0,
                checklist_snapshot_json TEXT NOT NULL DEFAULT '[]',
                UNIQUE(task_id, date_int)
            );

            CREATE TABLE IF NOT EXISTS routine_templates (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                description TEXT NOT NULL DEFAULT '',
                tasks_json TEXT NOT NULL DEFAULT '[]',
                created_at_unix_ms INTEGER NOT NULL
            );

            CREATE TABLE IF NOT EXISTS app_settings (
                key TEXT PRIMARY KEY,
                value TEXT NOT NULL
            );
            """;
        cmd.ExecuteNonQuery();

        EnsureDefaultSetting(conn, "first_launch_unix_ms", DateTimeOffset.UtcNow.ToUnixTimeMilliseconds().ToString());
        EnsureDefaultSetting(conn, "is_pro_subscribed", "false");
        EnsureDefaultSetting(conn, "daily_shift_date_int", "-1");
        EnsureDefaultSetting(conn, "daily_shift_minutes", "0");
        EnsureDefaultSetting(conn, "default_snooze_minutes", "10");
        EnsureDefaultSetting(conn, "recording_safe_mode", "false");
        EnsureDefaultSetting(conn, "eod_enabled", "true");
        EnsureDefaultSetting(conn, "eod_hour", "21");
        EnsureDefaultSetting(conn, "eod_minute", "0");
        EnsureDefaultSetting(conn, "templates_seeded", "false");
    }

    private static void EnsureDefaultSetting(SqliteConnection conn, string key, string value)
    {
        using var cmd = conn.CreateCommand();
        cmd.CommandText = "INSERT OR IGNORE INTO app_settings (key, value) VALUES ($k, $v)";
        cmd.Parameters.AddWithValue("$k", key);
        cmd.Parameters.AddWithValue("$v", value);
        cmd.ExecuteNonQuery();
    }

    public AppSettingsSnapshot GetSettings()
    {
        var map = new Dictionary<string, string>(StringComparer.Ordinal);
        using var conn = OpenConnection();
        using var cmd = conn.CreateCommand();
        cmd.CommandText = "SELECT key, value FROM app_settings";
        using var reader = cmd.ExecuteReader();
        while (reader.Read())
        {
            map[reader.GetString(0)] = reader.GetString(1);
        }

        long GetLong(string k, long fallback) => map.TryGetValue(k, out var s) && long.TryParse(s, out var v) ? v : fallback;
        int GetInt(string k, int fallback) => map.TryGetValue(k, out var s) && int.TryParse(s, out var v) ? v : fallback;
        bool GetBool(string k, bool fallback) => map.TryGetValue(k, out var s) && bool.TryParse(s, out var v) ? v : fallback;

        return new AppSettingsSnapshot(
            FirstLaunchUnixMs: GetLong("first_launch_unix_ms", DateTimeOffset.UtcNow.ToUnixTimeMilliseconds()),
            IsProSubscribed: GetBool("is_pro_subscribed", false),
            DailyShiftDateInt: GetInt("daily_shift_date_int", -1),
            DailyShiftMinutes: GetInt("daily_shift_minutes", 0),
            DefaultSnoozeMinutes: GetInt("default_snooze_minutes", 10),
            RecordingSafeMode: GetBool("recording_safe_mode", false),
            EndOfDayReviewEnabled: GetBool("eod_enabled", true),
            EndOfDayHour: GetInt("eod_hour", 21),
            EndOfDayMinute: GetInt("eod_minute", 0),
            TemplatesSeeded: GetBool("templates_seeded", false)
        );
    }

    public void SetSetting(string key, string value)
    {
        using var conn = OpenConnection();
        using var cmd = conn.CreateCommand();
        cmd.CommandText = "INSERT OR REPLACE INTO app_settings (key, value) VALUES ($k, $v)";
        cmd.Parameters.AddWithValue("$k", key);
        cmd.Parameters.AddWithValue("$v", value);
        cmd.ExecuteNonQuery();
    }

    public int GetTodayShiftMinutes(DateOnly? today = null)
    {
        var d = today ?? DateOnly.FromDateTime(DateTime.Now);
        var snap = GetSettings();
        return snap.DailyShiftDateInt == NextTriggerCalculator.ToDateInt(d) ? snap.DailyShiftMinutes : 0;
    }

    public int AddTodayShiftMinutes(int deltaMinutes, DateOnly? today = null)
    {
        var d = today ?? DateOnly.FromDateTime(DateTime.Now);
        int next = Math.Clamp(GetTodayShiftMinutes(d) + deltaMinutes, -180, 360);
        SetSetting("daily_shift_date_int", NextTriggerCalculator.ToDateInt(d).ToString());
        SetSetting("daily_shift_minutes", next.ToString());
        return next;
    }

    public void ResetTodayShift(DateOnly? today = null)
    {
        var d = today ?? DateOnly.FromDateTime(DateTime.Now);
        SetSetting("daily_shift_date_int", NextTriggerCalculator.ToDateInt(d).ToString());
        SetSetting("daily_shift_minutes", "0");
    }

    public List<ScheduleTask> GetAllTasks()
    {
        var list = new List<ScheduleTask>();
        using var conn = OpenConnection();
        using var cmd = conn.CreateCommand();
        cmd.CommandText = "SELECT * FROM schedule_tasks ORDER BY hour ASC, minute ASC, id ASC";
        using var reader = cmd.ExecuteReader();
        while (reader.Read())
        {
            list.Add(ReadTask(reader));
        }
        return list;
    }

    public int GetActiveTaskCount()
    {
        using var conn = OpenConnection();
        using var cmd = conn.CreateCommand();
        cmd.CommandText = "SELECT COUNT(*) FROM schedule_tasks WHERE is_enabled = 1";
        return Convert.ToInt32(cmd.ExecuteScalar());
    }

    public EntitlementState GetEntitlement(long? nowUnixMs = null)
    {
        var settings = GetSettings();
        return TrialPolicy.Evaluate(
            firstLaunchUnixMs: settings.FirstLaunchUnixMs,
            nowUnixMs: nowUnixMs ?? DateTimeOffset.UtcNow.ToUnixTimeMilliseconds(),
            isProSubscribed: settings.IsProSubscribed,
            activeTaskCount: GetActiveTaskCount()
        );
    }

    public ScheduleTask? GetTaskById(long id)
    {
        using var conn = OpenConnection();
        using var cmd = conn.CreateCommand();
        cmd.CommandText = "SELECT * FROM schedule_tasks WHERE id = $id LIMIT 1";
        cmd.Parameters.AddWithValue("$id", id);
        using var reader = cmd.ExecuteReader();
        return reader.Read() ? ReadTask(reader) : null;
    }

    public long SaveTask(ScheduleTask task)
    {
        using var conn = OpenConnection();
        using var cmd = conn.CreateCommand();
        if (task.Id == 0)
        {
            cmd.CommandText = """
                INSERT INTO schedule_tasks (
                    title, note, checklist_json, category, hour, minute, duration_minutes,
                    pre_alert_minutes, repeat_rule, custom_days_mask, one_time_date_int,
                    alert_mode, quick_link_url, is_enabled, created_at_unix_ms
                ) VALUES (
                    $title, $note, $checklist, $cat, $hour, $minute, $dur,
                    $pre, $rep, $mask, $oneDate, $alert, $link, $enabled, $created
                );
                SELECT last_insert_rowid();
                """;
            BindTaskParams(cmd, task);
            task.Id = Convert.ToInt64(cmd.ExecuteScalar());
            return task.Id;
        }
        else
        {
            cmd.CommandText = """
                UPDATE schedule_tasks SET
                    title = $title,
                    note = $note,
                    checklist_json = $checklist,
                    category = $cat,
                    hour = $hour,
                    minute = $minute,
                    duration_minutes = $dur,
                    pre_alert_minutes = $pre,
                    repeat_rule = $rep,
                    custom_days_mask = $mask,
                    one_time_date_int = $oneDate,
                    alert_mode = $alert,
                    quick_link_url = $link,
                    is_enabled = $enabled
                WHERE id = $id
                """;
            cmd.Parameters.AddWithValue("$id", task.Id);
            BindTaskParams(cmd, task);
            cmd.ExecuteNonQuery();
            return task.Id;
        }
    }

    public void DeleteTask(long taskId)
    {
        using var conn = OpenConnection();
        using var cmd = conn.CreateCommand();
        cmd.CommandText = "DELETE FROM schedule_tasks WHERE id = $id";
        cmd.Parameters.AddWithValue("$id", taskId);
        cmd.ExecuteNonQuery();
    }

    public void DeleteAllData()
    {
        using var conn = OpenConnection();
        using var cmd = conn.CreateCommand();
        cmd.CommandText = "DELETE FROM schedule_tasks; DELETE FROM completion_logs; DELETE FROM routine_templates;";
        cmd.ExecuteNonQuery();
    }

    public List<CompletionLog> GetLogsForDateRange(int startDateInt, int endDateInt)
    {
        var list = new List<CompletionLog>();
        using var conn = OpenConnection();
        using var cmd = conn.CreateCommand();
        cmd.CommandText = """
            SELECT * FROM completion_logs
            WHERE date_int BETWEEN $start AND $end
            ORDER BY date_int DESC, scheduled_hour ASC, scheduled_minute ASC
            """;
        cmd.Parameters.AddWithValue("$start", startDateInt);
        cmd.Parameters.AddWithValue("$end", endDateInt);
        using var reader = cmd.ExecuteReader();
        while (reader.Read())
        {
            list.Add(ReadLog(reader));
        }
        return list;
    }

    public List<CompletionLog> GetAllLogs()
    {
        var list = new List<CompletionLog>();
        using var conn = OpenConnection();
        using var cmd = conn.CreateCommand();
        cmd.CommandText = "SELECT * FROM completion_logs ORDER BY date_int DESC, scheduled_hour ASC";
        using var reader = cmd.ExecuteReader();
        while (reader.Read())
        {
            list.Add(ReadLog(reader));
        }
        return list;
    }

    public CompletionLog? GetLogForTaskDay(long taskId, int dateInt)
    {
        using var conn = OpenConnection();
        using var cmd = conn.CreateCommand();
        cmd.CommandText = "SELECT * FROM completion_logs WHERE task_id = $tid AND date_int = $d LIMIT 1";
        cmd.Parameters.AddWithValue("$tid", taskId);
        cmd.Parameters.AddWithValue("$d", dateInt);
        using var reader = cmd.ExecuteReader();
        return reader.Read() ? ReadLog(reader) : null;
    }

    public void UpsertLog(CompletionLog log)
    {
        using var conn = OpenConnection();
        using var cmd = conn.CreateCommand();
        cmd.CommandText = """
            INSERT INTO completion_logs (
                task_id, task_title_snapshot, category_snapshot, date_int,
                scheduled_hour, scheduled_minute, status, completed_at_unix_ms,
                snooze_count, checklist_snapshot_json
            ) VALUES (
                $tid, $title, $cat, $d, $hour, $min, $status, $comp, $snooze, $checklist
            )
            ON CONFLICT(task_id, date_int) DO UPDATE SET
                task_title_snapshot = excluded.task_title_snapshot,
                category_snapshot = excluded.category_snapshot,
                scheduled_hour = excluded.scheduled_hour,
                scheduled_minute = excluded.scheduled_minute,
                status = excluded.status,
                completed_at_unix_ms = excluded.completed_at_unix_ms,
                snooze_count = excluded.snooze_count,
                checklist_snapshot_json = excluded.checklist_snapshot_json
            """;
        cmd.Parameters.AddWithValue("$tid", log.TaskId);
        cmd.Parameters.AddWithValue("$title", log.TaskTitleSnapshot);
        cmd.Parameters.AddWithValue("$cat", log.CategorySnapshot.ToString());
        cmd.Parameters.AddWithValue("$d", log.DateInt);
        cmd.Parameters.AddWithValue("$hour", log.ScheduledHour);
        cmd.Parameters.AddWithValue("$min", log.ScheduledMinute);
        cmd.Parameters.AddWithValue("$status", log.Status.ToString());
        cmd.Parameters.AddWithValue("$comp", (object?)log.CompletedAtUnixMs ?? DBNull.Value);
        cmd.Parameters.AddWithValue("$snooze", log.SnoozeCount);
        cmd.Parameters.AddWithValue("$checklist", log.ChecklistSnapshotJson);
        cmd.ExecuteNonQuery();
    }

    public void MarkTaskDone(long taskId, DateOnly? date = null, DateTime? nowLocal = null)
    {
        var task = GetTaskById(taskId);
        if (task is null) return;

        var d = date ?? DateOnly.FromDateTime(DateTime.Now);
        var now = nowLocal ?? DateTime.Now;
        int dateInt = NextTriggerCalculator.ToDateInt(d);
        var existing = GetLogForTaskDay(taskId, dateInt);
        int shift = GetTodayShiftMinutes(d);
        var scheduled = NextTriggerCalculator.EffectiveTriggerOnDate(task, d, d, shift);
        bool onTime = now <= scheduled.AddMinutes(15);

        string checklistJson = !string.IsNullOrWhiteSpace(existing?.ChecklistSnapshotJson) && existing.ChecklistSnapshotJson != "[]"
            ? existing.ChecklistSnapshotJson
            : task.ChecklistJson;

        UpsertLog(new CompletionLog
        {
            TaskId = task.Id,
            TaskTitleSnapshot = task.Title,
            CategorySnapshot = task.Category,
            DateInt = dateInt,
            ScheduledHour = task.Hour,
            ScheduledMinute = task.Minute,
            Status = onTime ? ScheduleStatus.DoneOnTime : ScheduleStatus.DoneLate,
            CompletedAtUnixMs = new DateTimeOffset(now).ToUnixTimeMilliseconds(),
            SnoozeCount = existing?.SnoozeCount ?? 0,
            ChecklistSnapshotJson = checklistJson
        });

        if (task.RepeatRule == RepeatRule.Once)
        {
            task.IsEnabled = false;
            SaveTask(task);
        }
    }

    public void MarkTaskSnoozed(long taskId, DateOnly? date = null)
    {
        var task = GetTaskById(taskId);
        if (task is null) return;

        var d = date ?? DateOnly.FromDateTime(DateTime.Now);
        int dateInt = NextTriggerCalculator.ToDateInt(d);
        var existing = GetLogForTaskDay(taskId, dateInt);
        string checklistJson = !string.IsNullOrWhiteSpace(existing?.ChecklistSnapshotJson) && existing.ChecklistSnapshotJson != "[]"
            ? existing.ChecklistSnapshotJson
            : task.ChecklistJson;

        UpsertLog(new CompletionLog
        {
            TaskId = task.Id,
            TaskTitleSnapshot = task.Title,
            CategorySnapshot = task.Category,
            DateInt = dateInt,
            ScheduledHour = task.Hour,
            ScheduledMinute = task.Minute,
            Status = ScheduleStatus.Snoozed,
            CompletedAtUnixMs = null,
            SnoozeCount = (existing?.SnoozeCount ?? 0) + 1,
            ChecklistSnapshotJson = checklistJson
        });
    }

    public void MarkTaskSkipped(long taskId, DateOnly? date = null)
    {
        var task = GetTaskById(taskId);
        if (task is null) return;

        var d = date ?? DateOnly.FromDateTime(DateTime.Now);
        int dateInt = NextTriggerCalculator.ToDateInt(d);
        var existing = GetLogForTaskDay(taskId, dateInt);
        string checklistJson = !string.IsNullOrWhiteSpace(existing?.ChecklistSnapshotJson) && existing.ChecklistSnapshotJson != "[]"
            ? existing.ChecklistSnapshotJson
            : task.ChecklistJson;

        UpsertLog(new CompletionLog
        {
            TaskId = task.Id,
            TaskTitleSnapshot = task.Title,
            CategorySnapshot = task.Category,
            DateInt = dateInt,
            ScheduledHour = task.Hour,
            ScheduledMinute = task.Minute,
            Status = ScheduleStatus.Skipped,
            CompletedAtUnixMs = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds(),
            SnoozeCount = existing?.SnoozeCount ?? 0,
            ChecklistSnapshotJson = checklistJson
        });

        if (task.RepeatRule == RepeatRule.Once)
        {
            task.IsEnabled = false;
            SaveTask(task);
        }
    }

    public void ResetTaskPending(long taskId, DateOnly? date = null)
    {
        var task = GetTaskById(taskId);
        if (task is null) return;

        var d = date ?? DateOnly.FromDateTime(DateTime.Now);
        int dateInt = NextTriggerCalculator.ToDateInt(d);
        var existing = GetLogForTaskDay(taskId, dateInt);
        if (existing is null) return;

        existing.Status = ScheduleStatus.Pending;
        existing.CompletedAtUnixMs = null;
        UpsertLog(existing);

        if (task.RepeatRule == RepeatRule.Once && !task.IsEnabled)
        {
            task.IsEnabled = true;
            SaveTask(task);
        }
    }

    public void ToggleChecklistItem(long taskId, string itemId, DateOnly? date = null)
    {
        var task = GetTaskById(taskId);
        if (task is null) return;

        var d = date ?? DateOnly.FromDateTime(DateTime.Now);
        int dateInt = NextTriggerCalculator.ToDateInt(d);
        var existing = GetLogForTaskDay(taskId, dateInt);
        string raw = !string.IsNullOrWhiteSpace(existing?.ChecklistSnapshotJson) && existing.ChecklistSnapshotJson != "[]"
            ? existing.ChecklistSnapshotJson
            : task.ChecklistJson;

        var items = DecodeChecklist(raw)
            .Select(i => i.Id == itemId ? i with { IsChecked = !i.IsChecked } : i)
            .ToList();

        UpsertLog(new CompletionLog
        {
            TaskId = task.Id,
            TaskTitleSnapshot = task.Title,
            CategorySnapshot = task.Category,
            DateInt = dateInt,
            ScheduledHour = task.Hour,
            ScheduledMinute = task.Minute,
            Status = existing?.Status ?? ScheduleStatus.Pending,
            CompletedAtUnixMs = existing?.CompletedAtUnixMs,
            SnoozeCount = existing?.SnoozeCount ?? 0,
            ChecklistSnapshotJson = EncodeChecklist(items)
        });
    }

    public List<RoutineTemplate> GetTemplates()
    {
        var list = new List<RoutineTemplate>();
        using var conn = OpenConnection();
        using var cmd = conn.CreateCommand();
        cmd.CommandText = "SELECT * FROM routine_templates ORDER BY created_at_unix_ms ASC";
        using var reader = cmd.ExecuteReader();
        while (reader.Read())
        {
            list.Add(new RoutineTemplate
            {
                Id = reader.GetInt64(0),
                Name = reader.GetString(1),
                Description = reader.GetString(2),
                TasksJson = reader.GetString(3),
                CreatedAtUnixMs = reader.GetInt64(4)
            });
        }
        return list;
    }

    public long SaveTemplate(RoutineTemplate template)
    {
        using var conn = OpenConnection();
        using var cmd = conn.CreateCommand();
        cmd.CommandText = """
            INSERT INTO routine_templates (name, description, tasks_json, created_at_unix_ms)
            VALUES ($name, $desc, $json, $created);
            SELECT last_insert_rowid();
            """;
        cmd.Parameters.AddWithValue("$name", template.Name);
        cmd.Parameters.AddWithValue("$desc", template.Description);
        cmd.Parameters.AddWithValue("$json", template.TasksJson);
        cmd.Parameters.AddWithValue("$created", template.CreatedAtUnixMs);
        template.Id = Convert.ToInt64(cmd.ExecuteScalar());
        return template.Id;
    }

    public void DeleteTemplate(long templateId)
    {
        using var conn = OpenConnection();
        using var cmd = conn.CreateCommand();
        cmd.CommandText = "DELETE FROM routine_templates WHERE id = $id";
        cmd.Parameters.AddWithValue("$id", templateId);
        cmd.ExecuteNonQuery();
    }

    public int ApplyTemplate(RoutineTemplate template)
    {
        var specs = DecodeTemplateTasks(template.TasksJson);
        if (specs.Count == 0) return 0;

        var entitlement = GetEntitlement();
        int activeCount = GetActiveTaskCount();
        int slots = entitlement.HasFullProAccess
            ? specs.Count
            : Math.Max(0, entitlement.FreeTaskLimit - activeCount);

        int added = 0;
        foreach (var spec in specs.Take(slots))
        {
            var checklist = spec.ChecklistTexts
                .Where(t => !string.IsNullOrWhiteSpace(t))
                .Select(t => new ChecklistItem(Guid.NewGuid().ToString(), t.Trim(), false))
                .ToList();

            SaveTask(new ScheduleTask
            {
                Title = spec.Title,
                Note = spec.Note,
                ChecklistJson = EncodeChecklist(checklist),
                Category = spec.Category,
                Hour = spec.Hour,
                Minute = spec.Minute,
                DurationMinutes = spec.DurationMinutes,
                PreAlertMinutes = spec.PreAlertMinutes,
                RepeatRule = spec.RepeatRule,
                CustomDaysMask = spec.CustomDaysMask,
                AlertMode = spec.AlertMode,
                QuickLinkUrl = spec.QuickLinkUrl,
                IsEnabled = true
            });
            added++;
        }
        return added;
    }

    public void SeedStarterTemplatesIfNeeded()
    {
        var settings = GetSettings();
        if (settings.TemplatesSeeded) return;
        if (GetTemplates().Count == 0)
        {
            foreach (var tmpl in StarterWindowsTemplates.Build())
            {
                SaveTemplate(tmpl);
            }
        }
        SetSetting("templates_seeded", "true");
    }

    public static List<ChecklistItem> DecodeChecklist(string? raw)
    {
        if (string.IsNullOrWhiteSpace(raw)) return new List<ChecklistItem>();
        try
        {
            return JsonSerializer.Deserialize<List<ChecklistItem>>(raw, JsonOptions) ?? new List<ChecklistItem>();
        }
        catch
        {
            return new List<ChecklistItem>();
        }
    }

    public static string EncodeChecklist(IEnumerable<ChecklistItem> items)
        => JsonSerializer.Serialize(items.ToList(), JsonOptions);

    public static List<TemplateTaskSpec> DecodeTemplateTasks(string? raw)
    {
        if (string.IsNullOrWhiteSpace(raw)) return new List<TemplateTaskSpec>();
        try
        {
            return JsonSerializer.Deserialize<List<TemplateTaskSpec>>(raw, JsonOptions) ?? new List<TemplateTaskSpec>();
        }
        catch
        {
            return new List<TemplateTaskSpec>();
        }
    }

    public static string EncodeTemplateTasks(IEnumerable<TemplateTaskSpec> specs)
        => JsonSerializer.Serialize(specs.ToList(), JsonOptions);

    private static void BindTaskParams(SqliteCommand cmd, ScheduleTask task)
    {
        cmd.Parameters.AddWithValue("$title", task.Title);
        cmd.Parameters.AddWithValue("$note", task.Note);
        cmd.Parameters.AddWithValue("$checklist", task.ChecklistJson);
        cmd.Parameters.AddWithValue("$cat", task.Category.ToString());
        cmd.Parameters.AddWithValue("$hour", task.Hour);
        cmd.Parameters.AddWithValue("$minute", task.Minute);
        cmd.Parameters.AddWithValue("$dur", task.DurationMinutes);
        cmd.Parameters.AddWithValue("$pre", task.PreAlertMinutes);
        cmd.Parameters.AddWithValue("$rep", task.RepeatRule.ToString());
        cmd.Parameters.AddWithValue("$mask", task.CustomDaysMask);
        cmd.Parameters.AddWithValue("$oneDate", (object?)task.OneTimeDateInt ?? DBNull.Value);
        cmd.Parameters.AddWithValue("$alert", task.AlertMode.ToString());
        cmd.Parameters.AddWithValue("$link", task.QuickLinkUrl);
        cmd.Parameters.AddWithValue("$enabled", task.IsEnabled ? 1 : 0);
        cmd.Parameters.AddWithValue("$created", task.CreatedAtUnixMs);
    }

    private static ScheduleTask ReadTask(SqliteDataReader r) => new()
    {
        Id = r.GetInt64(0),
        Title = r.GetString(1),
        Note = r.GetString(2),
        ChecklistJson = r.GetString(3),
        Category = Enum.TryParse<TaskCategory>(r.GetString(4), out var cat) ? cat : TaskCategory.Work,
        Hour = r.GetInt32(5),
        Minute = r.GetInt32(6),
        DurationMinutes = r.GetInt32(7),
        PreAlertMinutes = r.GetInt32(8),
        RepeatRule = Enum.TryParse<RepeatRule>(r.GetString(9), out var rep) ? rep : RepeatRule.Daily,
        CustomDaysMask = r.GetInt32(10),
        OneTimeDateInt = r.IsDBNull(11) ? null : r.GetInt32(11),
        AlertMode = Enum.TryParse<AlertMode>(r.GetString(12), out var mode) ? mode : AlertMode.SoundAndPopup,
        QuickLinkUrl = r.GetString(13),
        IsEnabled = r.GetInt32(14) != 0,
        CreatedAtUnixMs = r.GetInt64(15)
    };

    private static CompletionLog ReadLog(SqliteDataReader r) => new()
    {
        Id = r.GetInt64(0),
        TaskId = r.GetInt64(1),
        TaskTitleSnapshot = r.GetString(2),
        CategorySnapshot = Enum.TryParse<TaskCategory>(r.GetString(3), out var cat) ? cat : TaskCategory.Work,
        DateInt = r.GetInt32(4),
        ScheduledHour = r.GetInt32(5),
        ScheduledMinute = r.GetInt32(6),
        Status = Enum.TryParse<ScheduleStatus>(r.GetString(7), out var st) ? st : ScheduleStatus.Pending,
        CompletedAtUnixMs = r.IsDBNull(8) ? null : r.GetInt64(8),
        SnoozeCount = r.GetInt32(9),
        ChecklistSnapshotJson = r.GetString(10)
    };
}

public static class StarterWindowsTemplates
{
    public static List<RoutineTemplate> Build()
    {
        var creator = new List<TemplateTaskSpec>
        {
            new()
            {
                Title = "Script & Thumbnail Prep",
                Note = "Outline hook, 3 core sections, and export thumbnail draft.",
                ChecklistTexts = new() { "Check topic idea", "Write intro hook", "Export thumbnail" },
                Category = TaskCategory.Creator,
                Hour = 9,
                Minute = 30,
                DurationMinutes = 60,
                RepeatRule = RepeatRule.Weekdays,
                CustomDaysMask = DayOfWeekMask.Weekdays,
                AlertMode = AlertMode.SoundAndPopup
            },
            new()
            {
                Title = "YouTube Video Upload & SEO",
                Note = "Upload MP4, verify audio levels, add tags, description, and end screen.",
                ChecklistTexts = new() { "Check video render", "Upload thumbnail", "Add SEO tags", "Schedule publish" },
                Category = TaskCategory.Creator,
                Hour = 14,
                Minute = 0,
                DurationMinutes = 45,
                PreAlertMinutes = 10,
                RepeatRule = RepeatRule.Weekdays,
                CustomDaysMask = DayOfWeekMask.Weekdays,
                AlertMode = AlertMode.SoundAndPopup,
                QuickLinkUrl = "https://studio.youtube.com"
            },
            new()
            {
                Title = "Pick Up Kids from School",
                Note = "Save computer work, lock PC, and leave on time.",
                ChecklistTexts = new() { "Save open files", "Lock PC" },
                Category = TaskCategory.Personal,
                Hour = 16,
                Minute = 15,
                DurationMinutes = 30,
                PreAlertMinutes = 15,
                RepeatRule = RepeatRule.Weekdays,
                CustomDaysMask = DayOfWeekMask.Weekdays,
                AlertMode = AlertMode.PersistentAlarm
            }
        };

        var codingJobs = new List<TemplateTaskSpec>
        {
            new()
            {
                Title = "Deep Coding Block",
                Note = "Work on highest-priority code task with zero distractions.",
                ChecklistTexts = new() { "Pick top issue", "Write code & tests", "Commit changes" },
                Category = TaskCategory.Coding,
                Hour = 10,
                Minute = 0,
                DurationMinutes = 90,
                RepeatRule = RepeatRule.Weekdays,
                CustomDaysMask = DayOfWeekMask.Weekdays,
                AlertMode = AlertMode.VisualSilent
            },
            new()
            {
                Title = "Job Applications & Follow-ups",
                Note = "Apply to 5 tailored roles and respond to recruiter messages.",
                ChecklistTexts = new() { "Check LinkedIn alerts", "Tailor resume", "Submit 5 applications" },
                Category = TaskCategory.Work,
                Hour = 15,
                Minute = 0,
                DurationMinutes = 45,
                PreAlertMinutes = 5,
                RepeatRule = RepeatRule.Weekdays,
                CustomDaysMask = DayOfWeekMask.Weekdays,
                AlertMode = AlertMode.SoundAndPopup,
                QuickLinkUrl = "https://www.linkedin.com/jobs"
            },
            new()
            {
                Title = "Evening Wrap-up & Tomorrow Queue",
                Note = "Review today's tickmarks and adjust tomorrow's top priorities.",
                Category = TaskCategory.Work,
                Hour = 19,
                Minute = 30,
                DurationMinutes = 15,
                RepeatRule = RepeatRule.Daily,
                CustomDaysMask = DayOfWeekMask.AllDays,
                AlertMode = AlertMode.VoiceTts
            }
        };

        return new List<RoutineTemplate>
        {
            new()
            {
                Name = "YouTube Creator & Family Day",
                Description = "Script prep, YouTube upload checklist, and school pickup alarm.",
                TasksJson = AppDatabase.EncodeTemplateTasks(creator)
            },
            new()
            {
                Name = "Coding & Job Apply Focus",
                Description = "Deep coding block, daily job applications, and evening review.",
                TasksJson = AppDatabase.EncodeTemplateTasks(codingJobs)
            }
        };
    }
}
