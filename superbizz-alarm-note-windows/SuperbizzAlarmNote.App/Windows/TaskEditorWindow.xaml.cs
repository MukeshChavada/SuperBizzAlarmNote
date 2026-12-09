using System.Collections.ObjectModel;
using System.Windows;
using System.Windows.Controls;
using SuperbizzAlarmNote.Core.Models;
using SuperbizzAlarmNote.Core.Services;
using SuperbizzAlarmNote.Core.Storage;
using WinForms = System.Windows.Forms;

namespace SuperbizzAlarmNote.App.Windows;

public partial class TaskEditorWindow : Window
{
    private readonly ScheduleTask _task;
    private readonly bool _canUsePro;
    private readonly ObservableCollection<ChecklistItem> _steps = new();

    public ScheduleTask? SavedTask { get; private set; }

    public TaskEditorWindow(ScheduleTask? existing, bool canUsePro)
    {
        InitializeComponent();
        _canUsePro = canUsePro;
        _task = existing is null
            ? new ScheduleTask
            {
                Hour = (DateTime.Now.Hour + 1) % 24,
                Minute = 0,
                RepeatRule = RepeatRule.Daily
            }
            : new ScheduleTask
            {
                Id = existing.Id,
                Title = existing.Title,
                Note = existing.Note,
                ChecklistJson = existing.ChecklistJson,
                Category = existing.Category,
                Hour = existing.Hour,
                Minute = existing.Minute,
                DurationMinutes = existing.DurationMinutes,
                PreAlertMinutes = existing.PreAlertMinutes,
                RepeatRule = existing.RepeatRule,
                CustomDaysMask = existing.CustomDaysMask,
                OneTimeDateInt = existing.OneTimeDateInt,
                AlertMode = existing.AlertMode,
                QuickLinkUrl = existing.QuickLinkUrl,
                IsEnabled = existing.IsEnabled,
                CreatedAtUnixMs = existing.CreatedAtUnixMs
            };

        HeaderText.Text = _task.Id == 0 ? "New Schedule Alarm" : "Edit Schedule Alarm";
        PopulateControls();
    }

    private void PopulateControls()
    {
        TitleBox.Text = _task.Title;
        NoteBox.Text = _task.Note;
        QuickLinkBox.Text = _task.QuickLinkUrl;

        for (int h = 1; h <= 12; h++) HourCombo.Items.Add(h.ToString());
        for (int m = 0; m < 60; m += 5) MinuteCombo.Items.Add(m.ToString("D2"));
        if (_task.Minute % 5 != 0) MinuteCombo.Items.Add(_task.Minute.ToString("D2"));
        PeriodCombo.Items.Add("AM");
        PeriodCombo.Items.Add("PM");

        int h12 = _task.Hour % 12;
        if (h12 == 0) h12 = 12;
        HourCombo.SelectedItem = h12.ToString();
        MinuteCombo.SelectedItem = _task.Minute.ToString("D2");
        PeriodCombo.SelectedItem = _task.Hour >= 12 ? "PM" : "AM";

        foreach (int d in new[] { 15, 30, 45, 60, 90, 120 })
            DurationCombo.Items.Add($"{d} min");
        DurationCombo.SelectedItem = $"{_task.DurationMinutes} min";
        if (DurationCombo.SelectedItem is null) DurationCombo.SelectedIndex = 1;

        foreach (var cat in Enum.GetValues<TaskCategory>())
            CategoryCombo.Items.Add(new ComboItem<TaskCategory>(cat, cat.ToLabel()));
        CategoryCombo.SelectedIndex = (int)_task.Category;

        foreach (var rep in Enum.GetValues<RepeatRule>())
            RepeatCombo.Items.Add(new ComboItem<RepeatRule>(rep, rep.ToLabel()));
        RepeatCombo.SelectedIndex = (int)_task.RepeatRule;

        foreach (var mode in Enum.GetValues<AlertMode>())
        {
            string suffix = mode == AlertMode.VoiceTts && !_canUsePro ? " (Pro)" : string.Empty;
            AlertModeCombo.Items.Add(new ComboItem<AlertMode>(mode, mode.ToLabel() + suffix));
        }
        AlertModeCombo.SelectedIndex = (int)_task.AlertMode;

        foreach (int pre in new[] { 0, 5, 10, 15 })
        {
            string label = pre == 0 ? "None" : $"{pre}m before" + (!_canUsePro ? " (Pro)" : "");
            PreAlertCombo.Items.Add(new ComboItem<int>(pre, label));
        }
        PreAlertCombo.SelectedIndex = _task.PreAlertMinutes switch
        {
            5 => 1,
            10 => 2,
            15 => 3,
            _ => 0
        };

        MonBox.IsChecked = DayOfWeekMask.Contains(_task.CustomDaysMask, DayOfWeek.Monday);
        TueBox.IsChecked = DayOfWeekMask.Contains(_task.CustomDaysMask, DayOfWeek.Tuesday);
        WedBox.IsChecked = DayOfWeekMask.Contains(_task.CustomDaysMask, DayOfWeek.Wednesday);
        ThuBox.IsChecked = DayOfWeekMask.Contains(_task.CustomDaysMask, DayOfWeek.Thursday);
        FriBox.IsChecked = DayOfWeekMask.Contains(_task.CustomDaysMask, DayOfWeek.Friday);
        SatBox.IsChecked = DayOfWeekMask.Contains(_task.CustomDaysMask, DayOfWeek.Saturday);
        SunBox.IsChecked = DayOfWeekMask.Contains(_task.CustomDaysMask, DayOfWeek.Sunday);
        UpdateCustomDaysVisibility();

        foreach (var item in AppDatabase.DecodeChecklist(_task.ChecklistJson))
            _steps.Add(item);
        StepsListBox.ItemsSource = _steps;
        StepsListBox.DisplayMemberPath = nameof(ChecklistItem.Text);
        StepsListBox.MouseDoubleClick += (_, _) =>
        {
            if (StepsListBox.SelectedItem is ChecklistItem sel) _steps.Remove(sel);
        };
    }

