using System.Diagnostics;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using SuperbizzAlarmNote.App.Services;
using SuperbizzAlarmNote.Core.Models;
using SuperbizzAlarmNote.Core.Services;
using SuperbizzAlarmNote.Core.Storage;

namespace SuperbizzAlarmNote.App.Windows;

public partial class AlarmPopupWindow : Window
{
    private readonly ScheduleTask _task;
    private readonly AppDatabase _db;
    private readonly AlarmSoundPlayer _soundPlayer;
    private readonly bool _isPreAlert;
    private readonly bool _isTestAlarm;
    private readonly Action _onCompletedOrDismissed;
    private readonly Action<long, int> _onSnoozeRequested;

    public AlarmPopupWindow(
        ScheduleTask task,
        AppDatabase db,
        AlarmSoundPlayer soundPlayer,
        bool isPreAlert,
        bool isTestAlarm,
        bool recordingSafeMode,
        Action<long, int> onSnoozeRequested,
        Action onCompletedOrDismissed)
    {
        InitializeComponent();
        _task = task;
        _db = db;
        _soundPlayer = soundPlayer;
        _isPreAlert = isPreAlert;
        _isTestAlarm = isTestAlarm;
        _onSnoozeRequested = onSnoozeRequested;
        _onCompletedOrDismissed = onCompletedOrDismissed;

        BindData(recordingSafeMode);
        PositionPopup(recordingSafeMode);
        Closing += (_, _) => _soundPlayer.Stop();
    }

    private void BindData(bool recordingSafeMode)
    {
        ClockText.Text = NextTriggerCalculator.FormatTime12h(DateTime.Now.Hour, DateTime.Now.Minute);
        CategoryText.Text = _task.Category.ToLabel();
        TitleText.Text = _task.Title;

        BadgeText.Text = (_isTestAlarm, _isPreAlert, recordingSafeMode) switch
        {
            (true, _, _) => "DIAGNOSTIC TEST ALARM",
            (_, true, _) => $"HEADS UP ({_task.PreAlertMinutes}M BEFORE)",
            (_, false, true) => "RECORDING-SAFE VISUAL ALERT",
            _ => "WORK ALARM"
        };

        if (string.IsNullOrWhiteSpace(_task.Note))
        {
            NoteBorder.Visibility = Visibility.Collapsed;
        }
        else
        {
            NoteBorder.Visibility = Visibility.Visible;
            NoteText.Text = _task.Note;
        }

        if (!string.IsNullOrWhiteSpace(_task.QuickLinkUrl))
        {
            OpenLinkButton.Visibility = Visibility.Visible;
        }

        if (_isTestAlarm || _isPreAlert)
        {
            SnoozeRow.Visibility = Visibility.Collapsed;
            SkipButton.Visibility = Visibility.Collapsed;
            MarkDoneButton.Content = _isPreAlert ? "Got It (Dismiss Heads-Up)" : "Dismiss Test Alarm";
        }

        LoadChecklist();
    }

    private void LoadChecklist()
    {
        int todayInt = NextTriggerCalculator.ToDateInt(DateOnly.FromDateTime(DateTime.Now));
        var log = _isTestAlarm ? null : _db.GetLogForTaskDay(_task.Id, todayInt);
        string rawJson = !string.IsNullOrWhiteSpace(log?.ChecklistSnapshotJson) && log.ChecklistSnapshotJson != "[]"
            ? log.ChecklistSnapshotJson
            : _task.ChecklistJson;

        var items = AppDatabase.DecodeChecklist(rawJson);
        if (items.Count == 0)
        {
            ChecklistPanel.Visibility = Visibility.Collapsed;
            return;
        }

        ChecklistPanel.Visibility = Visibility.Visible;
        ChecklistItemsContainer.Children.Clear();
        foreach (var item in items)
        {
            var cb = new CheckBox
            {
                Content = item.Text,
                IsChecked = item.IsChecked,
                Foreground = new SolidColorBrush(Color.FromRgb(226, 232, 240)),
                FontSize = 13,
                Margin = new Thickness(0, 3, 0, 3)
            };
            cb.Checked += (_, _) => ToggleStep(item.Id);
            cb.Unchecked += (_, _) => ToggleStep(item.Id);
            ChecklistItemsContainer.Children.Add(cb);
        }
    }

    private void ToggleStep(string itemId)
    {
        if (_isTestAlarm || _task.Id <= 0) return;
        _db.ToggleChecklistItem(_task.Id, itemId);
    }

    private void PositionPopup(bool recordingSafeMode)
    {
        Loaded += (_, _) =>
        {
            var area = SystemParameters.WorkArea;
            if (recordingSafeMode)
            {
                Left = area.Right - ActualWidth - 16;
                Top = area.Bottom - ActualHeight - 16;
            }
            else
            {
                Left = area.Left + (area.Width - ActualWidth) / 2;
                Top = area.Top + (area.Height - ActualHeight) / 2;
            }
        };
    }

    private void OnOpenLinkClick(object sender, RoutedEventArgs e)
    {
        if (string.IsNullOrWhiteSpace(_task.QuickLinkUrl)) return;
        try
        {
            Process.Start(new ProcessStartInfo
            {
                FileName = _task.QuickLinkUrl.Trim(),
                UseShellExecute = true
            });
        }
        catch (Exception ex)
        {
            System.Windows.MessageBox.Show($"Could not open link/folder: {ex.Message}", "Superbizz Alarm Note");
        }
    }

    private void OnMarkDoneClick(object sender, RoutedEventArgs e)
    {
        _soundPlayer.Stop();
        if (!_isTestAlarm && !_isPreAlert && _task.Id > 0)
        {
            _db.MarkTaskDone(_task.Id);
        }
        _onCompletedOrDismissed();
        Close();
    }

    private void OnSnooze5Click(object sender, RoutedEventArgs e) => SnoozeAndClose(5);
    private void OnSnooze15Click(object sender, RoutedEventArgs e) => SnoozeAndClose(15);
    private void OnSnooze30Click(object sender, RoutedEventArgs e) => SnoozeAndClose(30);

    private void SnoozeAndClose(int minutes)
    {
        _soundPlayer.Stop();
        if (!_isTestAlarm && _task.Id > 0)
        {
            _db.MarkTaskSnoozed(_task.Id);
            _onSnoozeRequested(_task.Id, minutes);
        }
        _onCompletedOrDismissed();
        Close();
    }

    private void OnSkipClick(object sender, RoutedEventArgs e)
    {
        _soundPlayer.Stop();
        if (!_isTestAlarm && _task.Id > 0)
        {
            _db.MarkTaskSkipped(_task.Id);
        }
        _onCompletedOrDismissed();
        Close();
    }
}
