using System.Reflection;
using Microsoft.Win32;

namespace LockOnSetup;

internal enum Operation { Install, Update, Repair }

internal sealed record Product(Guid Code, Version Version);
internal sealed record SetupPlan(Product Target, Operation Action, string Folder, bool Desktop, Product? Installed)
{
    private static readonly string Programs = Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "Programs");
    internal static readonly string DefaultFolder = Path.Combine(Programs, "Lock On");
    internal static readonly string LegacyFolder = Path.Combine(Programs, "Lock On Native");

    // Uninstall keeps the profile beside the executable. Suggest its location
    // on reinstall so an existing library doesn't appear empty.
    internal static string SuggestedFolder(string preferred, string legacy)
    {
        static bool HasProfile(string folder) => File.Exists(
            Path.Combine(folder, "data", "native-profile", "native.sqlite"));
        return !HasProfile(preferred) && HasProfile(legacy) && !File.Exists(Path.Combine(legacy, "Lock On.exe"))
            ? legacy : preferred;
    }

    internal static string Metadata(string key) => typeof(SetupPlan).Assembly
        .GetCustomAttributes<AssemblyMetadataAttribute>().Single(a => a.Key == key).Value!;

    internal static SetupPlan Detect(bool fromApp = false)
    {
        var version = typeof(SetupPlan).Assembly.GetName().Version!;
        var target = new Product(Guid.Parse(Metadata("ProductCode")), Version.Parse(version.ToString(3)));
        var installed = WindowsInstaller.FindInstalled();
        if (installed is null)
        {
            if (fromApp) throw new InvalidOperationException("Lock On is no longer installed.");
            return Create(target, null, SuggestedFolder(DefaultFolder, LegacyFolder), false);
        }

        using var key = Registry.CurrentUser.OpenSubKey(@"Software\Lock On\Native");
        string? folder = key?.GetValue("InstallDir") as string;
        // The earlier installers registered Start and Desktop together. A user
        // may have deleted the link or installed the old Kotlin app alongside it.
        bool HasLink(string marker, string desktopMarker, string name) => key?.GetValue(marker) != null &&
            (folder is null || key.GetValue(desktopMarker) != null) &&
            File.Exists(Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.DesktopDirectory), name));
        bool desktop = HasLink("Shortcuts", "DesktopShortcut", "Lock On.lnk") || HasLink("SideBySideShortcuts", "SideDesktopShortcut", "Lock On (Rust).lnk");
        var plan = Create(target, installed, folder, desktop);
        if (fromApp)
        {
            if (folder is null) throw new InvalidOperationException("Missing Lock On installation folder.");
            plan.CheckUpdate(key?.GetValue("Version") as string, Environment.GetEnvironmentVariable("LOCKON_ROOT"),
                Environment.GetEnvironmentVariable("LOCKON_ASSET"), Environment.ProcessPath);
        }
        return plan;
    }

    internal void CheckUpdate(string? registeredVersion, string? root, string? asset, string? executable)
    {
        // Never turn a stale update request into an install, repair or move.
        string folder = ValidateFolder(Folder);
        if (Action != Operation.Update || Installed is null || Installed.Version >= Target.Version ||
            registeredVersion != Installed.Version.ToString() ||
            root is null || !folder.Equals(ValidateFolder(root), StringComparison.OrdinalIgnoreCase))
            throw new InvalidOperationException("The installed copy of Lock On changed.");
        string expected = $"LockOn-{Target.Version}-setup.exe";
        string cached = Path.Combine(folder, "data", "app-updates", expected);
        if (asset != expected || !cached.Equals(executable, StringComparison.OrdinalIgnoreCase))
            throw new InvalidOperationException("Unexpected Lock On update package.");
    }

    internal static SetupPlan Create(Product target, Product? installed, string? folder, bool shortcut)
    {
        if (installed is null)
            return new(target, Operation.Install, folder ?? DefaultFolder, false, null);
        if (installed.Version > target.Version)
            throw new InvalidOperationException($"Lock On {installed.Version} is newer. Use the latest installer.");
        if (installed.Version == target.Version && installed.Code != target.Code)
            throw new InvalidOperationException("This version is already installed from another package. Use the original installer to repair it.");
        // Before 26.12.39 the MSI had a fixed location and no InstallDir value.
        if (folder is null && installed.Version >= new Version(26, 12, 39))
            throw new InvalidOperationException("Windows lost the installation folder. Check Lock On in Installed apps before continuing.");
        return new(target, installed.Code == target.Code ? Operation.Repair : Operation.Update,
            folder ?? LegacyFolder, shortcut, installed);
    }

    internal static string ValidateFolder(string value)
    {
        string path = value.Trim();
        if (!Path.IsPathFullyQualified(path) || !char.IsAsciiLetter(path[0]) ||
            path[1] != ':' || path[2..].IndexOfAny(['"', '<', '>', '|', '?', '*', ':']) >= 0 || path.Any(char.IsControl))
            throw new ArgumentException("Choose a full path on a local drive.");
        // GetFullPath can silently change "Games.\Lock On" into "Games\Lock On".
        if (path.Split('\\', '/').Any(s => s.EndsWith(' ') || s.EndsWith('.')))
            throw new ArgumentException("Folder names cannot end with a period or space.");
        path = Path.TrimEndingDirectorySeparator(Path.GetFullPath(path));
        if (path.Length <= 3 || File.Exists(path))
            throw new ArgumentException("Choose a folder for Lock On inside the drive.");
        if (Path.Combine(path, "data", "artwork", new string('0', 64)).Length >= 260)
            throw new ArgumentException("Choose a shorter folder path to fit the offline artwork.");
        return path;
    }

    internal void CheckDestination(string path)
    {
        // A previous uninstall can leave a profile and downloaded updates.
        // Never mix a new installation with unrelated files or a portable copy.
        foreach (string sub in new[] { "", "data", "data/app-updates", "data/artwork", "data/native-profile", "licenses" })
        {
            var entry = new DirectoryInfo(Path.Combine(path, sub));
            if (entry.LinkTarget != null || File.Exists(entry.FullName))
                throw new IOException("Choose an install location without linked folders or conflicting files.");
        }
        if (Action != Operation.Install || !Directory.Exists(path)) return;
        string data = Path.Combine(path, "data");
        if (Directory.EnumerateFileSystemEntries(path).Any(p => !p.Equals(data, StringComparison.OrdinalIgnoreCase))
            || File.Exists(Path.Combine(data, "catalog.json"))
            || (Directory.Exists(data) && Directory.EnumerateFileSystemEntries(data).Any()
                && !Directory.Exists(Path.Combine(data, "native-profile"))))
            throw new IOException("This folder is in use. Choose an empty folder or create a new one for Lock On.");
    }

    internal string Properties(string path, bool desktop)
    {
        const string common = "REBOOT=ReallySuppress MSIRESTARTMANAGERCONTROL=Disable";
        if (Action == Operation.Repair)
            return common + " REINSTALL=ALL REINSTALLMODE=vau";
        // An empty DESKTOPSHORTCUT asks KeepDesktop to infer it again. A zero
        // is an explicit opt-out, even when upgrading with an existing link.
        string options = common + " DESKTOPSHORTCUT=" + (desktop ? "1" : "0");
        return Action == Operation.Install ? options + $" INSTALLDIR=\"{ValidateFolder(path)}\"" : options;
    }
}
