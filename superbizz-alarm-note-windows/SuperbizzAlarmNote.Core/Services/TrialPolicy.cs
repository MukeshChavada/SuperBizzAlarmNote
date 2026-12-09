namespace SuperbizzAlarmNote.Core.Services;

public sealed record EntitlementState(
    bool IsProSubscribed,
    bool IsTrialActive,
    int TrialDaysRemaining,
    int ActiveTaskCount,
    int FreeTaskLimit = TrialPolicy.FreeTaskLimit
)
{
    public bool HasFullProAccess => IsProSubscribed || IsTrialActive;
    public bool CanCreateNewActiveTask => HasFullProAccess || ActiveTaskCount < FreeTaskLimit;
    public bool CanUseProFeatures => HasFullProAccess;
}

/// <summary>
/// Governs the 14-day full trial, 5 active task free cap, and $2/year Microsoft Store Pro unlock.
/// </summary>
public static class TrialPolicy
{
    public const int TrialDurationDays = 14;
    public const int FreeTaskLimit = 5;
    public const string StoreProAddonId = "superbizz_pro_yearly";
    public const string ProDisplayPrice = "$2.00 / year";
    private const long MillisPerDay = 86_400_000L;

    public static EntitlementState Evaluate(
        long firstLaunchUnixMs,
        long nowUnixMs,
        bool isProSubscribed,
        int activeTaskCount)
    {
        long elapsedMs = Math.Max(0L, nowUnixMs - firstLaunchUnixMs);
        int elapsedDays = (int)(elapsedMs / MillisPerDay);
        int remaining = Math.Max(0, TrialDurationDays - elapsedDays);
        bool isTrialActive = !isProSubscribed && elapsedMs < TrialDurationDays * MillisPerDay;

        return new EntitlementState(
            IsProSubscribed: isProSubscribed,
            IsTrialActive: isTrialActive,
            TrialDaysRemaining: remaining,
            ActiveTaskCount: activeTaskCount
        );
    }
}
