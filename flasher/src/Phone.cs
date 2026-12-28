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
    // First: the first program of the phone listens for a moment, at every start. Chip: only the chip itself answers, before any program. NoPort: Windows
    // sees one of these two and has no port for it
    public enum Mode { None, Starting, NoDebugging, Unauthorized, Offline, Android, Recovery, NoDriver, Fastboot, Fastbootd, Many, First, Chip, NoPort }

    // The phones this version is made for, and what differs between them here
    public sealed class Kind
    {
        public string Id, Name, Folder, Platform; public string[] Boards, Called; public long[] Room;
        public string File { get { return Id.ToLowerInvariant() + "-update.txt"; } }      // what is published for it

        public static readonly Kind F25 = new Kind
        {
            Id = "F25", Name = "Qin F25", Folder = "", Platform = "mt6768", Called = new string[] { "F25", "F22PRO" },      // the maker calls it "F22Pro" inside
            Boards = new string[] { "AGN_4313R_RD_MX12832_69U_GMS" },
            Room = new long[] { 6442450944, 5905580032, 5368709120, 4831838208 }
        };
        // it calls itself as many phones with that chip do, so its partitions are looked at too. Its image is always as large as
        // the newer one of that name allows: no more room is needed
        public static readonly Kind F21 = new Kind
        {
            Id = "F21", Name = "Qin F21 Pro", Folder = "F21", Platform = "mt6761", Called = new string[] { "F21" },
            Boards = new string[0], Room = new long[0]
        };
        public const string CommonBoard = "K61V1_64_BSP";
        // Another phone is sold as F21 Pro since the end of 2025: a red strip in its charging socket, another keypad, other parts, and
        // less room. The start files of the older one have made it useless; ours has none of those, and our system was tried on one.
        // Its bootloader asks for a key that it does not have before it lets itself be unlocked: only one that is open already is flashed.
        public static bool Newer(string board, string super) { return board.ToUpperInvariant().StartsWith("AGN_3224WPA") || super == "e0000000"; }
        public static readonly Kind[] All = { F25, F21 };
        public static Kind Now = F25;                         // the one that is flashed now
        public static Kind Of(string id) { foreach (Kind k in All) if (k.Id == id) return k; return F25; }
    }

    public sealed class Phone
    {
        public Mode Mode; public string Serial = "";
        // from Android
        public string Model = "", Release = "", Build = "", Board = ""; public int Update, Battery = -1, Accounts; public bool? UnlockAllowed; public bool Locked, Ours, Up;      // Up: Android says that its start is over
        // from its bootloader
        public string Product = "", Slot = ""; public bool? Unlocked; public bool? BatteryGood; public int Volts;

        // which one it is, or null. Nothing is written to a phone whose bootloader does not say what is expected
        public Kind Is;
        public bool Newer;                                    // the F21 with the red strip, see Kind.Newer
        public const string NewerTitle = "ה־F21 עם השקע האדום נעול",
            NewerText = "כדי לפתוח אותו הטלפון מבקש ללחוץ על כפתור שאין בדגם הזה, ולכן אי אפשר לפתוח אותו מכאן. אפשר לצרוב טלפון כזה רק אם הוא כבר פתוח.",
            NewerFull = "אין מקום בטלפון", NewerFullText = "בדגם עם השקע האדום יש פחות מקום, והקבצים של היצרן שבטלפון הזה גדולים מדי. מחזירים אותו קודם לגרסת היצרן (בדיקה ותיקון ← גרסת היצרן), ואז צורבים.";
        public const long NewerRoom = 0xe0000000L - 2 * 1048576;    // of the maker's part and the system together, in this phone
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

        public static void Mine(Process p, bool now) { lock (gate) if (now) running.Add(p); else running.Remove(p); }      // Back.cs runs some by itself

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
            else { r.Mode = Usb(); if ((r.Mode == Mode.None || r.Mode == Mode.NoDebugging || r.Mode == Mode.First) && FirstSeconds.JustAnswered) r.Mode = Mode.Starting; }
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
                            Match first = Regex.Match(id, @"^USB.VID_0E8D&PID_(0003|2000|2001|2007)\\");      // (its first seconds, not Android)
                            Mode m = !first.Success ? Mode.NoDebugging : wrong != 0 ? Mode.NoPort : first.Groups[1].Value == "0003" ? Mode.Chip : Mode.First;
                            if (r == Mode.None || r == Mode.NoDebugging) r = m;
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
            if (v.Count == 0) { App.Log("no answer from Android: the phone is gone"); p.Mode = Mode.None; return; }
            Func<string, string> g = delegate(string k) { string s; return v.TryGetValue(k, out s) ? s : ""; };
            p.Release = g("ro.build.version.release"); p.Build = g("ro.build.display.id"); p.Board = g("ro.board.platform");
            int n; p.Update = int.TryParse(g("ro.f25.update"), out n) ? n : 0; p.Ours = p.Update > 0; p.Up = g("sys.boot_completed") == "1";
            string vendor = g("ro.product.vendor.model"), name = g("odm.agn.bt_model");
            p.Model = name != "" ? name : vendor != "" ? vendor : g("ro.product.model");
            // (only how it looks: which phone it really is, is what the bootloader says before anything is written)
            string all = (name + " " + vendor + " " + g("ro.product.model") + " " + g("ro.product.vendor.device") + " " + g("ro.product.device")).ToUpperInvariant();
            foreach (Kind k in Kind.All) if (p.Board.ToLowerInvariant() == k.Platform) foreach (string c in k.Called) if (all.Contains(c)) p.Is = k;
            if (p.Board.ToLowerInvariant() == Kind.F21.Platform && Kind.Newer(g("ro.product.board"), ""))
            {
                p.Newer = true;                               // what is worth knowing about it, for the report
                string say = "the newer F21:"; foreach (string k in new string[] { "ro.product.board", "ro.vendor.build.fingerprint", "ro.duoqin.build.version", "ro.duoqin.ota.tag", "ro.boot.flash.locked", "ro.boot.verifiedbootstate", "sys.oem_unlock_allowed", "ro.boot.hardware.sku" }) say += " " + k + "=" + g(k);
                App.Log(say);
            }
            p.UnlockAllowed = g("sys.oem_unlock_allowed") == "1" ? true : g("sys.oem_unlock_allowed") == "0" ? false : (bool?)null;
            // our system tells apps that the phone is locked (banks ask), but it only starts on one that is open. What the
            // bootloader says is read before anything is written
            p.Locked = !p.Ours && g("ro.boot.flash.locked") != "0" && g("ro.boot.verifiedbootstate") != "orange";
            p.Unlocked = !p.Locked;
            p.Slot = g("ro.boot.slot_suffix").TrimStart('_');
            Match b = Regex.Match(Cli.Adb(20, "-s", p.Serial, "shell", "dumpsys", "battery").Text, @"^\s*level: (\d+)", RegexOptions.Multiline);
            if (b.Success) p.Battery = int.Parse(b.Groups[1].Value, CultureInfo.InvariantCulture);
            p.Accounts = Regex.Matches(Cli.Adb(20, "-s", p.Serial, "shell", "dumpsys", "account").Text, @"Account \{name=[^}\n]*type=com\.google\}").Count > 0 ? 1 : 0;
            App.Log("Android: model=" + p.Model + " vendor=" + vendor + " board=" + p.Board + " release=" + p.Release + " build=" + p.Build + " update=" + p.Update + " battery=" + p.Battery + " locked=" + p.Locked + " unlock allowed=" + p.UnlockAllowed + " is=" + (p.Is == null ? "?" : p.Is.Id) + " Google account=" + (p.Accounts > 0));
        }

        public static string Var(Phone p, string name, int seconds = 15)
        {
            // unplugged while it was asked: then nobody answers, and every other question would only wait too
            if (p.Mode == Mode.None) return "";
            Answer a = Cli.Fastboot(seconds, "-s", p.Serial, "getvar", name);
            if (a.TimedOut) { App.Log("no answer about " + name + ": the phone is gone"); p.Mode = Mode.None; return ""; }
            Match m = Regex.Match(a.Text, "^(?:\\(bootloader\\) )?" + Regex.Escape(name) + ":[ \t]*(.*)$", RegexOptions.Multiline);
            return m.Success ? m.Groups[1].Value.Trim() : "";
        }

        static void FromFastboot(Phone p)
        {
            if (p.Mode == Mode.Fastbootd || Var(p, "is-userspace", 8) == "yes") { p.Mode = Mode.Fastbootd; p.Slot = Var(p, "current-slot", 8).TrimStart('_'); return; }
            p.Product = Var(p, "product", 8); p.Slot = Var(p, "current-slot", 8).TrimStart('_');
            string board = p.Product.ToUpperInvariant(), sizes = "";
            foreach (Kind k in Kind.All) if (Array.IndexOf(k.Boards, board) >= 0) p.Is = k;
            if (board == Kind.CommonBoard)
            {
                sizes = Var(p, "partition-size:super", 8).ToLowerInvariant().Replace("0x", "") + " " + Var(p, "partition-size:md_udc", 8).ToLowerInvariant().Replace("0x", "");
                if (sizes == "100000000 169a000") p.Is = Kind.F21;
            }
            if (Kind.Newer(board, sizes.Split(' ')[0])) { p.Newer = true; p.Is = Kind.F21; }
            string u = Var(p, "unlocked", 8); p.Unlocked = u == "yes" ? true : u == "no" ? false : (bool?)null;
            string b = Var(p, "battery-soc-ok", 8); p.BatteryGood = b == "yes" ? true : b == "no" ? false : (bool?)null;
            Match m = Regex.Match(Var(p, "battery-voltage", 8), @"\d+"); if (m.Success) p.Volts = int.Parse(m.Value, CultureInfo.InvariantCulture);
            App.Log("bootloader: product=" + p.Product + (sizes == "" ? "" : " (" + sizes + ")") + " is=" + (p.Is == null ? "?" : p.Is.Id) + (p.Newer ? " (the newer one)" : "") + " unlocked=" + u + " slot=" + p.Slot + " battery=" + b + " " + p.Volts);
        }
    }
}
