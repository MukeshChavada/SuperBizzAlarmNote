using System.Windows;

namespace SuperbizzAlarmNote.App;

public partial class App : System.Windows.Application
{
    private Mutex? _singleInstanceMutex;

    protected override void OnStartup(StartupEventArgs e)
    {
        bool createdNew;
        _singleInstanceMutex = new Mutex(true, "SuperbizzAlarmNote_SingleInstance", out createdNew);
        if (!createdNew)
        {
            System.Windows.MessageBox.Show(
                "Superbizz Alarm Note is already running in the Windows System Tray.",
                "Superbizz Alarm Note"
            );
            Shutdown();
            return;
        }

        base.OnStartup(e);
        bool startMinimizedToTray = e.Args.Any(a => a.Equals("--tray", StringComparison.OrdinalIgnoreCase));
        var mainWindow = new MainWindow(startMinimizedToTray);
        MainWindow = mainWindow;
        if (!startMinimizedToTray)
        {
            mainWindow.Show();
        }
    }

    protected override void OnExit(ExitEventArgs e)
    {
        _singleInstanceMutex?.Dispose();
        base.OnExit(e);
    }
}
