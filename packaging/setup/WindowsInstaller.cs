using System.ComponentModel;
using System.Runtime.InteropServices;
using System.Security.Cryptography;
using System.Text;

namespace LockOnSetup;

// Windows Installer owns file replacement, shortcut registration and rollback.
// The interactive wizard and in-app updates use the same verified package.
internal static class WindowsInstaller
{
    private const string Family = "{A01B66CC-35BB-4ED5-B8C7-A29930488CDB}";
    private const uint NoMoreItems = 259;
    private const uint UiNone = 2;
    private const uint ActionStart = 0x08000000, ActionData = 0x09000000, Progress = 0x0A000000;
    private delegate int RecordHandler(nint context, uint message, uint record);

    [DllImport("msi.dll", CharSet = CharSet.Unicode)]
    private static extern uint MsiEnumRelatedProducts(string family, uint reserved, uint index, StringBuilder product);

    [DllImport("msi.dll", CharSet = CharSet.Unicode)]
    private static extern uint MsiGetProductInfo(string product, string property, StringBuilder value, ref uint length);

    [DllImport("msi.dll")]
    private static extern uint MsiSetInternalUI(uint level, nint owner);

    [DllImport("msi.dll")]
    private static extern uint MsiSetExternalUIRecord(RecordHandler? handler, uint filter, nint context, nint previous);

    [DllImport("msi.dll")]
    private static extern int MsiRecordGetInteger(uint record, uint field);

    [DllImport("msi.dll", CharSet = CharSet.Unicode)]
    private static extern uint MsiInstallProduct(string path, string options);

    internal static Product? FindInstalled()
    {
        var product = new StringBuilder(39);
        uint result = MsiEnumRelatedProducts(Family, 0, 0, product);
        if (result == NoMoreItems) return null;
        if (result != 0) throw new Win32Exception((int)result);
        var version = new StringBuilder(64);
        uint length = (uint)version.Capacity;
        result = MsiGetProductInfo(product.ToString(), "VersionString", version, ref length);
        if (result != 0) throw new Win32Exception((int)result);
        if (MsiEnumRelatedProducts(Family, 0, 1, new StringBuilder(39)) != NoMoreItems)
            throw new InvalidOperationException("Multiple Lock On installations found. Check Installed apps in Windows Settings.");
        return new(Guid.Parse(product.ToString()), Version.Parse(version.ToString()));
    }

    internal static FileStream VerifyPackage(string file, string expectedHash)
    {
        var stream = File.OpenRead(file);
        try
        {
            if (Convert.ToHexString(SHA256.HashData(stream)) != expectedHash)
                throw new InvalidDataException("The installer is damaged. Download Lock On Setup again.");
            return stream;
        }
        catch
        {
            stream.Dispose();
            throw;
        }
    }

    internal static FileStream? LockProfile(string folder)
    {
        string file = Path.Combine(folder, "data", "native-profile", "app.lock");
        try { return File.Open(file, FileMode.Open, FileAccess.Write, FileShare.None); }
        catch (FileNotFoundException) { return null; }
        catch (DirectoryNotFoundException) { return null; }
        catch (IOException error) { throw new IOException("Close Lock On, then try again.", error); }
    }

    internal static int ApplyUpdate(SetupPlan plan, IProgress<int>? progress, CancellationToken cancel)
    {
        try { return Apply(plan, plan.Folder, plan.Desktop, progress, cancel, fromApp: true) ? 3010 : 0; }
        catch (OperationCanceledException) { return 1602; }
        catch { return 1603; }
    }

    internal static bool Apply(SetupPlan plan, string path, bool desktop, IProgress<int>? progress,
        CancellationToken cancel, bool fromApp = false)
    {
        plan.CheckDestination(path);
        using var source = VerifyPackage(Path.Combine(AppContext.BaseDirectory, "LockOn.msi"), SetupPlan.Metadata("MsiHash"));
        using var profile = LockProfile(path);
        if ((fromApp && profile is null) || SetupPlan.Detect(fromApp) != plan)
            throw new InvalidOperationException("Your installation changed. Reopen setup to refresh it.");
        return RunMsi(source.Name, plan.Properties(path, desktop), progress, cancel);
    }

    internal static bool RunMsi(string package, string options, IProgress<int>? progress, CancellationToken cancel)
    {
        cancel.ThrowIfCancellationRequested();
        var meter = new MsiProgress();
        bool cancelSent = false;
        int Handle(nint context, uint message, uint record)
        {
            if (cancel.IsCancellationRequested && !cancelSent)
            {
                cancelSent = true;
                return 2; // IDCANCEL requests a normal MSI rollback.
            }
            switch (message & 0xff000000)
            {
                case ActionStart: meter.StartAction(); break;
                case ActionData: meter.AdvanceAction(); break;
                case Progress:
                    meter.Read(MsiRecordGetInteger(record, 1), MsiRecordGetInteger(record, 2),
                        MsiRecordGetInteger(record, 3), MsiRecordGetInteger(record, 4));
                    break;
            }
            if (meter.NextPercent() is int percent) progress?.Report(percent);
            return 1;
        }

        // This process hosts one installation at a time. Keep the callback rooted
        // until Windows Installer has finished, including a possible rollback.
        RecordHandler handler = Handle;
        uint previous = MsiSetInternalUI(UiNone, 0);
        try
        {
            uint result = MsiSetExternalUIRecord(handler, 0x700, 0, 0);
            if (result != 0) throw new Win32Exception((int)result);
            result = MsiInstallProduct(package, options);
            return result switch
            {
                0 => false,
                3010 => true,
                1602 => throw new OperationCanceledException(),
                1618 => throw new InvalidOperationException("Another installation is running. Wait for it to finish, then try again."),
                1603 => throw new InvalidOperationException("Close Lock On and check that the install folder is writable and has enough free space."),
                _ => throw new Win32Exception((int)result)
            };
        }
        finally
        {
            MsiSetExternalUIRecord(null, 0, 0, 0);
            MsiSetInternalUI(previous, 0);
            GC.KeepAlive(handler);
        }
    }
}

// INSTALLMESSAGE_PROGRESS can reset for script generation, execution and
// rollback. Only report forward execution, leaving 100% for successful return.
internal sealed class MsiProgress
{
    private long total, current;
    private int perItem, reported = -1;
    private bool executing;

    internal void StartAction() => perItem = 0;
    internal void AdvanceAction() => current += perItem;

    internal void Read(int kind, int ticks, int flag, int script)
    {
        switch (kind)
        {
            case 0:
                executing = flag == 0 && script == 0;
                total = ticks;
                current = perItem = 0;
                break;
            case 1: perItem = flag == 1 ? ticks : 0; break;
            case 2: current += ticks; break;
            case 3: total += ticks; break;
        }
    }

    internal int? NextPercent()
    {
        if (!executing || total <= 0) return null;
        int value = (int)Math.Clamp(current * 100 / total, 0, 99);
        if (value <= reported) return null;
        reported = value;
        return value;
    }
}
