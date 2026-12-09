using System.Diagnostics;
using System.IO;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using SuperbizzAlarmNote.App.Services;
using SuperbizzAlarmNote.App.Windows;
using SuperbizzAlarmNote.Core.Models;
using SuperbizzAlarmNote.Core.Services;
using SuperbizzAlarmNote.Core.Storage;
using Drawing = System.Drawing;
using WinForms = System.Windows.Forms;

namespace SuperbizzAlarmNote.App;

public partial class MainWindow : Window
{
    private readonly AppDatabase _db;
    private readonly AlarmEngine _engine;
    private readonly AlarmSoundPlayer _soundPlayer;
    private readonly StoreLicenseService _storeService;
    private WinForms.NotifyIcon? _trayIcon;
    private AlarmPopupWindow? _activePopup;
    private bool _isExplicitExit;
    private bool _shownTrayHintOnce;
    private int _selectedHistoryDateInt;
    private bool _isInitializingControls;

    public MainWindow(bool startMinimized)
    {
        InitializeComponent();
        _db = new AppDatabase(AppDatabase.DefaultDatabasePath());
        _db.SeedStarterTemplatesIfNeeded();

        _soundPlayer = new AlarmSoundPlayer();
        _storeService = new StoreLicenseService(_db);
        _engine = new AlarmEngine(_db);
        _engine.AlarmTriggered += OnEngineAlarmTriggered;
        _engine.EndOfDayReviewTriggered += OnEndOfDayTriggered;
        _engine.Start();

        _selectedHistoryDateInt = NextTriggerCalculator.ToDateInt(DateOnly.FromDateTime(DateTime.Now));

        SetupSystemTray();
        Loaded += async (_, _) =>
        {
            await RefreshStoreAndStartupStateAsync();
            RefreshAllViews();
        };
        Closing += OnWindowClosing;

        if (startMinimized)
        {
            Hide();
        }
    }

    private void SetupSystemTray()
    {
        var menu = new WinForms.ContextMenuStrip();
        menu.Items.Add("Open Superbizz Alarm Note", null, (_, _) => RestoreFromTray());
        menu.Items.Add("Add Work Alarm", null, (_, _) => Dispatcher.Invoke(() => OnAddTaskClick(this, new RoutedEventArgs())));
        menu.Items.Add("Shift Today +15m", null, (_, _) => Dispatcher.Invoke(() => OnShift15Click(this, new RoutedEventArgs())));
        menu.Items.Add("Test Alarm Now", null, (_, _) => Dispatcher.Invoke(() => _engine.ScheduleDiagnosticTest(2)));
        menu.Items.Add(new WinForms.ToolStripSeparator());
        menu.Items.Add("Exit Completely", null, (_, _) => ExitApplication());

        _trayIcon = new WinForms.NotifyIcon
        {
            Icon = Drawing.SystemIcons.Information,
            Text = "Superbizz Alarm Note — Running in background",
            Visible = true,
            ContextMenuStrip = menu
        };
        _trayIcon.DoubleClick += (_, _) => RestoreFromTray();
    }

    private void RestoreFromTray()
    {
        Show();
        WindowState = WindowState.Normal;
        Activate();
        RefreshAllViews();
    }

    private void OnWindowClosing(object? sender, System.ComponentModel.CancelEventArgs e)
    {
        if (!_isExplicitExit)
        {
            e.Cancel = true;
            Hide();
            if (!_shownTrayHintOnce)
            {
                _shownTrayHintOnce = true;
                _trayIcon?.ShowBalloonTip(
                    2500,
                    "Superbizz Alarm Note",
                    "Still active in System Tray so your scheduled work alarms never miss.",
                    WinForms.ToolTipIcon.Info
                );
            }
        }
    }

    private void ExitApplication()
    {
        _isExplicitExit = true;
        _engine.Dispose();
        _soundPlayer.Dispose();
        if (_trayIcon is not null)
        {
            _trayIcon.Visible = false;
            _trayIcon.Dispose();
        }
        System.Windows.Application.Current.Shutdown();
    }

