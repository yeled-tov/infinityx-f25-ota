// What is connected to the computer, and what it says about itself. Only questions here: nothing in this file changes a phone.
using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Globalization;
using System.Management;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading;

namespace F25Flasher
{
    public enum Mode { None, NoDebugging, Unauthorized, Offline, Android, Recovery, NoDriver, Fastboot, Fastbootd, Many }

    public sealed class Phone
    {
        public Mode Mode; public string Serial = "";
        // from Android
        public string Model = "", Release = "", Build = "", Board = ""; public int Update, Battery = -1, Accounts; public bool? UnlockAllowed; public bool Locked, Ours, Looks;
        // from its bootloader
        public string Product = "", Slot = ""; public bool? Unlocked; public bool? BatteryGood; public int Volts;

        // the name of the board of the F25 in its bootloader. Nothing is written to a phone that says something else
        public static readonly string[] Boards = { "AGN_4313R_RD_MX12832_69U_GMS" };
        public bool IsF25 { get { return Array.IndexOf(Boards, Product.ToUpperInvariant()) >= 0; } }
    }

    // One run of adb or fastboot
    public sealed class Answer { public int Code; public string Text = ""; public bool TimedOut; public bool Ok { get { return Code == 0 && !TimedOut; } } }

    public static class Cli
    {
        static readonly object gate = new object();
        static readonly List<Process> running = new List<Process>();

        public static Answer Adb(int seconds, params string[] a) { return Tool(Tools.Adb, seconds, null, null, a); }
        public static Answer Fastboot(int seconds, params string[] a) { return Tool(Tools.Fastboot, seconds, null, null, a); }

        // heard: every piece of text as it comes. seconds: without a word from the program
        public static Answer Tool(string exe, int seconds, Action<string> heard, Func<bool> stop, params string[] args)
        {
            StringBuilder line = new StringBuilder();
            foreach (string x in args) { if (line.Length > 0) line.Append(' '); line.Append(x.IndexOf(' ') >= 0 || x == "" ? "\"" + x + "\"" : x); }
            Answer r = new Answer(); StringBuilder all = new StringBuilder(); DateTime last = DateTime.UtcNow;
            ProcessStartInfo i = new ProcessStartInfo(exe, line.ToString()) { UseShellExecute = false, CreateNoWindow = true, RedirectStandardError = true, RedirectStandardOutput = true, RedirectStandardInput = true,
                                                                              StandardErrorEncoding = Encoding.UTF8, StandardOutputEncoding = Encoding.UTF8, WorkingDirectory = System.IO.Path.GetDirectoryName(exe) };
            using (Process p = new Process { StartInfo = i })
            {
                try { p.Start(); }
                catch (System.ComponentModel.Win32Exception e)
                {
                    App.Log(exe + ": " + e.Message);
                    throw new Trouble("כלי הצריבה לא נפתח", "ייתכן שתוכנת האנטי־וירוס חוסמת את adb.exe או את fastboot.exe. מאשרים אותם שם, סוגרים את התוכנה ופותחים שוב.", e);
                }
                lock (gate) running.Add(p);
                p.StandardInput.Close();
                ThreadStart[] both =
                {
                    delegate { Read(p.StandardOutput, all, heard, delegate { last = DateTime.UtcNow; }); },
                    delegate { Read(p.StandardError, all, heard, delegate { last = DateTime.UtcNow; }); }
                };
                Thread[] t = new Thread[2];
                for (int n = 0; n < 2; n++) { t[n] = new Thread(both[n]) { IsBackground = true }; t[n].Start(); }
                try
                {
                    while (!p.WaitForExit(100))
                        if ((DateTime.UtcNow - last).TotalSeconds > seconds || stop != null && stop())
                        {
                            r.TimedOut = true;
                            try { p.Kill(); } catch (InvalidOperationException) { } catch (System.ComponentModel.Win32Exception) { }
                            p.WaitForExit(3000); break;
                        }
                    // the server that "adb" leaves behind keeps the pipes open: no longer than a moment for the rest
                    foreach (Thread x in t) x.Join(700);
                    r.Code = r.TimedOut ? -1 : p.ExitCode;
                }
                finally { lock (gate) running.Remove(p); }
            }
            lock (all) r.Text = all.ToString().Replace("\r", "");
            return r;
        }

