// Stands in for adb.exe and fastboot.exe: a phone that is a file (phone.txt beside it). Every order is written to calls.txt.
using System;
using System.Collections.Generic;
using System.IO;
using System.Threading;

static class Fake
{
    static string dir = AppDomain.CurrentDomain.BaseDirectory;
    static Dictionary<string, string> v = new Dictionary<string, string>();
    static string G(string k, string d) { string r; return v.TryGetValue(k, out r) ? r : d; }
    static void Again(Action a) { for (int i = 0; ; i++) try { a(); return; } catch (IOException) { if (i > 200) throw; Thread.Sleep(5); } }
    static void Read() { v.Clear(); string[] all = new string[0]; Again(delegate { all = File.ReadAllLines(dir + "phone.txt"); }); foreach (string l in all) { int i = l.IndexOf('='); if (i > 0) v[l.Substring(0, i)] = l.Substring(i + 1); } }
    static void Save() { List<string> l = new List<string>(); foreach (KeyValuePair<string, string> x in v) l.Add(x.Key + "=" + x.Value); Again(delegate { File.WriteAllLines(dir + "phone.txt", l); }); }
    static int E(string s, int code) { Console.Error.Write(s.Replace("\n", "\r\n")); return code; }
    static int Okay(string what) { Thread.Sleep(int.Parse(G("slow", "0"))); return E(what + "OKAY [  0.010s]\nFinished. Total time: 0.012s\n", 0); }

    // the phone starts again in another mode, after a while
    static void To(string mode) { v["mode"] = mode; v["ready"] = DateTime.UtcNow.AddMilliseconds(int.Parse(G("boot", "120"))).Ticks.ToString(); Save(); }
    static string Mode { get { return long.Parse(G("ready", "0")) > DateTime.UtcNow.Ticks ? "none" : G("mode", "none"); } }