    private async Task RefreshStoreAndStartupStateAsync()
    {
        _isInitializingControls = true;
        var settings = _db.GetSettings();
        RecordingModeToggle.IsChecked = settings.RecordingSafeMode;
        EodReviewToggle.IsChecked = settings.EndOfDayReviewEnabled;

        DefaultSnoozeCombo.Items.Clear();
        foreach (int mins in new[] { 5, 10, 15, 30 }) DefaultSnoozeCombo.Items.Add(mins);
        DefaultSnoozeCombo.SelectedItem = settings.DefaultSnoozeMinutes;

        StartupToggle.IsChecked = await StartupTaskService.IsEnabledAsync();
        var storeRes = await _storeService.RefreshLicenseAsync(this);
        StoreStatusMessage.Text = storeRes.Message;
        UpgradeStoreButton.Content = $"Subscribe on Microsoft Store ({storeRes.DisplayPrice})";
        _isInitializingControls = false;
    }

    private void RefreshAllViews()
    {
        RefreshTodayView();
        RefreshRoutinesView();
        RefreshHistoryView();
        RefreshProCard();
    }

    private void RefreshTodayView()
    {
        var now = DateTime.Now;
        var today = DateOnly.FromDateTime(now);
        int todayInt = NextTriggerCalculator.ToDateInt(today);
        int shiftMinutes = _db.GetTodayShiftMinutes(today);

        TodayDateText.Text = now.ToString("dddd, MMM d");
        ResetShiftButton.Visibility = shiftMinutes == 0 ? Visibility.Collapsed : Visibility.Visible;
        if (shiftMinutes != 0)
        {
            string sign = shiftMinutes > 0 ? "+" : "";
            ResetShiftButton.Content = $"Reset Shift ({sign}{shiftMinutes}m)";
        }

        var logs = _db.GetLogsForDateRange(todayInt, todayInt).ToDictionary(l => l.TaskId);
        var tasks = _db.GetAllTasks()
            .Where(t => t.RepeatRule == RepeatRule.Once
                ? (!t.OneTimeDateInt.HasValue || t.OneTimeDateInt.Value == todayInt)
                : NextTriggerCalculator.IsScheduledOnDate(t, today))
            .Where(t => t.IsEnabled || logs.ContainsKey(t.Id))
            .OrderBy(t => t.Hour)
            .ThenBy(t => t.Minute)
            .ToList();

        int doneCount = tasks.Count(t =>
            logs.TryGetValue(t.Id, out var log) &&
            log.Status is ScheduleStatus.DoneOnTime or ScheduleStatus.DoneLate);

        TodayProgressText.Text = $"{doneCount} / {tasks.Count} Tasks Done";
        TodayProgressBar.Value = tasks.Count == 0 ? 0 : (doneCount * 100.0) / tasks.Count;

        var nextPair = tasks
            .Where(t =>
            {
                if (!t.IsEnabled) return false;
                if (!logs.TryGetValue(t.Id, out var log)) return true;
                return log.Status is ScheduleStatus.Pending or ScheduleStatus.Snoozed;
            })
            .Select(t => (Task: t, Trigger: NextTriggerCalculator.FindNextMainTrigger(t, now, shiftMinutes, false)))
            .Where(x => x.Trigger.HasValue)
            .OrderBy(x => x.Trigger!.Value)
            .FirstOrDefault();

        NextUpText.Text = nextPair.Trigger.HasValue
            ? $"Next up: {nextPair.Task.Title} ({NextTriggerCalculator.FormatRemaining(now, nextPair.Trigger.Value)})"
            : "Next up: All remaining tasks completed or none scheduled";

        TodayListPanel.Children.Clear();
        if (tasks.Count == 0)
        {
            TodayListPanel.Children.Add(BuildEmptyTodayCard());
            return;
        }

        foreach (var task in tasks)
        {
            logs.TryGetValue(task.Id, out var log);
            TodayListPanel.Children.Add(BuildTodayTaskCard(task, log, today, shiftMinutes));
        }
    }

