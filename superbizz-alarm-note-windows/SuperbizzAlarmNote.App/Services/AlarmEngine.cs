using System.Windows.Threading;
using SuperbizzAlarmNote.Core.Models;
using SuperbizzAlarmNote.Core.Services;
using SuperbizzAlarmNote.Core.Storage;

namespace SuperbizzAlarmNote.App.Services;

public sealed record PendingSnooze(ScheduleTask Task, DateTime FireAtLocal);

public sealed class AlarmFiredEventArgs : EventArgs
{
    public required ScheduleTask Task { get; init; }
    public bool IsPreAlert { get; init; }
    public bool IsTestAlarm { get; init; }
}

/// <summary>
/// High-precision background timer checking every 5 seconds for scheduled alarms,
/// early pre-alerts, snoozed reminders, and end-of-day reviews.
/// </summary>
public sealed class AlarmEngine : IDisposable
{
    private readonly AppDatabase _db;
    private readonly DispatcherTimer _timer;
    private readonly HashSet<string> _firedKeys = new();
    private readonly Dictionary<long, DateTime> _snoozes = new();
    private DateTime? _pendingTestAlarmAt;

    public event EventHandler<AlarmFiredEventArgs>? AlarmTriggered;
    public event EventHandler<string>? EndOfDayReviewTriggered;

    public AlarmEngine(AppDatabase db)
    {
        _db = db;
        _timer = new DispatcherTimer
        {
            Interval = TimeSpan.FromSeconds(5)
        };
        _timer.Tick += OnTick;
    }

    public void Start() => _timer.Start();

    public void Stop() => _timer.Stop();

    public void ScheduleSnooze(long taskId, int minutes)
    {
        _snoozes[taskId] = DateTime.Now.AddMinutes(minutes);
    }

    public void CancelSnooze(long taskId)
    {
        _snoozes.Remove(taskId);
    }

    public void ScheduleDiagnosticTest(int delaySeconds = 5)
    {
        _pendingTestAlarmAt = DateTime.Now.AddSeconds(delaySeconds);
    }

    private void OnTick(object? sender, EventArgs e)
    {
        var now = DateTime.Now;
        var today = DateOnly.FromDateTime(now);
        int todayInt = NextTriggerCalculator.ToDateInt(today);

        if (_pendingTestAlarmAt.HasValue && now >= _pendingTestAlarmAt.Value)
        {
            _pendingTestAlarmAt = null;
            AlarmTriggered?.Invoke(this, new AlarmFiredEventArgs
            {
                Task = new ScheduleTask
                {
                    Id = -99,
                    Title = "Test Alarm — Superbizz Working!",
                    Note = "Your Windows Tray scheduler, Always-on-Top popup, and sound/TTS alert are working properly.",
                    Category = TaskCategory.Work,
                    Hour = now.Hour,
                    Minute = now.Minute,
                    AlertMode = AlertMode.SoundAndPopup
                },
                IsTestAlarm = true
            });
        }

        // Check active snoozes first
        var dueSnoozes = _snoozes.Where(kv => now >= kv.Value).Select(kv => kv.Key).ToList();
        foreach (var taskId in dueSnoozes)
        {
            _snoozes.Remove(taskId);
            var task = _db.GetTaskById(taskId);
            if (task is not null && task.IsEnabled)
            {
                AlarmTriggered?.Invoke(this, new AlarmFiredEventArgs { Task = task });
            }
        }

        var settings = _db.GetSettings();
        int shiftMinutes = _db.GetTodayShiftMinutes(today);
        var tasks = _db.GetAllTasks().Where(t => t.IsEnabled).ToList();

        foreach (var task in tasks)
        {
            if (!NextTriggerCalculator.IsScheduledOnDate(task, today)) continue;

            var log = _db.GetLogForTaskDay(task.Id, todayInt);
            bool alreadyHandled = log is not null &&
                (log.Status is ScheduleStatus.DoneOnTime or ScheduleStatus.DoneLate or ScheduleStatus.Skipped);
            if (alreadyHandled) continue;

            var effectiveMain = NextTriggerCalculator.EffectiveTriggerOnDate(task, today, today, shiftMinutes);

            if (task.PreAlertMinutes > 0)
            {
                var preTime = effectiveMain.AddMinutes(-task.PreAlertMinutes);
                if (IsWithinTriggerWindow(now, preTime))
                {
                    string key = $"pre:{task.Id}:{preTime:yyyyMMddHHmm}";
                    if (_firedKeys.Add(key))
                    {
                        AlarmTriggered?.Invoke(this, new AlarmFiredEventArgs
                        {
                            Task = task,
                            IsPreAlert = true
                        });
                    }
                }
            }

            if (IsWithinTriggerWindow(now, effectiveMain))
            {
                string key = $"main:{task.Id}:{effectiveMain:yyyyMMddHHmm}";
                if (_firedKeys.Add(key))
                {
                    AlarmTriggered?.Invoke(this, new AlarmFiredEventArgs
                    {
                        Task = task,
                        IsPreAlert = false
                    });
                }
            }
        }

        if (settings.EndOfDayReviewEnabled)
        {
            var eodTime = today.ToDateTime(new TimeOnly(settings.EndOfDayHour, settings.EndOfDayMinute), DateTimeKind.Local);
            if (IsWithinTriggerWindow(now, eodTime))
            {
                string eodKey = $"eod:{todayInt}";
                if (_firedKeys.Add(eodKey))
                {
                    var todayTasks = tasks.Where(t => NextTriggerCalculator.IsScheduledOnDate(t, today)).ToList();
                    if (todayTasks.Count > 0)
                    {
                        var logs = _db.GetLogsForDateRange(todayInt, todayInt);
                        int doneCount = logs.Count(l => l.Status is ScheduleStatus.DoneOnTime or ScheduleStatus.DoneLate);
                        EndOfDayReviewTriggered?.Invoke(
                            this,
                            $"Daily Check-in: {doneCount} of {todayTasks.Count} tasks ticked done today."
                        );
                    }
                }
            }
        }

        // Prevent unbounded memory growth across long multi-day uptimes
        if (_firedKeys.Count > 2000)
        {
            _firedKeys.Clear();
        }
    }

    private static bool IsWithinTriggerWindow(DateTime now, DateTime target)
    {
        var diffSeconds = (now - target).TotalSeconds;
        return diffSeconds >= 0 && diffSeconds < 55;
    }

    public void Dispose() => _timer.Stop();
}
