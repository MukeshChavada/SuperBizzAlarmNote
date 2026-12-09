using Microsoft.Win32;
using Windows.ApplicationModel;

namespace SuperbizzAlarmNote.App.Services;

/// <summary>
/// Manages launching Superbizz Alarm Note automatically when Windows starts.
/// Uses MSIX StartupTask when packaged and HKCU Run registry key when running standalone.
/// </summary>
public static class StartupTaskService
{
    private const string MsixStartupTaskId = "SuperbizzStartupTask";
    private const string RegistryRunPath = @"Software\Microsoft\Windows\CurrentVersion\Run";
    private const string RegistryValueName = "SuperbizzAlarmNote";

    public static async Task<bool> IsEnabledAsync()
    {
        try
        {
            var task = await StartupTask.GetAsync(MsixStartupTaskId);
            return task.State is StartupTaskState.Enabled or StartupTaskState.EnabledByPolicy;
        }
        catch
        {
            using var key = Registry.CurrentUser.OpenSubKey(RegistryRunPath, writable: false);
            return key?.GetValue(RegistryValueName) is string val && !string.IsNullOrWhiteSpace(val);
        }
    }

    public static async Task<(bool Enabled, string StatusMessage)> SetEnabledAsync(bool enable)
    {
        try
        {
            var task = await StartupTask.GetAsync(MsixStartupTaskId);
            if (enable)
            {
                var state = await task.RequestEnableAsync();
                bool ok = state is StartupTaskState.Enabled or StartupTaskState.EnabledByPolicy;
                return (ok, ok ? "Auto-start enabled in Windows Startup." : $"Startup state: {state}");
            }
            else
            {
                task.Disable();
                return (false, "Auto-start disabled.");
            }
        }
        catch
        {
            try
            {
                using var key = Registry.CurrentUser.CreateSubKey(RegistryRunPath);
                if (enable)
                {
                    string exePath = Environment.ProcessPath ?? string.Empty;
                    if (string.IsNullOrWhiteSpace(exePath))
                        return (false, "Could not resolve executable path.");
                    key.SetValue(RegistryValueName, $"\"{exePath}\" --tray");
                    return (true, "Auto-start enabled for current Windows user.");
                }
                else
                {
                    key.DeleteValue(RegistryValueName, throwOnMissingValue: false);
                    return (false, "Auto-start disabled.");
                }
            }
            catch (Exception ex)
            {
                return (false, $"Unable to update startup setting: {ex.Message}");
            }
        }
    }
}