    private UIElement BuildEmptyTodayCard()
    {
        var border = new Border
        {
            Background = Brushes.White,
            BorderBrush = new SolidColorBrush(Color.FromRgb(226, 232, 240)),
            BorderThickness = new Thickness(1),
            CornerRadius = new CornerRadius(14),
            Padding = new Thickness(24)
        };
        var panel = new StackPanel { HorizontalAlignment = System.Windows.HorizontalAlignment.Center };
        panel.Children.Add(new TextBlock
        {
            Text = "No alarms scheduled for today yet.",
            FontSize = 17,
            FontWeight = FontWeights.Bold,
            Foreground = new SolidColorBrush(Color.FromRgb(15, 23, 42)),
            HorizontalAlignment = System.Windows.HorizontalAlignment.Center
        });
        panel.Children.Add(new TextBlock
        {
            Text = "Click '+ Add Work Alarm' above, or load a starter routine from the Routines tab.",
            Foreground = new SolidColorBrush(Color.FromRgb(100, 116, 139)),
            Margin = new Thickness(0, 6, 0, 14),
            HorizontalAlignment = System.Windows.HorizontalAlignment.Center
        });
        var btn = new Button
        {
            Content = "+ Add First Work Alarm",
            Background = new SolidColorBrush(Color.FromRgb(15, 23, 42)),
            Foreground = Brushes.White,
            BorderThickness = new Thickness(0),
            HorizontalAlignment = System.Windows.HorizontalAlignment.Center
        };
        btn.Click += OnAddTaskClick;
        panel.Children.Add(btn);
        border.Child = panel;
        return border;
    }

