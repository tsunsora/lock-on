using Microsoft.UI.Xaml;

namespace LockOnSetup;

internal static class Program
{
    internal static SetupPlan? Update { get; private set; }
    // Closing the progress window before the installer finishes is never success.
    internal static int UpdateResult { get; set; } = 1602;

    [STAThread]
    private static int Main(string[] args)
    {
        if (args.Length == 0)
        {
            XamlGeneratedProgram.XamlGeneratedMain();
            return 0;
        }
        if (args is not (["--update"] or ["--update", "--silent"])) return 87;
        try
        {
            Update = SetupPlan.Detect(fromApp: true);
            // Exit-time updates must not initialize XAML or create a window.
            if (args.Length == 2)
                return WindowsInstaller.ApplyUpdate(Update, null, CancellationToken.None);
            XamlGeneratedProgram.XamlGeneratedMain();
            return UpdateResult;
        }
        catch { return 1603; }
    }
}

public partial class App : Application
{
    private SetupWindow? window;

    public App() => InitializeComponent();

    protected override void OnLaunched(LaunchActivatedEventArgs args)
    {
        window = new SetupWindow();
        window.Activate();
    }
}
