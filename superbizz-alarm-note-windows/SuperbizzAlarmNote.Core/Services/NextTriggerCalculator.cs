using SuperbizzAlarmNote.Core.Models;

namespace SuperbizzAlarmNote.Core.Services;

/// <summary>
/// Pure date/time scheduling logic for daily routines, shifts, pre-alerts, and formatting.
/// </summary>
public static class NextTriggerCalculator
{
    public static int ToDateInt(DateOnly date) => date.Year * 10000 + date.Month * 100 + date.Day;

    public static DateOnly FromDateInt(int dateInt)
    {
        int year = dateInt / 10000;
        int month = (dateInt / 100) % 100;
        int day = dateInt % 100;
        return new DateOnly(year, month, day);
    }

    public static bool IsScheduledOnDate(ScheduleTask task, DateOnly date)
    {
        if (!task.IsEnabled) return false;
        return task.RepeatRule switch
        {
            RepeatRule.Once => !task.OneTimeDateInt.HasValue || task.OneTimeDateInt.Value == ToDateInt(date),
            RepeatRule.Daily => true,
            RepeatRule.Weekdays => DayOfWeekMask.Contains(DayOfWeekMask.Weekdays, date.DayOfWeek),
            RepeatRule.Weekends => DayOfWeekMask.Contains(DayOfWeekMask.Weekends, date.DayOfWeek),
            RepeatRule.CustomDays => DayOfWeekMask.Contains(task.CustomDaysMask, date.DayOfWeek),
            _ => false
        };
    }

    public static DateTime EffectiveTriggerOnDate(
        ScheduleTask task,
        DateOnly date,
        DateOnly today,
        int todayShiftMinutes)
    {
        var baseTime = date.ToDateTime(new TimeOnly(task.Hour, task.Minute), DateTimeKind.Local);
        return date == today && todayShiftMinutes != 0
            ? baseTime.AddMinutes(todayShiftMinutes)
            : baseTime;
    }

    public static DateTime? FindNextMainTrigger(
        ScheduleTask task,
        DateTime nowLocal,
        int todayShiftMinutes,
        bool alreadyHandledToday)
    {
        if (!task.IsEnabled) return null;
        var today = DateOnly.FromDateTime(nowLocal);

        if (task.RepeatRule == RepeatRule.Once)
        {
            var targetDate = task.OneTimeDateInt.HasValue ? FromDateInt(task.OneTimeDateInt.Value) : today;
            if (targetDate == today && alreadyHandledToday) return null;
            var trigger = EffectiveTriggerOnDate(task, targetDate, today, todayShiftMinutes);
            return trigger > nowLocal ? trigger : null;
        }

        for (int offset = 0; offset <= 14; offset++)
        {
            var candidateDate = today.AddDays(offset);
            if (offset == 0 && alreadyHandledToday) continue;
            if (!IsScheduledOnDate(task, candidateDate)) continue;

            var trigger = EffectiveTriggerOnDate(task, candidateDate, today, todayShiftMinutes);
            if (trigger > nowLocal) return trigger;
        }

        return null;
    }

    public static DateTime? FindNextPreAlertTrigger(
        ScheduleTask task,
        DateTime nowLocal,
        int todayShiftMinutes,
        bool alreadyHandledToday)
    {
        if (task.PreAlertMinutes <= 0) return null;
        var main = FindNextMainTrigger(task, nowLocal, todayShiftMinutes, alreadyHandledToday);
        if (!main.HasValue) return null;
        var pre = main.Value.AddMinutes(-task.PreAlertMinutes);
        return pre > nowLocal ? pre : null;
    }

    public static string FormatRemaining(DateTime nowLocal, DateTime targetLocal)
    {
        int mins = Math.Max(0, (int)(targetLocal - nowLocal).TotalMinutes);
        if (mins < 1) return "Due now";
        int hours = mins / 60;
        int rem = mins % 60;
        if (hours == 0) return $"in {rem}m";
        if (rem == 0) return $"in {hours}h";
        return $"in {hours}h {rem}m";
    }

    public static string FormatTime12h(int hour, int minute)
    {
        int hNorm = ((hour % 24) + 24) % 24;
        string period = hNorm >= 12 ? "PM" : "AM";
        int displayH = hNorm % 12;
        if (displayH == 0) displayH = 12;
        return $"{displayH}:{Math.Clamp(minute, 0, 59):D2} {period}";
    }
}
