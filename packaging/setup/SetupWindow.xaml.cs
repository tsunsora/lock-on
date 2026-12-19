using System.Diagnostics;
using System.Runtime.InteropServices;
using Microsoft.UI;
using Microsoft.UI.Composition.SystemBackdrops;
using Microsoft.UI.Windowing;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Media.Imaging;
using Microsoft.Windows.Storage.Pickers;
using Windows.Graphics;

namespace LockOnSetup;

public sealed partial class SetupWindow : Window
{
    private readonly SetupPlan? plan;
    private CancellationTokenSource? operation;
    private bool complete;

    [DllImport("user32.dll")]
    private static extern uint GetDpiForWindow(nint window);

    public SetupWindow()
    {
        InitializeComponent();
        Title = Caption.Title;
        ExtendsContentIntoTitleBar = true;
        SetTitleBar(Caption);
        Root.Loaded += (_, _) => MatchCaptionTheme();
        Root.ActualThemeChanged += (_, _) => MatchCaptionTheme();
        if (MicaController.IsSupported())
        {
            SystemBackdrop = new MicaBackdrop();
            Root.Background = null;
        }
        string icon = Path.Combine(AppContext.BaseDirectory, "LockOn.ico");
        AppWindow.SetIcon(icon);
        Caption.IconSource = new ImageIconSource { ImageSource = new BitmapImage(new Uri(icon)) };
        AppWindow.Closing += (_, e) => e.Cancel = operation != null;
        try
        {
            plan = Program.Update ?? SetupPlan.Detect();
            Heading.Text = $"Lock On {plan.Target.Version}";
            Summary.Text = plan.Action switch
            {
                Operation.Install => "Install for this account and add Lock On to the Start menu.",
                Operation.Update => "Update Lock On in its current folder. Your decks and settings stay in place.",
                _ => "Reinstall the app files without changing your decks or settings."
            };
            Folder.Text = plan.Folder;
            if (plan.Action != Operation.Install)
            {
                Folder.Header = "Installed in";
                Folder.IsReadOnly = true;
                Browse.Visibility = Visibility.Collapsed;
            }
            Shortcut.IsChecked = plan.Desktop;
            if (plan.Action == Operation.Repair) Shortcut.Visibility = Visibility.Collapsed;
            Primary.Content = plan.Action.ToString();
            if (Program.Update != null)
            {
                Options.Visibility = Visibility.Collapsed;
                Primary.IsEnabled = false;
                Summary.Text = "Your decks and settings will stay in place.";
                Root.Loaded += StartUpdate;
            }
        }
        catch (Exception error) when (Program.Update == null)
        {
            Heading.Text = "Setup unavailable";
            Summary.Text = error.Message;
            Options.Visibility = Visibility.Collapsed;
            Finish("No changes made.");
        }

        int height = Program.Update != null ? 230 : plan?.Action switch { null => 270, Operation.Repair => 320, _ => 356 };
        var area = DisplayArea.GetFromWindowId(AppWindow.Id, DisplayAreaFallback.Primary).WorkArea;
        double dpi = GetDpiForWindow(Win32Interop.GetWindowFromWindowId(AppWindow.Id)) / 96d;
        int w = Math.Min(area.Width, (int)Math.Round(600 * dpi));
        int h = Math.Min(area.Height, (int)Math.Round(height * dpi));
        AppWindow.MoveAndResize(new RectInt32(area.X + (area.Width - w) / 2, area.Y + (area.Height - h) / 2, w, h));
        if (AppWindow.Presenter is OverlappedPresenter presenter)
            presenter.IsMaximizable = presenter.IsResizable = false;
    }

    private void MatchCaptionTheme() => AppWindow.TitleBar.PreferredTheme =
        Root.ActualTheme == ElementTheme.Dark ? TitleBarTheme.Dark : TitleBarTheme.Light;

