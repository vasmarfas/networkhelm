using System;
using System.Drawing;
using System.IO;
using System.Reflection;
using System.Runtime.InteropServices;
using System.Windows.Forms;
using Microsoft.Web.WebView2.Core;
using Microsoft.Web.WebView2.WinForms;

[assembly: AssemblyTitle("NetworkHelm LuCI WebView2 host")]
[assembly: AssemblyProduct("NetworkHelm")]
[assembly: AssemblyDescription("Displays OpenWrt service pages in NetworkHelm windows")]

sealed class LuciWeb : Form {
    [StructLayout(LayoutKind.Sequential)]
    struct Rect { public int Left, Top, Right, Bottom; }

    [DllImport("user32.dll")] static extern IntPtr SetParent(IntPtr child, IntPtr parent);
    [DllImport("user32.dll")] static extern IntPtr GetParent(IntPtr child);
    [DllImport("user32.dll")] static extern bool GetClientRect(IntPtr window, out Rect bounds);
    [DllImport("user32.dll")] static extern bool GetWindowRect(IntPtr window, out Rect bounds);
    [DllImport("user32.dll")] static extern int MapWindowPoints(IntPtr from, IntPtr to, ref Rect bounds, uint count);
    [DllImport("user32.dll")] static extern bool SetWindowPos(IntPtr window, IntPtr after, int x, int y, int width, int height, uint flags);
    [DllImport("user32.dll")] static extern bool SetProcessDpiAwarenessContext(IntPtr context);
    [DllImport("user32.dll")] static extern bool SetProcessDPIAware();
    [DllImport("user32.dll")] static extern uint GetWindowThreadProcessId(IntPtr window, out uint pid);

    readonly WebView2 browser = new WebView2 { Dock = DockStyle.Fill };
    readonly Timer resize = new Timer { Interval = 120 };
    readonly IntPtr parent;
    readonly uint process;
    readonly Uri site;
    readonly bool allowUntrusted;

    [STAThread]
    static int Main(string[] args) {
        long handle;
        uint pid, owner;
        Uri url;
        if (args.Length != 2 || !long.TryParse(args[0], out handle) || !uint.TryParse(args[1], out pid) ||
            handle == 0 || GetWindowThreadProcessId(new IntPtr(handle), out owner) == 0 || owner != pid ||
            !Uri.TryCreate(Console.ReadLine(), UriKind.Absolute, out url) || url.UserInfo.Length != 0 ||
            (url.Scheme != "https" && url.Scheme != "http") ||
            !(url.AbsolutePath.StartsWith("/cgi-bin/luci/", StringComparison.Ordinal) || url.AbsolutePath == "/" || url.AbsolutePath == "/ui/"))
            return 1;
        try {
            SetProcessDpiAwarenessContext(new IntPtr(-4));
        } catch (EntryPointNotFoundException) {
            SetProcessDPIAware();
        }
        Application.EnableVisualStyles();
        using (var form = new LuciWeb(new IntPtr(handle), pid, url)) {
            Application.Run(form);
        }
        return Environment.ExitCode;
    }

    LuciWeb(IntPtr window, uint pid, Uri url) {
        parent = window;
        process = pid;
        site = url;
        allowUntrusted = site.Scheme == "https" && Console.ReadLine() == "true";
        AutoScaleMode = AutoScaleMode.None;
        FormBorderStyle = FormBorderStyle.None;
        ShowInTaskbar = false;
        StartPosition = FormStartPosition.Manual;
        Bounds = new Rectangle(0, 0, 1, 1);
        Controls.Add(browser);
        resize.Tick += delegate { Fit(); };
    }

    protected override bool ShowWithoutActivation { get { return true; } }

    protected override CreateParams CreateParams {
        get {
            var parameters = base.CreateParams;
            parameters.Style = (parameters.Style & ~unchecked((int)0x80000000)) | 0x40000000;
            parameters.Parent = parent;
            return parameters;
        }
    }

