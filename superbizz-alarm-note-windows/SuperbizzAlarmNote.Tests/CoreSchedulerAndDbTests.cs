using SuperbizzAlarmNote.Core.Models;
using SuperbizzAlarmNote.Core.Services;
using SuperbizzAlarmNote.Core.Storage;
using Xunit;

namespace SuperbizzAlarmNote.Tests;

public sealed class CoreSchedulerAndDbTests : IDisposable
{
    private readonly string _tempDbPath;
    private readonly AppDatabase _db;

    public CoreSchedulerAndDbTests()
    {
        _tempDbPath = Path.Combine(Path.GetTempPath(), $"superbizz_test_{Guid.NewGuid():N}.db");
        _db = new AppDatabase(_tempDbPath);
    }

    public void Dispose()
    {
        Microsoft.Data.Sqlite.SqliteConnection.ClearAllPools();
        if (File.Exists(_tempDbPath))
        {
            try { File.Delete(_tempDbPath); } catch { }
        }
    }

    [Fact]
    public void WeekdaysTask_SkipsWeekendAndFindsMonday()
    {
        var task = new ScheduleTask
        {
            Id = 1,
            Title = "YouTube Video Upload",
            Hour = 14,
            Minute = 0,
            RepeatRule = RepeatRule.Weekdays
        };
        var fridayLate = new DateTime(2026, 12, 11, 15, 0, 0, DateTimeKind.Local);
        var next = NextTriggerCalculator.FindNextMainTrigger(task, fridayLate, 0, alreadyHandledToday: false);

        Assert.NotNull(next);
        Assert.Equal(new DateOnly(2026, 12, 14), DateOnly.FromDateTime(next!.Value));
        Assert.Equal(14, next.Value.Hour);
    }

    [Fact]
    public void TodayShift_AppliesOnlyToTodayAndNotTomorrow()
    {
        var task = new ScheduleTask
        {
            Id = 2,
            Title = "School Pickup",
            Hour = 16,
            Minute = 0,
            RepeatRule = RepeatRule.Daily
        };
        var now = new DateTime(2026, 12, 9, 15, 30, 0, DateTimeKind.Local);
        var shifted = NextTriggerCalculator.FindNextMainTrigger(task, now, todayShiftMinutes: 45, alreadyHandledToday: false);

        Assert.NotNull(shifted);
        Assert.Equal(16, shifted!.Value.Hour);
        Assert.Equal(45, shifted.Value.Minute);

        var tomorrow = NextTriggerCalculator.FindNextMainTrigger(task, now, todayShiftMinutes: 45, alreadyHandledToday: true);
        Assert.NotNull(tomorrow);
        Assert.Equal(new DateOnly(2026, 12, 10), DateOnly.FromDateTime(tomorrow!.Value));
        Assert.Equal(0, tomorrow.Value.Minute);
    }

    [Fact]
    public void TrialPolicy_Allows14DaysThenFallsBackTo5FreeTasks()
    {
        const long dayMs = 86_400_000L;
        long start = 1_000_000L;

        var day0 = TrialPolicy.Evaluate(start, start, isProSubscribed: false, activeTaskCount: 10);
        Assert.True(day0.IsTrialActive);
        Assert.Equal(14, day0.TrialDaysRemaining);
        Assert.True(day0.CanCreateNewActiveTask);

        long day15 = start + 14 * dayMs + 1000L;
        var expiredUnder = TrialPolicy.Evaluate(start, day15, isProSubscribed: false, activeTaskCount: 4);
        Assert.False(expiredUnder.IsTrialActive);
        Assert.True(expiredUnder.CanCreateNewActiveTask);

        var expiredAtLimit = TrialPolicy.Evaluate(start, day15, isProSubscribed: false, activeTaskCount: 5);
        Assert.False(expiredAtLimit.CanCreateNewActiveTask);

        var proUser = TrialPolicy.Evaluate(start, day15, isProSubscribed: true, activeTaskCount: 25);
        Assert.True(proUser.HasFullProAccess);
        Assert.True(proUser.CanCreateNewActiveTask);
    }

    [Fact]
    public void Database_CrudTickmarkAndBackupRoundTripWork()
    {
        _db.SeedStarterTemplatesIfNeeded();
        Assert.True(_db.GetTemplates().Count >= 2);

        long id = _db.SaveTask(new ScheduleTask
        {
            Title = "Apply for 5 Jobs",
            Note = "Tailor resume and apply on LinkedIn",
            Category = TaskCategory.Work,
            Hour = 15,
            Minute = 0,
            ChecklistJson = AppDatabase.EncodeChecklist(new[]
            {
                new ChecklistItem("s1", "Update resume", false),
                new ChecklistItem("s2", "Send 5 applications", false)
            })
        });

        var today = new DateOnly(2026, 12, 9);
        _db.ToggleChecklistItem(id, "s1", today);
        _db.MarkTaskDone(id, today, new DateTime(2026, 12, 9, 15, 5, 0, DateTimeKind.Local));

        var log = _db.GetLogForTaskDay(id, NextTriggerCalculator.ToDateInt(today));
        Assert.NotNull(log);
        Assert.Equal(ScheduleStatus.DoneOnTime, log!.Status);
        Assert.True(AppDatabase.DecodeChecklist(log.ChecklistSnapshotJson)[0].IsChecked);

        string exported = ScheduleBackupService.ExportJson(_db);
        int imported = ScheduleBackupService.ImportJson(_db, exported, replaceExisting: true);
        Assert.Equal(1, imported);
        Assert.Single(_db.GetAllTasks());
    }
}