    private UIElement BuildTodayTaskCard(ScheduleTask task, CompletionLog? log, DateOnly today, int shiftMinutes)
    {
        var status = log?.Status ?? ScheduleStatus.Pending;
        bool isDone = status is ScheduleStatus.DoneOnTime or ScheduleStatus.DoneLate;
        bool isSkipped = status == ScheduleStatus.Skipped;

        var effectiveTime = NextTriggerCalculator.EffectiveTriggerOnDate(task, today, today, shiftMinutes);
        string timeLabel = NextTriggerCalculator.FormatTime12h(effectiveTime.Hour, effectiveTime.Minute);

        var card = new Border
        {
            Background = isDone || isSkipped
                ? new SolidColorBrush(Color.FromRgb(241, 245, 249))
                : Brushes.White,
            BorderBrush = new SolidColorBrush(Color.FromRgb(226, 232, 240)),
            BorderThickness = new Thickness(1),
            CornerRadius = new CornerRadius(12),
            Padding = new Thickness(14),
            Margin = new Thickness(0, 0, 0, 10)
        };

        var grid = new Grid();
        grid.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        grid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
        grid.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });

        var tickBtn = new Button
        {
            Content = isDone ? "✓" : "",
            Width = 34,
            Height = 34,
            Margin = new Thickness(0, 2, 14, 0),
            VerticalAlignment = System.Windows.VerticalAlignment.Top,
            Background = isDone
                ? new SolidColorBrush(Color.FromRgb(16, 185, 129))
                : Brushes.White,
            Foreground = Brushes.White,
            BorderBrush = new SolidColorBrush(isDone
                ? Color.FromRgb(16, 185, 129)
                : Color.FromRgb(148, 163, 184)),
            FontWeight = FontWeights.Bold
        };
        tickBtn.Click += (_, _) =>
        {
            if (isDone) _db.ResetTaskPending(task.Id, today);
            else _db.MarkTaskDone(task.Id, today);
            RefreshAllViews();
        };
        Grid.SetColumn(tickBtn, 0);
        grid.Children.Add(tickBtn);

        var body = new StackPanel();
        var topRow = new StackPanel { Orientation = Orientation.Horizontal };
        topRow.Children.Add(new TextBlock
        {
            Text = timeLabel,
            FontWeight = FontWeights.Bold,
            FontSize = 15,
            Foreground = CategoryColor(task.Category),
            Margin = new Thickness(0, 0, 10, 0)
        });
        topRow.Children.Add(new TextBlock
        {
            Text = $"{task.Category.ToLabel()}  •  {status.ToLabel()}",
            FontSize = 12,
            Foreground = new SolidColorBrush(Color.FromRgb(100, 116, 139)),
            VerticalAlignment = System.Windows.VerticalAlignment.Center
        });
        body.Children.Add(topRow);

        body.Children.Add(new TextBlock
        {
            Text = task.Title,
            FontSize = 16,
            FontWeight = FontWeights.SemiBold,
            Foreground = new SolidColorBrush(Color.FromRgb(15, 23, 42)),
            TextDecorations = isDone || isSkipped ? TextDecorations.Strikethrough : null,
            Margin = new Thickness(0, 3, 0, 3)
        });

        if (!string.IsNullOrWhiteSpace(task.Note))
        {
            body.Children.Add(new TextBlock
            {
                Text = task.Note,
                Foreground = new SolidColorBrush(Color.FromRgb(71, 85, 105)),
                TextWrapping = TextWrapping.Wrap,
                Margin = new Thickness(0, 0, 0, 4)
            });
        }

        string checklistJson = !string.IsNullOrWhiteSpace(log?.ChecklistSnapshotJson) && log.ChecklistSnapshotJson != "[]"
            ? log.ChecklistSnapshotJson
            : task.ChecklistJson;
        var steps = AppDatabase.DecodeChecklist(checklistJson);
        foreach (var step in steps)
        {
            var cb = new CheckBox
            {
                Content = step.Text,
                IsChecked = step.IsChecked,
                Foreground = new SolidColorBrush(Color.FromRgb(51, 65, 85)),
                Margin = new Thickness(0, 2, 0, 2)
            };
            cb.Checked += (_, _) => { _db.ToggleChecklistItem(task.Id, step.Id, today); RefreshAllViews(); };
            cb.Unchecked += (_, _) => { _db.ToggleChecklistItem(task.Id, step.Id, today); RefreshAllViews(); };
            body.Children.Add(cb);
        }

        if (!string.IsNullOrWhiteSpace(task.QuickLinkUrl))
        {
            var linkBtn = new Button
            {
                Content = "Open Attached Link / Folder",
                HorizontalAlignment = System.Windows.HorizontalAlignment.Left,
                Margin = new Thickness(0, 6, 0, 0),
                Background = new SolidColorBrush(Color.FromRgb(239, 246, 255)),
                Foreground = new SolidColorBrush(Color.FromRgb(29, 78, 216)),
                BorderThickness = new Thickness(0)
            };
            linkBtn.Click += (_, _) => OpenLinkOrFolder(task.QuickLinkUrl);
            body.Children.Add(linkBtn);
        }

        Grid.SetColumn(body, 1);
        grid.Children.Add(body);

        var actions = new StackPanel { Orientation = Orientation.Horizontal, VerticalAlignment = System.Windows.VerticalAlignment.Top };
        var editBtn = new Button { Content = "Edit", Margin = new Thickness(0, 0, 6, 0) };
        editBtn.Click += (_, _) => OpenEditor(task);
        var snoozeBtn = new Button { Content = "Snooze 10m", Margin = new Thickness(0, 0, 6, 0) };
        snoozeBtn.Click += (_, _) =>
        {
            _db.MarkTaskSnoozed(task.Id, today);
            _engine.ScheduleSnooze(task.Id, 10);
            RefreshAllViews();
        };
        var skipBtn = new Button { Content = "Skip" };
        skipBtn.Click += (_, _) =>
        {
            _db.MarkTaskSkipped(task.Id, today);
            RefreshAllViews();
        };
        actions.Children.Add(editBtn);
        actions.Children.Add(snoozeBtn);
        actions.Children.Add(skipBtn);
        Grid.SetColumn(actions, 2);
        grid.Children.Add(actions);

        card.Child = grid;
        return card;
    }

    private void RefreshRoutinesView()
    {
        var entitlement = _db.GetEntitlement();
        FreeQuotaLabel.Text = entitlement.HasFullProAccess
            ? "Unlimited Tasks Active"
            : $"{entitlement.ActiveTaskCount} / {entitlement.FreeTaskLimit} Free Active Tasks";

        TemplatesListPanel.Children.Clear();
        foreach (var tmpl in _db.GetTemplates())
        {
            int count = AppDatabase.DecodeTemplateTasks(tmpl.TasksJson).Count;
            var card = new Border
            {
                Background = Brushes.White,
                BorderBrush = new SolidColorBrush(Color.FromRgb(226, 232, 240)),
                BorderThickness = new Thickness(1),
                CornerRadius = new CornerRadius(12),
                Padding = new Thickness(14),
                Margin = new Thickness(0, 0, 0, 8)
            };
            var row = new Grid();
            row.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
            row.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });

            var info = new StackPanel();
            info.Children.Add(new TextBlock { Text = tmpl.Name, FontWeight = FontWeights.Bold, FontSize = 15 });
            info.Children.Add(new TextBlock { Text = $"{count} alarms • {tmpl.Description}", Foreground = new SolidColorBrush(Color.FromRgb(100, 116, 139)) });
            Grid.SetColumn(info, 0);
            row.Children.Add(info);

            var btns = new StackPanel { Orientation = Orientation.Horizontal };
            var loadBtn = new Button
            {
                Content = "Add to My Schedule",
                Background = new SolidColorBrush(Color.FromRgb(15, 23, 42)),
                Foreground = Brushes.White,
                BorderThickness = new Thickness(0),
                Margin = new Thickness(0, 0, 6, 0)
            };
            loadBtn.Click += (_, _) =>
            {
                int added = _db.ApplyTemplate(tmpl);
                if (added == 0)
                {
                    PromptProUpgrade("Free 5-task limit reached. Upgrade to Superbizz Pro ($2.00/year) to load full routines.");
                }
                else
                {
                    RefreshAllViews();
                    System.Windows.MessageBox.Show($"Loaded {added} alarm tasks from '{tmpl.Name}'.", "Superbizz Alarm Note");
                }
            };
            var delBtn = new Button { Content = "Delete" };
            delBtn.Click += (_, _) =>
            {
                _db.DeleteTemplate(tmpl.Id);
                RefreshAllViews();
            };
            btns.Children.Add(loadBtn);
            btns.Children.Add(delBtn);
            Grid.SetColumn(btns, 1);
            row.Children.Add(btns);

            card.Child = row;
            TemplatesListPanel.Children.Add(card);
        }

        AllTasksListPanel.Children.Clear();
        foreach (var task in _db.GetAllTasks())
        {
            var card = new Border
            {
                Background = Brushes.White,
                BorderBrush = new SolidColorBrush(Color.FromRgb(226, 232, 240)),
                BorderThickness = new Thickness(1),
                CornerRadius = new CornerRadius(12),
                Padding = new Thickness(12),
                Margin = new Thickness(0, 0, 0, 8)
            };
            var row = new Grid();
            row.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
            row.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });

            string repLabel = task.RepeatRule == RepeatRule.CustomDays
                ? DayOfWeekMask.ShortSummary(task.CustomDaysMask)
                : task.RepeatRule.ToLabel();

            var info = new StackPanel();
            info.Children.Add(new TextBlock
            {
                Text = $"{NextTriggerCalculator.FormatTime12h(task.Hour, task.Minute)}  •  {task.Title}",
                FontWeight = FontWeights.SemiBold,
                FontSize = 15
            });
            info.Children.Add(new TextBlock
            {
                Text = $"{task.Category.ToLabel()}  •  {repLabel}  •  {task.AlertMode.ToLabel()}",
                Foreground = new SolidColorBrush(Color.FromRgb(100, 116, 139)),
                FontSize = 12
            });
            Grid.SetColumn(info, 0);
            row.Children.Add(info);

            var controls = new StackPanel { Orientation = Orientation.Horizontal, VerticalAlignment = System.Windows.VerticalAlignment.Center };
            var enabledCheck = new CheckBox
            {
                Content = "Active",
                IsChecked = task.IsEnabled,
                VerticalAlignment = System.Windows.VerticalAlignment.Center,
                Margin = new Thickness(0, 0, 10, 0)
            };
            enabledCheck.Click += (_, _) =>
            {
                bool targetState = enabledCheck.IsChecked == true;
                if (targetState && !_db.GetEntitlement().CanCreateNewActiveTask)
                {
                    enabledCheck.IsChecked = false;
                    PromptProUpgrade("Free plan supports up to 5 active tasks. Unlock Superbizz Pro for $2.00/year.");
                    return;
                }
                task.IsEnabled = targetState;
                _db.SaveTask(task);
                RefreshAllViews();
            };
            var editBtn = new Button { Content = "Edit", Margin = new Thickness(0, 0, 6, 0) };
            editBtn.Click += (_, _) => OpenEditor(task);
            var delBtn = new Button { Content = "Delete" };
            delBtn.Click += (_, _) =>
            {
                _engine.CancelSnooze(task.Id);
                _db.DeleteTask(task.Id);
                RefreshAllViews();
            };
            controls.Children.Add(enabledCheck);
            controls.Children.Add(editBtn);
            controls.Children.Add(delBtn);
            Grid.SetColumn(controls, 1);
            row.Children.Add(controls);

            card.Child = row;
            AllTasksListPanel.Children.Add(card);
        }
    }

    private void RefreshHistoryView()
    {
        var today = DateOnly.FromDateTime(DateTime.Now);
        int start30 = NextTriggerCalculator.ToDateInt(today.AddDays(-29));
        int endToday = NextTriggerCalculator.ToDateInt(today);
        var logs = _db.GetLogsForDateRange(start30, endToday);

        int start7 = NextTriggerCalculator.ToDateInt(today.AddDays(-6));
        var weekLogs = logs.Where(l => l.DateInt >= start7).ToList();
        int weekDone = weekLogs.Count(l => l.Status is ScheduleStatus.DoneOnTime or ScheduleStatus.DoneLate);
        int weekOnTime = weekLogs.Count(l => l.Status == ScheduleStatus.DoneOnTime);
        int weekRate = weekLogs.Count == 0 ? 0 : (weekDone * 100) / weekLogs.Count;

        var grouped = logs.GroupBy(l => l.DateInt).ToDictionary(g => g.Key, g => g.ToList());
        int streak = 0;
        for (int offset = 0; offset < 30; offset++)
        {
            int dInt = NextTriggerCalculator.ToDateInt(today.AddDays(-offset));
            bool hadDone = grouped.TryGetValue(dInt, out var dl) &&
                dl.Any(l => l.Status is ScheduleStatus.DoneOnTime or ScheduleStatus.DoneLate);
            if (hadDone) streak++;
            else if (offset > 0) break;
        }

        HistoryWeekRateText.Text = $"{weekRate}%";
        HistoryOnTimeText.Text = weekOnTime.ToString();
        HistoryStreakText.Text = $"{streak}d";

        HistoryDaysPanel.Children.Clear();
        for (int offset = 0; offset < 14; offset++)
        {
            var d = today.AddDays(-offset);
            int dInt = NextTriggerCalculator.ToDateInt(d);
            bool selected = dInt == _selectedHistoryDateInt;

            var btn = new Button
            {
                Content = d.ToString("MMM d"),
                Margin = new Thickness(0, 0, 6, 6),
                Background = selected
                    ? new SolidColorBrush(Color.FromRgb(245, 158, 11))
                    : Brushes.White,
                Foreground = new SolidColorBrush(Color.FromRgb(15, 23, 42)),
                FontWeight = selected ? FontWeights.Bold : FontWeights.Normal
            };
            btn.Click += (_, _) =>
            {
                _selectedHistoryDateInt = dInt;
                RefreshHistoryView();
            };
            HistoryDaysPanel.Children.Add(btn);
        }

        var selDate = NextTriggerCalculator.FromDateInt(_selectedHistoryDateInt);
        HistoryDayHeaderText.Text = $"Tickmark Log for {selDate:dddd, MMM d}";
        HistoryLogsPanel.Children.Clear();

        if (!grouped.TryGetValue(_selectedHistoryDateInt, out var dayLogs) || dayLogs.Count == 0)
        {
            HistoryLogsPanel.Children.Add(new TextBlock
            {
                Text = "No tickmark activity recorded for this day.",
                Foreground = new SolidColorBrush(Color.FromRgb(100, 116, 139))
            });
            return;
        }

        foreach (var log in dayLogs)
        {
            var border = new Border
            {
                Background = Brushes.White,
                BorderBrush = new SolidColorBrush(Color.FromRgb(226, 232, 240)),
                BorderThickness = new Thickness(1),
                CornerRadius = new CornerRadius(10),
                Padding = new Thickness(12),
                Margin = new Thickness(0, 0, 0, 8)
            };
            var sp = new StackPanel();
            sp.Children.Add(new TextBlock
            {
                Text = $"{NextTriggerCalculator.FormatTime12h(log.ScheduledHour, log.ScheduledMinute)}  •  {log.TaskTitleSnapshot}",
                FontWeight = FontWeights.SemiBold,
                FontSize = 14
            });
            sp.Children.Add(new TextBlock
            {
                Text = $"{log.Status.ToLabel()}" + (log.SnoozeCount > 0 ? $" • Snoozed {log.SnoozeCount}x" : ""),
                Foreground = new SolidColorBrush(Color.FromRgb(71, 85, 105)),
                FontSize = 12
            });
            border.Child = sp;
            HistoryLogsPanel.Children.Add(border);
        }
    }

    private void RefreshProCard()
    {
        var ent = _db.GetEntitlement();
        ProStatusTitle.Text = ent switch
        {
            { IsProSubscribed: true } => "Superbizz Pro Active (Microsoft Store)",
            { IsTrialActive: true } => $"14-Day Free Pro Trial ({ent.TrialDaysRemaining} days left)",
            _ => $"Free Plan ({ent.ActiveTaskCount} / {ent.FreeTaskLimit} active tasks)"
        };
        UpgradeStoreButton.Visibility = ent.IsProSubscribed ? Visibility.Collapsed : Visibility.Visible;
    }

    private void OnEngineAlarmTriggered(object? sender, AlarmFiredEventArgs e)
    {
        Dispatcher.Invoke(() =>
        {
            var settings = _db.GetSettings();
            _activePopup?.Close();
            _soundPlayer.Play(e.Task.AlertMode, e.Task.Title, e.Task.Note, settings.RecordingSafeMode);

            _activePopup = new AlarmPopupWindow(
                task: e.Task,
                db: _db,
                soundPlayer: _soundPlayer,
                isPreAlert: e.IsPreAlert,
                isTestAlarm: e.IsTestAlarm,
                recordingSafeMode: settings.RecordingSafeMode,
                onSnoozeRequested: (taskId, mins) => _engine.ScheduleSnooze(taskId, mins),
                onCompletedOrDismissed: () =>
                {
                    _activePopup = null;
                    RefreshAllViews();
                }
            );
            _activePopup.Show();
            _activePopup.Activate();
        });
    }

    private void OnEndOfDayTriggered(object? sender, string summary)
    {
        Dispatcher.Invoke(() =>
        {
            _trayIcon?.ShowBalloonTip(4000, "Superbizz Daily Check-in", summary, WinForms.ToolTipIcon.Info);
        });
    }

    private void OnAddTaskClick(object sender, RoutedEventArgs e) => OpenEditor(null);

    private void OpenEditor(ScheduleTask? existing)
    {
        var ent = _db.GetEntitlement();
        if (existing is null && !ent.CanCreateNewActiveTask)
        {
            PromptProUpgrade("Free plan allows up to 5 active tasks. Unlock Superbizz Pro for $2.00/year to add unlimited tasks.");
            return;
        }

        var dlg = new TaskEditorWindow(existing, ent.CanUseProFeatures) { Owner = this };
        if (dlg.ShowDialog() == true && dlg.SavedTask is not null)
        {
            _db.SaveTask(dlg.SavedTask);
            RefreshAllViews();
        }
    }

    private void OnShift15Click(object sender, RoutedEventArgs e)
    {
        _db.AddTodayShiftMinutes(15);
        RefreshAllViews();
    }

    private void OnShift30Click(object sender, RoutedEventArgs e)
    {
        _db.AddTodayShiftMinutes(30);
        RefreshAllViews();
    }

    private void OnResetShiftClick(object sender, RoutedEventArgs e)
    {
        _db.ResetTodayShift();
        RefreshAllViews();
    }

    private void OnRecordingModeChanged(object sender, RoutedEventArgs e)
    {
        if (_isInitializingControls) return;
        bool safe = RecordingModeToggle.IsChecked == true;
        _db.SetSetting("recording_safe_mode", safe ? "true" : "false");
    }

    private void OnSaveCurrentTemplateClick(object sender, RoutedEventArgs e)
    {
        if (!_db.GetEntitlement().CanUseProFeatures)
        {
            PromptProUpgrade("Saving custom routine templates requires Superbizz Pro ($2.00/year).");
            return;
        }

        var tasks = _db.GetAllTasks();
        if (tasks.Count == 0)
        {
            System.Windows.MessageBox.Show("Add at least one alarm before saving a template.", "Empty Schedule");
            return;
        }

        string name = $"Routine {DateTime.Now:MMM d HH:mm}";
        var specs = tasks.Select(t => new TemplateTaskSpec
        {
            Title = t.Title,
            Note = t.Note,
            ChecklistTexts = AppDatabase.DecodeChecklist(t.ChecklistJson).Select(c => c.Text).ToList(),
            Category = t.Category,
            Hour = t.Hour,
            Minute = t.Minute,
            DurationMinutes = t.DurationMinutes,
            PreAlertMinutes = t.PreAlertMinutes,
            RepeatRule = t.RepeatRule,
            CustomDaysMask = t.CustomDaysMask,
            AlertMode = t.AlertMode,
            QuickLinkUrl = t.QuickLinkUrl
        });

        _db.SaveTemplate(new RoutineTemplate
        {
            Name = name,
            Description = $"Saved from {tasks.Count} active alarms",
            TasksJson = AppDatabase.EncodeTemplateTasks(specs)
        });
        RefreshAllViews();
        System.Windows.MessageBox.Show($"Saved template '{name}'.", "Template Saved");
    }

    private async void OnPurchaseStoreProClick(object sender, RoutedEventArgs e)
    {
        var result = await _storeService.PurchaseProAsync(this);
        StoreStatusMessage.Text = result.Message;
        RefreshAllViews();
    }

    private async void OnRefreshStoreLicenseClick(object sender, RoutedEventArgs e)
    {
        var result = await _storeService.RefreshLicenseAsync(this);
        StoreStatusMessage.Text = result.Message;
        RefreshAllViews();
    }

    private async void OnStartupToggleClick(object sender, RoutedEventArgs e)
    {
        if (_isInitializingControls) return;
        bool want = StartupToggle.IsChecked == true;
        var res = await StartupTaskService.SetEnabledAsync(want);
        StartupToggle.IsChecked = res.Enabled;
        StoreStatusMessage.Text = res.StatusMessage;
    }

    private void OnEodToggleClick(object sender, RoutedEventArgs e)
    {
        if (_isInitializingControls) return;
        _db.SetSetting("eod_enabled", EodReviewToggle.IsChecked == true ? "true" : "false");
    }

    private void OnDefaultSnoozeChanged(object sender, SelectionChangedEventArgs e)
    {
        if (_isInitializingControls) return;
        if (DefaultSnoozeCombo.SelectedItem is int mins)
        {
            _db.SetSetting("default_snooze_minutes", mins.ToString());
        }
    }

    private void OnTestAlarmClick(object sender, RoutedEventArgs e)
    {
        _engine.ScheduleDiagnosticTest(delaySeconds: 5);
        System.Windows.MessageBox.Show("Test alarm will appear in 5 seconds.", "Superbizz Test");
    }

    private void OnExportBackupClick(object sender, RoutedEventArgs e)
    {
        using var dlg = new WinForms.SaveFileDialog
        {
            Filter = "JSON Files (*.json)|*.json",
            FileName = $"superbizz-windows-backup-{DateTime.Now:yyyy-MM-dd}.json"
        };
        if (dlg.ShowDialog() == WinForms.DialogResult.OK)
        {
            File.WriteAllText(dlg.FileName, ScheduleBackupService.ExportJson(_db));
            System.Windows.MessageBox.Show("Schedule backup saved successfully.", "Backup Exported");
        }
    }

    private void OnImportBackupClick(object sender, RoutedEventArgs e)
    {
        using var dlg = new WinForms.OpenFileDialog
        {
            Filter = "JSON Files (*.json)|*.json|All Files (*.*)|*.*"
        };
        if (dlg.ShowDialog() == WinForms.DialogResult.OK)
        {
            try
            {
                int imported = ScheduleBackupService.ImportJson(_db, File.ReadAllText(dlg.FileName), replaceExisting: false);
                RefreshAllViews();
                System.Windows.MessageBox.Show($"Imported {imported} alarm tasks.", "Backup Restored");
            }
            catch (Exception ex)
            {
                System.Windows.MessageBox.Show($"Failed to import backup: {ex.Message}", "Import Error");
            }
        }
    }

    private void PromptProUpgrade(string reason)
    {
        var answer = System.Windows.MessageBox.Show(
            $"{reason}\n\nWould you like to view the Microsoft Store Pro option ($2.00/year)?",
            "Superbizz Pro",
            MessageBoxButton.YesNo,
            MessageBoxImage.Information
        );
        if (answer == MessageBoxResult.Yes)
        {
            MainTabs.SelectedIndex = 3;
        }
    }

    private static void OpenLinkOrFolder(string rawUrl)
    {
        try
        {
            Process.Start(new ProcessStartInfo
            {
                FileName = rawUrl.Trim(),
                UseShellExecute = true
            });
        }
        catch (Exception ex)
        {
            System.Windows.MessageBox.Show($"Could not open link: {ex.Message}", "Superbizz Alarm Note");
        }
    }

    private static SolidColorBrush CategoryColor(TaskCategory category) => category switch
    {
        TaskCategory.Work => new SolidColorBrush(Color.FromRgb(59, 130, 246)),
        TaskCategory.Creator => new SolidColorBrush(Color.FromRgb(139, 92, 246)),
        TaskCategory.Coding => new SolidColorBrush(Color.FromRgb(6, 182, 212)),
        TaskCategory.Personal => new SolidColorBrush(Color.FromRgb(249, 115, 22)),
        _ => new SolidColorBrush(Color.FromRgb(59, 130, 246))
    };
}