    bool Fit() {
        Rect bounds, current;
        uint pid;
        if (GetWindowThreadProcessId(parent, out pid) == 0 || process != pid || !GetClientRect(parent, out bounds)) {
            Close();
            return false;
        }
        if (GetParent(Handle) != parent) SetParent(Handle, parent);
        if (GetParent(Handle) != parent || !GetWindowRect(Handle, out current)) {
            Fail();
            return false;
        }
        MapWindowPoints(IntPtr.Zero, parent, ref current, 2);
        if (current.Left == 0 && current.Top == 0 && current.Right == bounds.Right && current.Bottom == bounds.Bottom) return true;
        const uint noZOrder = 0x0004, noActivate = 0x0010;
        if (!SetWindowPos(Handle, IntPtr.Zero, 0, 0, bounds.Right, bounds.Bottom, noZOrder | noActivate)) {
            Fail();
            return false;
        }
        return true;
    }

    protected override async void OnLoad(EventArgs args) {
        base.OnLoad(args);
        if (!Fit()) return;
        resize.Start();
        try {
            var folder = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "NetworkHelm", "LuCI");
            var env = await CoreWebView2Environment.CreateAsync(null, folder);
            if (IsDisposed) return;
            var options = env.CreateCoreWebView2ControllerOptions();
            options.IsInPrivateModeEnabled = true;
            options.ProfileName = "panel" + Guid.NewGuid().ToString("N");
            await browser.EnsureCoreWebView2Async(env, options);
            if (IsDisposed) return;
            var web = browser.CoreWebView2;
            web.Settings.AreHostObjectsAllowed = false;
            web.Settings.IsWebMessageEnabled = false;
            web.Settings.IsPasswordAutosaveEnabled = false;
            web.Settings.IsGeneralAutofillEnabled = false;
            web.ServerCertificateErrorDetected += delegate(object sender, CoreWebView2ServerCertificateErrorDetectedEventArgs e) {
                Uri target;
                bool local = allowUntrusted && Uri.TryCreate(e.RequestUri, UriKind.Absolute, out target) &&
                    target.UserInfo.Length == 0 && target.Scheme == site.Scheme && target.Host == site.Host && target.Port == site.Port;
                e.Action = local ? CoreWebView2ServerCertificateErrorAction.AlwaysAllow : CoreWebView2ServerCertificateErrorAction.Cancel;
            };
            web.NavigationStarting += delegate(object sender, CoreWebView2NavigationStartingEventArgs e) {
                Uri target;
                if (!Uri.TryCreate(e.Uri, UriKind.Absolute, out target) || target.UserInfo.Length != 0 ||
                    target.Scheme != site.Scheme || target.Host != site.Host || target.Port != site.Port) e.Cancel = true;
            };
            web.NewWindowRequested += delegate(object sender, CoreWebView2NewWindowRequestedEventArgs e) { e.Handled = true; };
            web.NavigationCompleted += delegate(object sender, CoreWebView2NavigationCompletedEventArgs e) {
                if (!e.IsSuccess && e.WebErrorStatus != CoreWebView2WebErrorStatus.OperationCanceled && e.HttpStatusCode != 403 && e.HttpStatusCode != 401)
                    BeginInvoke(new Action(Fail));
            };
            web.ProcessFailed += delegate { BeginInvoke(new Action(Fail)); };
            web.Navigate(site.AbsoluteUri);
        } catch (WebView2RuntimeNotFoundException) {
            Environment.ExitCode = 2;
            if (!IsDisposed) Close();
        } catch (Exception) {
            Fail();
        }
    }

    void Fail() {
        Environment.ExitCode = 1;
        if (!IsDisposed) Close();
    }

    protected override void OnFormClosed(FormClosedEventArgs e) {
        resize.Dispose();
        base.OnFormClosed(e);
    }
}