        static void Read(System.IO.StreamReader s, StringBuilder all, Action<string> heard, Action alive)
        {
            char[] b = new char[4096]; int n;
            try
            {
                while ((n = s.Read(b, 0, b.Length)) > 0)
                {
                    string x = new string(b, 0, n); alive();
                    lock (all) { all.Append(x); if (heard != null) heard(x); }
                }
            }
            catch (System.IO.IOException) { } catch (ObjectDisposedException) { } catch (InvalidOperationException) { }
        }

        public static void Quiet()                             // the program closes
        {
            lock (gate) foreach (Process p in running) try { p.Kill(); } catch (InvalidOperationException) { } catch (System.ComponentModel.Win32Exception) { }
        }
    }

    public static class Look
    {
        static string lastSaid = "";
        static void Say(string s) { if (s != lastSaid) { lastSaid = s; App.Log(s); } }

        // Who is there now. A few short questions; the details come from Details()
        public static Phone Now()
        {
            Phone r = new Phone(); List<Phone> found = new List<Phone>();
            foreach (string l in Cli.Fastboot(8, "devices").Text.Split('\n'))
            {
                Match m = Regex.Match(l, @"^(\S+)\s+(?:Android\s+)?(fastbootd?)\b", RegexOptions.IgnoreCase);
                if (m.Success) found.Add(new Phone { Serial = m.Groups[1].Value, Mode = m.Groups[2].Value.ToLowerInvariant() == "fastboot" ? Mode.Fastboot : Mode.Fastbootd });
            }
            foreach (string l in Cli.Adb(20, "devices").Text.Split('\n'))
            {
                Match m = Regex.Match(l, @"^(\S+)\t(device|unauthorized|offline|recovery|sideload|rescue|authorizing|connecting)\b");
                if (!m.Success || m.Groups[1].Value.StartsWith("emulator-") || m.Groups[1].Value.Contains(":") || m.Groups[1].Value.Contains("._adb")) continue;     // only by cable
                string s = m.Groups[2].Value;
                found.Add(new Phone { Serial = m.Groups[1].Value, Mode = s == "device" ? Mode.Android : s == "unauthorized" || s == "authorizing" ? Mode.Unauthorized : s == "offline" || s == "connecting" ? Mode.Offline : Mode.Recovery });
            }
            foreach (Phone x in found) App.Hide(x.Serial);
            if (found.Count == 1) r = found[0];
            else if (found.Count > 1) r.Mode = Mode.Many;
            else r.Mode = Usb();
            Say("connected: " + r.Mode + (found.Count > 1 ? " " + found.Count : ""));
            return r;
        }

        // Nothing answers: does Windows see a phone at all?
        static Mode Usb()
        {
            if (Tools.Fixed != null)
            {
                string f = System.IO.Path.Combine(Tools.Fixed, "usb.txt");
                if (!System.IO.File.Exists(f)) return Mode.None;
                return (Mode)Enum.Parse(typeof(Mode), System.IO.File.ReadAllText(f).Trim());
            }
            try
            {
                Mode r = Mode.None;
                using (ManagementObjectSearcher q = new ManagementObjectSearcher(@"root\CIMV2", @"SELECT PNPDeviceID, ConfigManagerErrorCode FROM Win32_PnPEntity WHERE PNPDeviceID LIKE 'USB\\VID_18D1%' OR PNPDeviceID LIKE 'USB\\VID_0E8D%'"))
                using (ManagementObjectCollection c = q.Get())
                    foreach (ManagementBaseObject o in c)
                        using (o)
                        {
                            string id = o["PNPDeviceID"] as string ?? ""; uint wrong = o["ConfigManagerErrorCode"] == null ? 0 : Convert.ToUInt32(o["ConfigManagerErrorCode"], CultureInfo.InvariantCulture);
                            Say("USB " + Regex.Replace(id, @"\\[^\\]*$", "") + " " + wrong);
                            if (id.StartsWith(@"USB\VID_18D1&PID_4EE0") || id.StartsWith(@"USB\VID_18D1&PID_D00D") || wrong != 0 && id.StartsWith(@"USB\VID_18D1")) return Mode.NoDriver;
                            r = Mode.NoDebugging;
                        }
                return r;
            }
            catch (ManagementException e) { Say("USB: " + e.Message); return Mode.None; }
            catch (System.Runtime.InteropServices.COMException e) { Say("USB: " + e.Message); return Mode.None; }
            catch (UnauthorizedAccessException e) { Say("USB: " + e.Message); return Mode.None; }
        }

