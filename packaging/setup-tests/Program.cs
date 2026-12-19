using LockOnSetup;

// Exercise the decisions made before Windows Installer runs. The optional
// extraction check is equivalent to msiexec /a and never registers the app.
int count = 0;
void Check(bool ok, string message)
{
    if (!ok) throw new Exception(message);
    count++;
}

void Reject(Action action)
{
    try { action(); }
    catch (Exception e) when (e is ArgumentException or InvalidOperationException or IOException or InvalidDataException)
    {
        count++;
        return;
    }
    throw new Exception("Unsafe setup choice was accepted.");
}

var target = new Product(Guid.NewGuid(), new Version(26, 12, 56));
var prior = new Product(Guid.NewGuid(), new Version(26, 12, 55));
string root = Path.GetFullPath(Path.Combine("local", "setup-test-" + Guid.NewGuid().ToString("N")));
string path = Path.Combine(root, "Card Games", "Lock On");
var fresh = SetupPlan.Create(target, null, null, true);
var update = SetupPlan.Create(target, prior, path, true);
var repair = SetupPlan.Create(target, target, path, false);
Check(fresh.Action == Operation.Install && !fresh.Desktop, "Desktop default");
Check(fresh.Properties(path + "\\", true).EndsWith($"DESKTOPSHORTCUT=1 INSTALLDIR=\"{path}\""), "Custom destination");
Check(update.Action == Operation.Update && update.Desktop && update.Folder == path, "Preserve existing choices");
Check(update.Properties(path, false).EndsWith("DESKTOPSHORTCUT=0"), "Explicit opt-out");
Check(repair.Action == Operation.Repair && repair.Properties(path, false).EndsWith("REINSTALL=ALL REINSTALLMODE=vau"), "Repair");
Check(SetupPlan.Create(target, prior with { Version = new(26, 12, 38) }, null, false).Folder == SetupPlan.DefaultFolder, "Legacy path");
Reject(() => SetupPlan.Create(target, prior, null, false));
Reject(() => SetupPlan.Create(target, prior with { Version = target.Version }, path, false));
Reject(() => SetupPlan.Create(target, prior with { Version = new(26, 12, 57) }, path, false));
foreach (string invalid in new[] { "", @"C:\", "relative", @"\\server\data", @"C:\bad?", @"C:\demo\..", "C:\\path\" PARAM=1", @"C:\dir.\sub", @"C:\" + new string('x', 200) })
    Reject(() => SetupPlan.ValidateFolder(invalid));

fresh.CheckDestination(path);
Directory.CreateDirectory(Path.Combine(path, "data", "native-profile"));
fresh.CheckDestination(path);
Check(WindowsInstaller.LockProfile(path) == null, "Unused profile");
string profileLock = Path.Combine(path, "data", "native-profile", "app.lock");
using (File.Create(profileLock))
    Reject(() => WindowsInstaller.LockProfile(path));
using (var locked = WindowsInstaller.LockProfile(path))
    Check(locked != null, "Released profile lock");
Reject(() => WindowsInstaller.VerifyPackage(profileLock, "wrong checksum"));
using (var verified = WindowsInstaller.VerifyPackage(profileLock,
    Convert.ToHexString(System.Security.Cryptography.SHA256.HashData(Array.Empty<byte>()))))
    Reject(() => File.OpenWrite(profileLock));
File.WriteAllText(Path.Combine(path, "data", "catalog.json"), "fixture");
Reject(() => fresh.CheckDestination(path));
update.CheckDestination(path);
File.WriteAllText(Path.Combine(root, "Read me.txt"), "fixture");
Reject(() => fresh.CheckDestination(root));

var meter = new MsiProgress();
meter.Read(0, 100, 0, 1);
meter.Read(3, 100, 0, 0);
Check(meter.NextPercent() == null, "No script progress");
meter.Read(0, 100, 0, 0);
meter.Read(2, 25, 0, 0);
Check(meter.NextPercent() == 25 && meter.NextPercent() == null, "Report each percentage once");
meter.Read(1, 5, 1, 0);
meter.AdvanceAction();
meter.StartAction();
meter.AdvanceAction();
Check(meter.NextPercent() == 30, "Item ticks stop at the next action");
meter.Read(2, 80, 0, 0);
Check(meter.NextPercent() == 99, "Keep completion for success");
meter.Read(0, 20, 1, 0);
Check(meter.NextPercent() == null, "No forward updates during rollback");
Console.WriteLine($"{count} setup checks passed.");

if (args is ["--extract", string msi])
{
    var before = WindowsInstaller.FindInstalled();
    foreach (bool cancel in new[] { true, false })
    {
        string output = Path.Combine(root, cancel ? "Cancel test" : "Full extraction");
        using var request = new CancellationTokenSource();
        var progress = new ExtractionProgress(cancel ? request : null);
        try
        {
            WindowsInstaller.RunMsi(Path.GetFullPath(msi), $"ACTION=ADMIN TARGETDIR=\"{output}\"",
                progress, request.Token);
            Check(!cancel, "Cancellation was ignored");
            string file = Path.Combine(output, "Programs", "Lock On Native", "Lock On.exe");
            Check(File.Exists(file) && progress.Last > 0, "Missing executable or progress");
            Console.WriteLine($"Extracted to {output}, progress reached {progress.Last}%.");
        }
        catch (OperationCanceledException) when (cancel && request.IsCancellationRequested)
        {
            Console.WriteLine($"Canceled extraction at {progress.Last}%.");
        }
        Check(before == WindowsInstaller.FindInstalled(), "Installed product changed");
    }
}

sealed class ExtractionProgress(CancellationTokenSource? cancellation) : IProgress<int>
{
    internal int Last { get; private set; }
    public void Report(int value)
    {
        Last = value;
        if (value >= 10) cancellation?.Cancel();
    }
}
