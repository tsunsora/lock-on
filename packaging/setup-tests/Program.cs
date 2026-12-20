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
string preferred = Path.Combine(root, "Programs", "Lock On");
string legacy = Path.Combine(root, "Programs", "Lock On Native");
Check(fresh.Folder == Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
    "Programs", "Lock On"), "Default installation folder");
Check(SetupPlan.SuggestedFolder(preferred, legacy) == preferred, "Clean installation");
Directory.CreateDirectory(Path.Combine(legacy, "data", "native-profile"));
File.WriteAllText(Path.Combine(legacy, "data", "native-profile", "native.sqlite"), "fixture");
string retained = SetupPlan.SuggestedFolder(preferred, legacy);
Check(retained == legacy && SetupPlan.Create(target, null, retained, false).Folder == legacy, "Retained library");
fresh.CheckDestination(retained);
Check(SetupPlan.Create(target, prior, legacy, false).Folder == legacy, "Preserve old registered path");
Directory.CreateDirectory(Path.Combine(preferred, "data", "native-profile"));
File.WriteAllText(Path.Combine(preferred, "data", "native-profile", "native.sqlite"), "fixture");
Check(SetupPlan.SuggestedFolder(preferred, legacy) == preferred, "Prefer current library");
File.WriteAllText(Path.Combine(legacy, "Lock On.exe"), "fixture");
Check(SetupPlan.SuggestedFolder(path, legacy) == path, "Leave a portable copy alone");
Check(fresh.Action == Operation.Install && !fresh.Desktop, "Desktop default");
Check(fresh.Properties(path + "\\", true).EndsWith($"DESKTOPSHORTCUT=1 INSTALLDIR=\"{path}\""), "Custom destination");
Check(update.Action == Operation.Update && update.Desktop && update.Folder == path, "Preserve existing choices");
Check(update.Properties(path, false).EndsWith("DESKTOPSHORTCUT=0"), "Explicit opt-out");
Check(repair.Action == Operation.Repair && repair.Properties(path, false).EndsWith("REINSTALL=ALL REINSTALLMODE=vau"), "Repair");
Check(SetupPlan.Create(target, prior with { Version = new(26, 12, 38) }, null, false).Folder == Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
    "Programs", "Lock On Native"), "Legacy path");
Reject(() => SetupPlan.Create(target, prior, null, false));
Reject(() => SetupPlan.Create(target, prior with { Version = target.Version }, path, false));
Reject(() => SetupPlan.Create(target, prior with { Version = new(26, 12, 57) }, path, false));
string registered = prior.Version.ToString();
string asset = $"LockOn-{target.Version}-setup.exe";
string cached = Path.Combine(path, "data", "app-updates", asset);
update.CheckUpdate(registered, path.ToLowerInvariant() + "\\", asset, cached);
var mixedPath = SetupPlan.Create(target, prior, path.Replace(@"\Card Games\", @"/Card Games\") + "/", true);
mixedPath.CheckUpdate(registered, path, asset, cached);
Reject(() => mixedPath.CheckUpdate(registered, path, asset, Path.Combine(root, asset)));
Check(update.Properties(path, update.Desktop).EndsWith("DESKTOPSHORTCUT=1"), "Keep shortcut on update");
var withoutLink = SetupPlan.Create(target, prior, path, false);
withoutLink.CheckUpdate(registered, path, asset, cached);
Check(withoutLink.Properties(path, withoutLink.Desktop).EndsWith("DESKTOPSHORTCUT=0"), "Keep deleted shortcut off");
Check(update != SetupPlan.Create(target, prior with { Code = Guid.NewGuid() }, path, true), "Replaced installation detected");
Check(update != SetupPlan.Create(target, prior with { Version = new(26, 12, 54) }, path, true), "Changed version detected");
Reject(() => fresh.CheckUpdate(registered, fresh.Folder, asset, Path.Combine(fresh.Folder, "data", "app-updates", asset)));
Reject(() => repair.CheckUpdate(target.Version.ToString(), path, asset, cached));
Reject(() => update.CheckUpdate(null, path, asset, cached));
Reject(() => update.CheckUpdate("26.12.54", path, asset, cached));
Reject(() => update.CheckUpdate(registered, null, asset, cached));
Reject(() => update.CheckUpdate(registered, root, asset, Path.Combine(root, "data", "app-updates", asset)));
Reject(() => update.CheckUpdate(registered, path, null, cached));
Reject(() => update.CheckUpdate(registered, path, "LockOn-26.12.57-setup.exe", cached));
Reject(() => update.CheckUpdate(registered, path, asset, null));
Reject(() => update.CheckUpdate(registered, path, asset, Path.Combine(path, asset)));
Reject(() => update.CheckUpdate(registered, path, asset, cached + ".exe"));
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
            string file = Path.Combine(output, "Programs", "Lock On", "Lock On.exe");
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