        public static void Details(Phone p)
        {
            if (p.Mode == Mode.Android) FromAndroid(p);
            else if (p.Mode == Mode.Fastboot || p.Mode == Mode.Fastbootd) FromFastboot(p);
        }

        static void FromAndroid(Phone p)
        {
            Dictionary<string, string> v = new Dictionary<string, string>();
            foreach (Match m in Regex.Matches(Cli.Adb(20, "-s", p.Serial, "shell", "getprop").Text, @"^\[([^\]]+)\]: \[(.*)\]$", RegexOptions.Multiline)) v[m.Groups[1].Value] = m.Groups[2].Value;
            Func<string, string> g = delegate(string k) { string s; return v.TryGetValue(k, out s) ? s : ""; };
            p.Release = g("ro.build.version.release"); p.Build = g("ro.build.display.id"); p.Board = g("ro.board.platform");
            int n; p.Update = int.TryParse(g("ro.f25.update"), out n) ? n : 0; p.Ours = p.Update > 0;
            string vendor = g("ro.product.vendor.model"), name = g("odm.agn.bt_model");
            p.Model = name != "" ? name : vendor != "" ? vendor : g("ro.product.model");
            // the maker calls it "F22Pro" inside; which phone it really is, is what the bootloader says before anything is written
            string all = (name + " " + vendor + " " + g("ro.product.model") + " " + g("ro.product.vendor.device") + " " + g("ro.product.device")).ToUpperInvariant();
            p.Looks = p.Board.ToLowerInvariant() == "mt6768" && (all.Contains("F25") || all.Contains("F22PRO"));
            p.UnlockAllowed = g("sys.oem_unlock_allowed") == "1" ? true : g("sys.oem_unlock_allowed") == "0" ? false : (bool?)null;
            p.Locked = g("ro.boot.flash.locked") != "0" && g("ro.boot.verifiedbootstate") != "orange";
            p.Unlocked = !p.Locked;
            p.Slot = g("ro.boot.slot_suffix").TrimStart('_');
            Match b = Regex.Match(Cli.Adb(20, "-s", p.Serial, "shell", "dumpsys", "battery").Text, @"^\s*level: (\d+)", RegexOptions.Multiline);
            if (b.Success) p.Battery = int.Parse(b.Groups[1].Value, CultureInfo.InvariantCulture);
            p.Accounts = Regex.Matches(Cli.Adb(20, "-s", p.Serial, "shell", "dumpsys", "account").Text, @"Account \{name=[^}\n]*type=com\.google\}").Count > 0 ? 1 : 0;
            App.Log("Android: model=" + p.Model + " vendor=" + vendor + " board=" + p.Board + " release=" + p.Release + " build=" + p.Build + " update=" + p.Update + " battery=" + p.Battery + " locked=" + p.Locked + " unlock allowed=" + p.UnlockAllowed + " looks=" + p.Looks + " Google account=" + (p.Accounts > 0));
        }

        public static string Var(Phone p, string name)
        {
            Match m = Regex.Match(Cli.Fastboot(15, "-s", p.Serial, "getvar", name).Text, "^(?:\\(bootloader\\) )?" + Regex.Escape(name) + ":[ \t]*(.*)$", RegexOptions.Multiline);
            return m.Success ? m.Groups[1].Value.Trim() : "";
        }

        static void FromFastboot(Phone p)
        {
            if (p.Mode == Mode.Fastbootd || Var(p, "is-userspace") == "yes") { p.Mode = Mode.Fastbootd; p.Slot = Var(p, "current-slot").TrimStart('_'); return; }
            p.Product = Var(p, "product"); p.Slot = Var(p, "current-slot").TrimStart('_');
            string u = Var(p, "unlocked"); p.Unlocked = u == "yes" ? true : u == "no" ? false : (bool?)null;
            string b = Var(p, "battery-soc-ok"); p.BatteryGood = b == "yes" ? true : b == "no" ? false : (bool?)null;
            Match m = Regex.Match(Var(p, "battery-voltage"), @"\d+"); if (m.Success) p.Volts = int.Parse(m.Value, CultureInfo.InvariantCulture);
            App.Log("bootloader: product=" + p.Product + " unlocked=" + u + " slot=" + p.Slot + " battery=" + b + " " + p.Volts);
        }
    }
}