    private void StartUpdate(object sender, RoutedEventArgs args)
    {
        Root.Loaded -= StartUpdate;
        Primary.IsEnabled = true;
        RunSetup(sender, args);
    }

    private async void ChooseFolder(object sender, RoutedEventArgs args)
    {
        try
        {
            var picker = new FolderPicker(AppWindow.Id);
            string path = Folder.Text.Trim();
            if (Directory.Exists(path)) picker.SuggestedFolder = path;
            else if (Directory.Exists(Path.GetDirectoryName(path))) picker.SuggestedFolder = Path.GetDirectoryName(path);
            var selected = await picker.PickSingleFolderAsync();
            if (selected != null) Folder.Text = selected.Path;
        }
        catch (Exception error) { await ShowError("Couldn’t open the folder picker", error); }
    }

    private async Task ShowError(string title, Exception error)
    {
        await new ContentDialog
        {
            XamlRoot = Root.XamlRoot,
            Title = title,
            Content = error.Message,
            CloseButtonText = "OK"
        }.ShowAsync();
    }

    private void Finish(string status)
    {
        complete = true;
        Progress.IsIndeterminate = false;
        Progress.Value = plan is null ? 0 : 100;
        Status.Text = status;
        Primary.Content = "Close";
        Primary.IsEnabled = true;
    }

    private async void RunSetup(object sender, RoutedEventArgs args)
    {
        if (complete || plan is null)
        {
            Close();
            return;
        }
        if (operation != null)
        {
            Primary.IsEnabled = false;
            Status.Text = "Canceling…";
            operation.Cancel();
            return;
        }

        using var request = new CancellationTokenSource();
        try
        {
            operation = request;
            Folder.IsEnabled = Browse.IsEnabled = Shortcut.IsEnabled = Launch.IsEnabled = false;
            Primary.Content = "Cancel";
            Progress.IsIndeterminate = true;
            Status.Text = "Checking the installer…";
            var updates = new Progress<int>(percent =>
            {
                if (operation != request || request.IsCancellationRequested || complete) return;
                Progress.IsIndeterminate = false;
                Progress.Value = percent;
                Status.Text = plan.Action switch
                {
                    Operation.Install => $"Installing Lock On · {percent}%",
                    Operation.Update => $"Updating Lock On · {percent}%",
                    _ => $"Repairing Lock On · {percent}%"
                };
            });
            if (Program.Update != null)
            {
                Program.UpdateResult = await Task.Run(() => WindowsInstaller.ApplyUpdate(plan, updates, request.Token));
                return;
            }
            string path = SetupPlan.ValidateFolder(Folder.Text);
            bool desktop = Shortcut.IsChecked == true;
            bool restart = await Task.Run(() => WindowsInstaller.Apply(plan, path, desktop, updates, request.Token));
            Finish(restart ? "Restart Windows to finish setup." : "Lock On is ready.");
            if (!restart && Launch.IsChecked == true)
            {
                using var app = Process.Start(new ProcessStartInfo(Path.Combine(path, "Lock On.exe"))
                    { WorkingDirectory = path, UseShellExecute = false });
            }
        }
        catch (Exception) when (Program.Update != null)
        {
            Program.UpdateResult = 1603;
        }
        catch (OperationCanceledException)
        {
            Status.Text = "Setup canceled.";
        }
        catch (Exception error)
        {
            Status.Text = complete ? "Open Lock On from the Start menu." : "Setup couldn’t continue.";
            await ShowError(complete ? "Couldn’t open Lock On" : "Check setup", error);
        }
        finally
        {
            operation = null;
            if (Program.Update != null) Close();
            else if (!complete)
            {
                Folder.IsEnabled = Browse.IsEnabled = Shortcut.IsEnabled = Launch.IsEnabled = true;
                Primary.IsEnabled = true;
                Primary.Content = plan.Action.ToString();
                Progress.IsIndeterminate = false;
                Progress.Value = 0;
            }
        }
    }
}