    static int Main(string[] a)
    {
        bool adb = Path.GetFileNameWithoutExtension(System.Reflection.Assembly.GetExecutingAssembly().Location).ToLower() == "adb";
        Read();
        string serial = G("serial", "F25TEST00001"), all = string.Join(" ", a);
        if (all == "devices")
        {
            if (adb) Console.Write("List of devices attached\n");
            if (G("two", "") != "" && adb) Console.Write("OTHER123\tdevice\n");
            string m = Mode;
            if (adb && (m == "device" || m == "unauthorized" || m == "offline")) Console.Write(serial + "\t" + m + "\n");
            if (!adb && (m == "fastboot" || m == "fastbootd")) Console.Write(serial + "\t fastboot\n");
            return 0;
        }
        if (a.Length > 1 && a[0] == "-s") { if (a[1] != serial) return E("error: device '" + a[1] + "' not found\n", 1); all = string.Join(" ", a, 2, a.Length - 2); }
        Again(delegate { File.AppendAllText(dir + "calls.txt", (adb ? "adb " : "fastboot ") + all + "\n"); });
        if (adb)
        {
            if (Mode != "device") return E("error: no devices/emulators found\n", 1);
            if (all == "shell getprop")
            {
                foreach (string p in G("props", "").Split(';')) { int i = p.IndexOf('='); if (i > 0) Console.Write("[" + p.Substring(0, i) + "]: [" + p.Substring(i + 1) + "]\r\n"); }
                return 0;
            }
            if (all == "shell dumpsys battery") { Console.Write("Current Battery Service state:\n  AC powered: false\n  level: " + G("battery", "80") + "\n  scale: 100\n"); return 0; }
            if (all == "shell dumpsys account") { Console.Write("User UserInfo{0:Owner:c13}:\n  Accounts: 1\n" + (G("account", "") != "" ? "    Account {name=somebody@example.com, type=com.google}\n" : "")); return 0; }
            // the apps that are installed in it: "package=file.apk+file.apk;..." of FAKE_DIR/../apk
            if (all == "shell pm list packages -3 -f") { foreach (string x in G("apps", "").Split(';')) if (x != "") Console.Write("package:/data/app/~~a==/" + x.Split('=')[0] + "-b==/base.apk=" + x.Split('=')[0] + "\r\n"); return 0; }
            foreach (string x in G("apps", "").Split(';'))
            {
                if (x == "") continue;
                string name = x.Split('=')[0], at = "/data/app/~~a==/" + name + "-b==/"; string[] files = x.Split('=')[1].Split('+');
                if (all == "shell pm path " + name) { for (int i = 0; i < files.Length; i++) Console.Write("package:" + at + (i == 0 ? "base" : "split" + i) + ".apk\r\n"); return 0; }
                for (int i = 0; i < files.Length; i++)
                {
                    string there = at + (i == 0 ? "base" : "split" + i) + ".apk", here = Path.Combine(dir, "..", "apk", files[i]);
                    if (a[2] == "pull" && a[3] == there) { if (G("nopull", "") != "") return E("adb: error: failed to stat\n", 1); File.Copy(here, a[4], true); return E(there + ": 1 file pulled\n", 0); }
                    if (all.StartsWith("shell unzip -p '" + there + "' "))
                        using (System.IO.Compression.ZipArchive z = System.IO.Compression.ZipFile.OpenRead(here))
                        {
                            System.IO.Compression.ZipArchiveEntry e = z.GetEntry(a[3].Split(' ')[3]); if (e == null) return 0;
                            using (Stream s = e.Open()) using (MemoryStream m = new MemoryStream()) { s.CopyTo(m); Console.Write(Convert.ToBase64String(m.ToArray(), Base64FormattingOptions.InsertLineBreaks) + "\n"); return 0; }
                        }
                }
            }
            if (all == "reboot bootloader") { To(G("stuck", "") != "" ? "none" : "fastboot"); return 0; }
            return E("unknown command\n", 1);
        }
        string mode = Mode;
        if (mode != "fastboot" && mode != "fastbootd") { E("< waiting for " + serial + " >\n", 0); Thread.Sleep(60000); return 1; }
        if (G("vanish", "") != "" && a[2] == "getvar") { To("none"); E("< waiting for " + serial + " >\n", 0); Thread.Sleep(60000); return 1; }
        string fail = G("fail", "");
        if (fail != "" && all.Contains(fail))
        {
            int n = int.Parse(G("times", "1"));
            if (n > 0) { v["times"] = (n - 1).ToString(); if (G("lost", "") != "") v["mode"] = "none"; Save(); return E(G("text", "FAILED (remote: 'something')") + "\nfastboot: error: Command failed\n", 1); }
        }
        bool d = mode == "fastbootd", locked = G("locked", "yes") == "yes";
        if (a[2] == "getvar")
        {
            string k = a[3], r = null;
            if (k == "is-userspace") r = d ? "yes" : "no";
            else if (k == "product") r = d ? "F22Pro" : G("product", "AGN_4313R_RD_MX12832_69U_GMS");
            else if (k.StartsWith("partition-size:") && !d) r = G(k, null);
            else if (k == "unlocked") r = locked ? "no" : "yes";
            else if (k == "current-slot") r = G("slot", "a");
            else if (k == "battery-soc-ok") r = G("soc", "yes");
            else if (k == "battery-voltage") r = "4012mV";
            else if (k == "snapshot-update-status" && d) r = G("snapshot", "none");
            else if (k.StartsWith("is-logical:") && d) r = G("parts", "system_a,product_a,system_ext_a,vendor_a").Contains(k.Substring(11)) ? "yes" : "no";
            return r == null ? E("getvar:" + k + " FAILED (remote: 'GetVar Variable Not found')\nFinished. Total time: 0.001s\n", 0) : E(k + ": " + r + "\nFinished. Total time: 0.001s\n", 0);
        }
        if (all == "reboot") { To("none"); return Okay("Rebooting "); }
        if (all == "reboot bootloader") { To("fastboot"); return Okay("Rebooting into bootloader "); }
        if (all == "reboot fastboot") { To("fastbootd"); Okay("Rebooting into fastboot "); E("< waiting for any device >\n", 0); Thread.Sleep(60000); return 0; }
        if (all == "flashing get_unlock_ability") return E("(bootloader) unlock_ability = " + (G("allowed", "yes") == "yes" ? "16777216" : "0") + "\nOKAY [  0.001s]\n", 0);
        if (all == "flashing unlock")
        {
            if (G("allowed", "yes") != "yes") return E("FAILED (remote: 'Unlock operation is not allowed')\nfastboot: error: Command failed\n", 1);
            Thread.Sleep(int.Parse(G("press", "300")));
            Read();
            if (G("answer", "yes") == "yes") { v["locked"] = "no"; Save(); return Okay("(bootloader) Start unlock flow\n"); }
            return Okay("(bootloader) Start unlock flow\n");
        }
        if (locked) return E("FAILED (remote: 'not allowed in locked state')\nfastboot: error: Command failed\n", 1);
        if (a[2] == "erase") { if (d) return E("FAILED (remote: 'not here')\n", 1); return Okay("Erasing '" + a[3] + "' "); }
        if (all.StartsWith("--disable-verity --disable-verification flash vbmeta ") || all.StartsWith("flash md_udc ") || d && all.StartsWith("flash f25apps "))
        {
            string f = a[a.Length - 1];
            using (FileStream s = File.OpenRead(f)) { byte[] b = new byte[2048]; s.Read(b, 0, b.Length); Again(delegate { File.AppendAllText(dir + "calls.txt", "  " + s.Length + " " + BitConverter.ToString(b, 0, 4) + "\n"); }); }
            E("Sending '" + (all.Contains("vbmeta") ? "vbmeta_a" : "md_udc") + "' (8192 KB) ", 0); Okay(""); E("Writing 'x' ", 0); return Okay("");
        }
        if (d && a[2] == "flash" && a[3] == "system")
        {
            if (!File.Exists(a[4])) return E("fastboot: error: cannot load '" + a[4] + "': No such file or directory\n", 1);
            E("Resizing 'system_a' ", 0); Okay("");
            int n = int.Parse(G("pieces", "16")), cut = int.Parse(G("cut", "0"));
            for (int i = 1; i <= n; i++)
            {
                E("Sending sparse 'system_a' " + i + "/" + n + " (262140 KB) ", 0); Thread.Sleep(int.Parse(G("piece", "15")));
                if (i == cut) { v["cut"] = "0"; v["mode"] = "none"; Save(); return E("FAILED (Write to device failed (No such device))\nfastboot: error: Command failed\n", 1); }
                E("OKAY [  6.6s]\nWriting 'system_a' ", 0); Thread.Sleep(int.Parse(G("piece", "15"))); E("OKAY [  1.6s]\n", 0);
            }
            return E("Finished. Total time: 140.1s\n", 0);
        }
        if (d && (a[2] == "delete-logical-partition" || a[2] == "create-logical-partition" || a[2] == "snapshot-update")) return Okay(a[2] + " ");
        if (d && a[2] == "resize-logical-partition") return long.Parse(a[4]) > long.Parse(G("room", "5905580032")) ? E("Resizing FAILED (remote: 'Not enough space to resize partition')\nfastboot: error: Command failed\n", 1) : Okay("Resizing '" + a[3] + "' ");
        return E("FAILED (remote: 'unknown command')\nfastboot: error: Command failed\n", 1);
    }
}
