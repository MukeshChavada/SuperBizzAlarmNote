namespace SuperbizzAlarmNote.Core.Models;

/// <summary>
/// Bitmask helper for custom weekday selections (Monday = bit 0 .. Sunday = bit 6).
/// </summary>
public static class DayOfWeekMask
{
    public const int AllDays = 0b1111111;
    public const int Weekdays = 0b0011111;
    public const int Weekends = 0b1100000;

    public static int BitFor(DayOfWeek day)
    {
        int mondayZeroIndex = day == DayOfWeek.Sunday ? 6 : (int)day - 1;
        return 1 << mondayZeroIndex;
    }

    public static bool Contains(int mask, DayOfWeek day) => (mask & BitFor(day)) != 0;

    public static int WithDay(int mask, DayOfWeek day, bool enabled)
    {
        int bit = BitFor(day);
        return enabled ? (mask | bit) : (mask & ~bit);
    }

    public static string ShortSummary(int mask)
    {
        if (mask == AllDays) return "Every Day";
        if (mask == Weekdays) return "Mon - Fri";
        if (mask == Weekends) return "Sat - Sun";

        var ordered = new (DayOfWeek Day, string Name)[]
        {
            (DayOfWeek.Monday, "Mon"),
            (DayOfWeek.Tuesday, "Tue"),
            (DayOfWeek.Wednesday, "Wed"),
            (DayOfWeek.Thursday, "Thu"),
            (DayOfWeek.Friday, "Fri"),
            (DayOfWeek.Saturday, "Sat"),
            (DayOfWeek.Sunday, "Sun")
        };

        var names = ordered.Where(o => Contains(mask, o.Day)).Select(o => o.Name).ToList();
        return names.Count == 0 ? "No days" : string.Join(", ", names);
    }
}
