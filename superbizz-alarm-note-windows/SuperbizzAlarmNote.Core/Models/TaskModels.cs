using System.Text.Json.Serialization;

namespace SuperbizzAlarmNote.Core.Models;

public sealed record ChecklistItem(
    string Id,
    string Text,
    bool IsChecked = false
);

[JsonConverter(typeof(JsonStringEnumConverter))]
public enum TaskCategory
{
    Work,
    Creator,
    Coding,
    Personal
}

[JsonConverter(typeof(JsonStringEnumConverter))]
public enum AlertMode
{
    SoundAndPopup,
    PersistentAlarm,
    VisualSilent,
    VoiceTts
}

[JsonConverter(typeof(JsonStringEnumConverter))]
public enum RepeatRule
{
    Once,
    Daily,
    Weekdays,
    Weekends,
    CustomDays
}

[JsonConverter(typeof(JsonStringEnumConverter))]
public enum ScheduleStatus
{
    Pending,
    DoneOnTime,
    DoneLate,
    Snoozed,
    Skipped
}

public static class EnumDisplayExtensions
{
    public static string ToLabel(this TaskCategory category) => category switch
    {
        TaskCategory.Work => "Work / PC",
        TaskCategory.Creator => "Content / Video",
        TaskCategory.Coding => "Coding / Study",
        TaskCategory.Personal => "Outside / Family",
        _ => "Work / PC"
    };

    public static string ToLabel(this AlertMode mode) => mode switch
    {
        AlertMode.SoundAndPopup => "Sound & Popup",
        AlertMode.PersistentAlarm => "Loud Persistent",
        AlertMode.VisualSilent => "Visual Only (Silent)",
        AlertMode.VoiceTts => "Voice Alert (TTS)",
        _ => "Sound & Popup"
    };

    public static string ToLabel(this RepeatRule rule) => rule switch
    {
        RepeatRule.Once => "Once",
        RepeatRule.Daily => "Every Day",
        RepeatRule.Weekdays => "Mon - Fri",
        RepeatRule.Weekends => "Sat - Sun",
        RepeatRule.CustomDays => "Custom Days",
        _ => "Every Day"
    };

    public static string ToLabel(this ScheduleStatus status) => status switch
    {
        ScheduleStatus.Pending => "Pending",
        ScheduleStatus.DoneOnTime => "Done on Time",
        ScheduleStatus.DoneLate => "Done Late",
        ScheduleStatus.Snoozed => "Snoozed",
        ScheduleStatus.Skipped => "Skipped",
        _ => "Pending"
    };
}

public sealed class ScheduleTask
{
    public long Id { get; set; }
    public string Title { get; set; } = string.Empty;
    public string Note { get; set; } = string.Empty;
    public string ChecklistJson { get; set; } = "[]";
    public TaskCategory Category { get; set; } = TaskCategory.Work;
    public int Hour { get; set; }
    public int Minute { get; set; }
    public int DurationMinutes { get; set; } = 30;
    public int PreAlertMinutes { get; set; }
    public RepeatRule RepeatRule { get; set; } = RepeatRule.Daily;
    public int CustomDaysMask { get; set; } = DayOfWeekMask.AllDays;
    public int? OneTimeDateInt { get; set; }
    public AlertMode AlertMode { get; set; } = AlertMode.SoundAndPopup;
    public string QuickLinkUrl { get; set; } = string.Empty;
    public bool IsEnabled { get; set; } = true;
    public long CreatedAtUnixMs { get; set; } = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
}

public sealed class CompletionLog
{
    public long Id { get; set; }
    public long TaskId { get; set; }
    public string TaskTitleSnapshot { get; set; } = string.Empty;
    public TaskCategory CategorySnapshot { get; set; } = TaskCategory.Work;
    public int DateInt { get; set; }
    public int ScheduledHour { get; set; }
    public int ScheduledMinute { get; set; }
    public ScheduleStatus Status { get; set; } = ScheduleStatus.Pending;
    public long? CompletedAtUnixMs { get; set; }
    public int SnoozeCount { get; set; }
    public string ChecklistSnapshotJson { get; set; } = "[]";
}

public sealed class RoutineTemplate
{
    public long Id { get; set; }
    public string Name { get; set; } = string.Empty;
    public string Description { get; set; } = string.Empty;
    public string TasksJson { get; set; } = "[]";
    public long CreatedAtUnixMs { get; set; } = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
}

public sealed class TemplateTaskSpec
{
    public string Title { get; set; } = string.Empty;
    public string Note { get; set; } = string.Empty;
    public List<string> ChecklistTexts { get; set; } = new();
    public TaskCategory Category { get; set; } = TaskCategory.Work;
    public int Hour { get; set; }
    public int Minute { get; set; }
    public int DurationMinutes { get; set; } = 30;
    public int PreAlertMinutes { get; set; }
    public RepeatRule RepeatRule { get; set; } = RepeatRule.Weekdays;
    public int CustomDaysMask { get; set; } = DayOfWeekMask.Weekdays;
    public AlertMode AlertMode { get; set; } = AlertMode.SoundAndPopup;
    public string QuickLinkUrl { get; set; } = string.Empty;
}

internal static class RepeatDefaults
{
    internal const RepeatRule DefaultTemplateRepeat = RepeatRule.Weekdays;
}
