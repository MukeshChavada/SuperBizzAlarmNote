using System.Text.Json;
using SuperbizzAlarmNote.Core.Models;

namespace SuperbizzAlarmNote.Core.Storage;

public sealed class WindowsBackupPayload
{
    public int SchemaVersion { get; set; } = 1;
    public long ExportedAtUnixMs { get; set; } = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
    public List<ScheduleTask> Tasks { get; set; } = new();
    public List<RoutineTemplate> Templates { get; set; } = new();
    public List<CompletionLog> Logs { get; set; } = new();
}

/// <summary>
/// Exports and imports complete offline schedule, routine templates, and tickmark logs as JSON.
/// </summary>
public static class ScheduleBackupService
{
    private static readonly JsonSerializerOptions JsonOptions = new()
    {
        PropertyNamingPolicy = JsonNamingPolicy.CamelCase,
        WriteIndented = true
    };

    public static string ExportJson(AppDatabase db)
    {
        var payload = new WindowsBackupPayload
        {
            Tasks = db.GetAllTasks(),
            Templates = db.GetTemplates(),
            Logs = db.GetAllLogs()
        };
        return JsonSerializer.Serialize(payload, JsonOptions);
    }

    public static int ImportJson(AppDatabase db, string rawJson, bool replaceExisting)
    {
        var payload = JsonSerializer.Deserialize<WindowsBackupPayload>(rawJson, JsonOptions)
            ?? throw new InvalidDataException("Backup JSON is empty or malformed.");

        if (replaceExisting)
        {
            db.DeleteAllData();
        }

        var idMap = new Dictionary<long, long>();
        foreach (var task in payload.Tasks)
        {
            long oldId = task.Id;
            task.Id = 0;
            long newId = db.SaveTask(task);
            idMap[oldId] = newId;
        }

        foreach (var template in payload.Templates)
        {
            template.Id = 0;
            db.SaveTemplate(template);
        }

        foreach (var log in payload.Logs)
        {
            log.TaskId = idMap.TryGetValue(log.TaskId, out var mappedId) ? mappedId : log.TaskId;
            db.UpsertLog(log);
        }

        return payload.Tasks.Count;
    }
}