    private void OnRepeatChanged(object sender, SelectionChangedEventArgs e) => UpdateCustomDaysVisibility();

    private void UpdateCustomDaysVisibility()
    {
        if (RepeatCombo.SelectedItem is ComboItem<RepeatRule> sel)
        {
            CustomDaysPanel.Visibility = sel.Value == RepeatRule.CustomDays
                ? Visibility.Visible
                : Visibility.Collapsed;
        }
    }

    private void OnAddStepClick(object sender, RoutedEventArgs e)
    {
        string text = NewStepBox.Text.Trim();
        if (string.IsNullOrEmpty(text)) return;
        _steps.Add(new ChecklistItem(Guid.NewGuid().ToString(), text, false));
        NewStepBox.Clear();
    }

    private void OnBrowseFileClick(object sender, RoutedEventArgs e)
    {
        using var dlg = new WinForms.OpenFileDialog
        {
            Title = "Select App, Script, or Document to Open with Alarm"
        };
        if (dlg.ShowDialog() == WinForms.DialogResult.OK)
        {
            QuickLinkBox.Text = dlg.FileName;
        }
    }

    private void OnSaveClick(object sender, RoutedEventArgs e)
    {
        string title = TitleBox.Text.Trim();
        if (string.IsNullOrEmpty(title))
        {
            System.Windows.MessageBox.Show("Please enter a task title.", "Missing Title");
            return;
        }

        int h12 = int.Parse(HourCombo.SelectedItem?.ToString() ?? "9");
        int min = int.Parse(MinuteCombo.SelectedItem?.ToString() ?? "0");
        bool isPm = PeriodCombo.SelectedItem?.ToString() == "PM";
        int h24 = (h12 % 12) + (isPm ? 12 : 0);

        int dur = int.Parse((DurationCombo.SelectedItem?.ToString() ?? "30 min").Split(' ')[0]);
        var cat = (CategoryCombo.SelectedItem as ComboItem<TaskCategory>)?.Value ?? TaskCategory.Work;
        var rep = (RepeatCombo.SelectedItem as ComboItem<RepeatRule>)?.Value ?? RepeatRule.Daily;
        var mode = (AlertModeCombo.SelectedItem as ComboItem<AlertMode>)?.Value ?? AlertMode.SoundAndPopup;
        int pre = (PreAlertCombo.SelectedItem as ComboItem<int>)?.Value ?? 0;

        if ((mode == AlertMode.VoiceTts || pre > 0) && !_canUsePro)
        {
            System.Windows.MessageBox.Show(
                "Voice TTS alerts and Early Pre-Alerts require Superbizz Pro ($2.00/year). Switching to standard alarm.",
                "Pro Feature"
            );
            if (mode == AlertMode.VoiceTts) mode = AlertMode.SoundAndPopup;
            pre = 0;
        }

        int mask = 0;
        mask = DayOfWeekMask.WithDay(mask, DayOfWeek.Monday, MonBox.IsChecked == true);
        mask = DayOfWeekMask.WithDay(mask, DayOfWeek.Tuesday, TueBox.IsChecked == true);
        mask = DayOfWeekMask.WithDay(mask, DayOfWeek.Wednesday, WedBox.IsChecked == true);
        mask = DayOfWeekMask.WithDay(mask, DayOfWeek.Thursday, ThuBox.IsChecked == true);
        mask = DayOfWeekMask.WithDay(mask, DayOfWeek.Friday, FriBox.IsChecked == true);
        mask = DayOfWeekMask.WithDay(mask, DayOfWeek.Saturday, SatBox.IsChecked == true);
        mask = DayOfWeekMask.WithDay(mask, DayOfWeek.Sunday, SunBox.IsChecked == true);

        _task.Title = title;
        _task.Note = NoteBox.Text.Trim();
        _task.ChecklistJson = AppDatabase.EncodeChecklist(_steps);
        _task.Hour = h24;
        _task.Minute = min;
        _task.DurationMinutes = dur;
        _task.Category = cat;
        _task.RepeatRule = rep;
        _task.CustomDaysMask = mask;
        _task.OneTimeDateInt = rep == RepeatRule.Once
            ? (_task.OneTimeDateInt ?? NextTriggerCalculator.ToDateInt(DateOnly.FromDateTime(DateTime.Now)))
            : null;
        _task.AlertMode = mode;
        _task.PreAlertMinutes = pre;
        _task.QuickLinkUrl = QuickLinkBox.Text.Trim();

        SavedTask = _task;
        DialogResult = true;
        Close();
    }

    private void OnCancelClick(object sender, RoutedEventArgs e)
    {
        DialogResult = false;
        Close();
    }

    private sealed record ComboItem<T>(T Value, string Display)
    {
        public override string ToString() => Display;
    }
}
