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

    // ---- what is on it: files in sd, people and messages as lines in rows, its settings in set.txt
    static string Sd { get { return dir + "sd"; } }
    static string Row(string k) { return dir + "rows" + Path.DirectorySeparatorChar + k; }
    static int Lines(string f) { return File.Exists(f) ? File.ReadAllLines(f).Length : 0; }
    static List<string> Files(string kind)
    {
        List<string> r = new List<string>();
        foreach (string d in File.ReadAllLines(dir + "tmp" + Path.DirectorySeparatorChar + kind + ".list"))
            if (d != "" && Directory.Exists(Path.Combine(Sd, d))) foreach (string f in Directory.GetFiles(Path.Combine(Sd, d), "*", SearchOption.AllDirectories)) r.Add(f);
        return r;
    }
    static void Head(Stream o, string name, long size, char type)
    {
        byte[] h = new byte[512]; System.Text.Encoding e = System.Text.Encoding.UTF8; byte[] n = e.GetBytes(name); Array.Copy(n, h, Math.Min(100, n.Length));
        e.GetBytes("0000644\0").CopyTo(h, 100); e.GetBytes(Convert.ToString(size, 8).PadLeft(11, '0')).CopyTo(h, 124); e.GetBytes("14000000000\0").CopyTo(h, 136); h[156] = (byte)type; e.GetBytes("ustar\0" + "00").CopyTo(h, 257);
        int s = 8 * 32; foreach (byte b in h) s += b; e.GetBytes(Convert.ToString(s, 8).PadLeft(6, '0') + "\0 ").CopyTo(h, 148); o.Write(h, 0, 512);
    }
    static void Body(Stream o, byte[] d) { o.Write(d, 0, d.Length); o.Write(new byte[(512 - d.Length % 512) % 512], 0, (512 - d.Length % 512) % 512); }
    static void Tar(string kind)
    {
        long cut = long.Parse(G("cutsave", "0")); string leave = G("unread", "");
        using (Stream o = Console.OpenStandardOutput())
        {
            using (MemoryStream m = new MemoryStream())
            {
                foreach (string f in Files(kind))
                {
                    string name = f.Substring(Sd.Length + 1).Replace('\\', '/'); if (leave != "" && name.Contains(leave)) continue;
                    byte[] n = System.Text.Encoding.UTF8.GetBytes(name), d = File.ReadAllBytes(f);
                    if (n.Length > 100) { Head(m, "././@LongLink", n.Length + 1, 'L'); byte[] z = new byte[n.Length + 1]; n.CopyTo(z, 0); Body(m, z); }
                    Head(m, name, d.Length, '0'); Body(m, d);
                    if (cut > 0 && m.Length > cut) { v["cutsave"] = "0"; v["mode"] = "none"; Save(); m.WriteTo(o); return; }
                }
                m.Write(new byte[1024], 0, 1024); m.WriteTo(o);
            }
        }
        File.WriteAllText(dir + "tmp" + Path.DirectorySeparatorChar + "rc", leave != "" ? "1\n" : "0\n");
    }
    static void Untar()
    {
        long cut = long.Parse(G("cutput", "0")), all = 0;
        using (Stream i = Console.OpenStandardInput())
        {
            byte[] h = new byte[512]; string next = null; int hello; while ((hello = i.ReadByte()) != 10) if (hello < 0) return;      // back.sh put
            while (true)
            {
                if (!Whole(i, h)) return; if (h[0] == 0) break;
                string name = System.Text.Encoding.UTF8.GetString(h, 0, Array.IndexOf(h, (byte)0) > 100 || Array.IndexOf(h, (byte)0) < 0 ? 100 : Array.IndexOf(h, (byte)0)); long size = Convert.ToInt64(System.Text.Encoding.ASCII.GetString(h, 124, 11), 8);
                byte[] d = new byte[(size + 511) / 512 * 512]; if (!Whole(i, d)) return; Array.Resize(ref d, (int)size); all += size;
                if (h[156] == 'L') { next = System.Text.Encoding.UTF8.GetString(d).TrimEnd('\0'); continue; }
                string f = Path.Combine(Sd, (next ?? name).Replace('/', Path.DirectorySeparatorChar)); next = null; Directory.CreateDirectory(Path.GetDirectoryName(f)); File.WriteAllBytes(f, d);
                if (cut > 0 && all > cut) { v["cutput"] = "0"; v["mode"] = "none"; Save(); return; }
            }
            byte[] rest = new byte[4096]; while (i.Read(rest, 0, rest.Length) > 0) { }
        }
        File.WriteAllText(dir + "tmp" + Path.DirectorySeparatorChar + "rc", "0\n");
    }
    static bool Whole(Stream i, byte[] b) { int n = 0, k; while (n < b.Length && (k = i.Read(b, n, b.Length - n)) > 0) n += k; return n == b.Length; }

    // what the program asks of a phone while it keeps things and puts them back (flasher/phone/back.sh); -1: it is something else
    static int Things(string all, string[] a)
    {
        const string T = "/data/local/tmp/f25back"; string sh = "shell sh " + T + "/back.sh "; string tmp = dir + "tmp" + Path.DirectorySeparatorChar;
        if (all.StartsWith("shell rm -rf " + T)) { try { if (Directory.Exists(tmp)) Directory.Delete(tmp, true); } catch (IOException) { } if (all.Contains("mkdir")) Directory.CreateDirectory(tmp); return 0; }
        if (File.Exists(dir + "blind.txt")) return E("error: closed\n", 1);
        if (a[2] == "push") { File.Copy(a[3], tmp + a[4].Substring(T.Length + 1), true); return E("1 file pushed\n", 0); }
        if (a[2] == "pull" && a[3].StartsWith(T)) { File.Copy(tmp + a[3].Substring(T.Length + 1), a[4], true); return E("1 file pulled\n", 0); }
        if (all.StartsWith("shell cat " + T + "/rc")) { if (File.Exists(tmp + "rc")) Console.Write(File.ReadAllText(tmp + "rc")); return 0; }
        if (all == "shell echo here") { Console.Write("here\n"); return 0; }
        if (all.StartsWith("shell getprop sys.boot_completed; ")) { Console.Write("1\n" + G("back", "") + "\n25\n"); return 0; }
        if (all == "shell setprop debug.f25.back done") { v["back"] = "over"; Save(); return 0; }
        if (all.StartsWith("shell content call ")) return 0;
        if (all.StartsWith("shell settings list ")) { foreach (string l in File.Exists(dir + "set.txt") ? File.ReadAllLines(dir + "set.txt") : new string[0]) if (l.StartsWith(all.Substring(20) + " ")) Console.Write(l.Substring(all.Length - 19) + "\n"); return 0; }
        if (all.StartsWith("shell settings put ")) { foreach (string l in all.Substring(6).Split(';')) { string[] x = l.Trim().Split(' '); if (x.Length == 5) File.AppendAllText(dir + "set.txt", x[2] + " " + x[3] + "=" + x[4] + "\n"); } Console.Write("put\n"); return 0; }
        if (a[2] == "exec-out") { Tar(a[3].Split(' ')[3]); return 0; }
        if (a[2] == "exec-in") { Untar(); return 0; }
        if (!all.StartsWith(sh)) return -1;
        string[] q = all.Substring(sh.Length).Split(' ');
        if (q[0] == "look") { foreach (string k in new string[] { "contacts", "google", "sms", "calls" }) Console.Write(k + "=" + (G("hides", "") == k ? -1 : Lines(Row(k))) + "\n"); return 0; }
        if (q[0] == "dirs") { if (Directory.Exists(Sd)) foreach (string d in Directory.GetDirectories(Sd)) if (Path.GetFileName(d) != "Android") Console.OpenStandardOutput().Write(System.Text.Encoding.UTF8.GetBytes(Path.GetFileName(d) + "\n"), 0, System.Text.Encoding.UTF8.GetByteCount(Path.GetFileName(d)) + 1); if (Directory.Exists(Path.Combine(Sd, "Android", "media", "com.whatsapp"))) Console.Write("Android/media/com.whatsapp\n"); return 0; }
        if (q[0] == "size") { foreach (string f in Files(q[1])) Console.Write(new FileInfo(f).Length + "\n"); Console.Write("end\n"); return 0; }
        if (q[0] == "save-rows") { if (File.Exists(Row(q[1]))) File.Copy(Row(q[1]), tmp + q[1], true); Console.Write("ok " + Lines(Row(q[1])) + "\n"); return 0; }
        if (q[0] == "put-rows")
        {
            Directory.CreateDirectory(dir + "rows"); string there = q[1] == "google" ? "contacts" : q[1]; List<string> l = new List<string>(File.Exists(Row(there)) ? File.ReadAllLines(Row(there)) : new string[0]); int n = 0;
            foreach (string x in File.ReadAllLines(tmp + q[1])) { n++; if (!l.Contains(x)) l.Add(x); }
            File.WriteAllLines(Row(there), l.ToArray()); Console.Write("at 1\nok " + (G("badput", "") == q[1] ? n - 1 : n) + "\n"); return 0;
        }
        return -1;
    }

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
        if (adb && a.Length == 2 && a[0] == "pubkey") { Console.Write(new string('A', 699) + "= somebody@pc\n"); return 0; }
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
            int t = Things(all, a); if (t >= 0) return t;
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
            else if (k.StartsWith("partition-size:")) r = G("size-" + k.Substring(15), null);      // of the parts that can change
            else if (k.StartsWith("is-logical:") && d) r = G("parts", "system_a,product_a,system_ext_a,vendor_a").Contains(k.Substring(11)) ? "yes" : "no";
            return r == null ? E("getvar:" + k + " FAILED (remote: 'GetVar Variable Not found')\nFinished. Total time: 0.001s\n", 0) : E(k + ": " + r + "\nFinished. Total time: 0.001s\n", 0);
        }
        // flashed with the key of a computer it lets that one in by itself
        if (all == "reboot") { if (G("key", "") == "1" && G("comes", "yes") == "yes") { v["back"] = "ready"; v["props"] = "ro.f25.update=25"; To("device"); } else To("none"); return Okay("Rebooting "); }
        if (all == "reboot bootloader") { To("fastboot"); return Okay("Rebooting into bootloader "); }
        if (all == "reboot fastboot") { To("fastbootd"); Okay("Rebooting into fastboot "); E("< waiting for any device >\n", 0); Thread.Sleep(60000); return 0; }
        if (all.StartsWith("set_active ")) { v["slot"] = all.Substring(11); Save(); return Okay("Setting current slot to '" + v["slot"] + "' "); }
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
        if (a[2] == "erase") { if (d) return E("FAILED (remote: 'not here')\n", 1); if (a[3] == "userdata") { foreach (string x in new string[] { "sd", "rows", "tmp" }) if (Directory.Exists(dir + x)) Directory.Delete(dir + x, true); File.Delete(dir + "set.txt"); } return Okay("Erasing '" + a[3] + "' "); }
        if (all.StartsWith("--disable-verity --disable-verification flash vbmeta ") || all.StartsWith("flash md_udc ") || d && all.StartsWith("flash f25apps "))
        {
            string f = a[a.Length - 1];
            if (all.StartsWith("flash md_udc ")) { string w = System.Text.Encoding.ASCII.GetString(File.ReadAllBytes(f)); v["key"] = w.Contains(new string('A', 699) + "= shop\n-") ? "1" : w.Contains("F25-KEY:--------") ? "0" : "wrong"; Save(); }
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
