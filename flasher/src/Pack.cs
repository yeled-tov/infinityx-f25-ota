// Apps for phones that cannot install any: a calendar, notes, a siddur. The seller chooses them once, from their own phone or from files, and
// they stay on this computer. Every phone that is flashed gets them in a partition of their own beside the system: what
// f25ed.sh (pack) installs in a kosher phone, and again after a factory reset. scripts/pack_apps.py writes the same.
using System;
using System.Collections.Generic;
using System.IO;
using System.Security.Cryptography;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading.Tasks;

namespace F25Flasher
{
    public sealed class PackApp
    {
        public string Package = "", Title = "", Version = "", Editions = Pack.Both, Dir = ""; public long Size;
        public string[] Files { get { string[] f = Directory.GetFiles(Dir, "*.apk"); Array.Sort(f, StringComparer.Ordinal); return f; } }
    }

    public static class Pack
    {
        // the editions: 3 kosher with a camera and a player, 4 kosher; "a": 4 where a player was chosen. (A phone that does not know "a" yet
        // takes such an app for edition 3 only)
        public const string Both = "34", Player = "3a", Camera = "3";
        // the shop KosherPlay, which manages the phone in the edition that is made for it, and only there
        public const string Shop = "com.shapsplus.kmarket", ForShop = "6";
        public const string Partition = "f25apps";
        const int Index = 8192;
        const string About = "about.txt";
        public static string Home { get { return Path.Combine(App.Folder, "apps"); } }

        public static List<PackApp> All()
        {
            List<PackApp> r = new List<PackApp>();
            if (!Directory.Exists(Home)) return r;
            foreach (string d in Directory.GetDirectories(Home))
            {
                Values v = Values.Load(Path.Combine(d, About)); if (v["package"] == "" || !Known(v["package"])) continue;
                PackApp a = new PackApp { Package = v["package"], Title = v["title"], Version = v["version"], Editions = v["package"] == Shop ? ForShop : v["editions"] == Player || v["editions"] == Camera ? v["editions"] : Both, Dir = d };
                foreach (string f in a.Files) a.Size += new FileInfo(f).Length;
                if (a.Size > 0) r.Add(a);
            }
            r.Sort(delegate(PackApp a, PackApp b) { return string.Compare(a.Title, b.Title, StringComparison.CurrentCulture); });
            return r;
        }
        static bool Known(string package) { return Regex.IsMatch(package, @"^[A-Za-z0-9_][A-Za-z0-9_.]{0,90}$"); }

        // Many sites give an app in parts, packed into one file (.apks, .xapk, .apkm, .apk+). Its parts, all but those for other processors
        // and those that a phone would not take together
        static List<string> Inside(string file, string to)
        {
            List<string> r = new List<string>();
            using (System.IO.Compression.ZipArchive z = System.IO.Compression.ZipFile.OpenRead(file))
            {
                if (z.GetEntry("AndroidManifest.xml") != null) return r;
                bool whole = false, splits = false;
                foreach (System.IO.Compression.ZipArchiveEntry e in z.Entries) { whole |= Regex.IsMatch(e.FullName, "arm64[-_]v8a", RegexOptions.IgnoreCase); splits |= e.FullName.StartsWith("splits/"); }
                foreach (System.IO.Compression.ZipArchiveEntry e in z.Entries)
                {
                    string n = e.FullName;
                    if (!n.EndsWith(".apk", StringComparison.OrdinalIgnoreCase) || splits && !n.StartsWith("splits/") || Regex.IsMatch(n, "x86|mips", RegexOptions.IgnoreCase) || whole && Regex.IsMatch(n, "armeabi", RegexOptions.IgnoreCase)) continue;
                    Directory.CreateDirectory(to); string f = Path.Combine(to, r.Count + ".apk");
                    using (Stream s = e.Open()) using (FileStream o = File.Create(f)) s.CopyTo(o);
                    r.Add(f);
                }
            }
            return r;
        }

        // one app: its file, all the files that Google made of it, or one file with them in it
        public static PackApp Add(string[] files, string editions)
        {
            string open = Path.Combine(App.Folder, "work", "parts"); App.Remove(open);
            try
            {
                if (files.Length == 1) { List<string> x = Inside(files[0], open); if (x.Count > 0) files = x.ToArray(); }
                return Put(files, editions);
            }
            catch (InvalidDataException e) { throw new Trouble("זה לא קובץ של אפליקציה", "בוחרים קובץ אחר. אולי ההורדה שלו לא הושלמה.", e); }
            finally { App.Remove(open); }
        }
        static PackApp Put(string[] files, string editions)
        {
            Apk main = null;
            foreach (string f in files)
            {
                Apk x = Apk.Read(f);
                if (main != null && x.Package != main.Package) throw new Trouble("אלה קבצים של שתי אפליקציות", "מוסיפים אפליקציה אחת בכל פעם.");
                if (main == null || main.Part && !x.Part) main = x;
            }
            if (main == null || main.Part) throw new Trouble("זה רק חלק מאפליקציה", "גוגל חילקה את האפליקציה הזאת לכמה קבצים. מוסיפים אותה מטלפון שהיא מותקנת בו.");
            if (!Known(main.Package)) throw new Trouble("זה לא קובץ של אפליקציה", "בוחרים קובץ אחר.");
            string to = Path.Combine(Home, main.Package), part = to + ".new";
            App.Remove(part); Directory.CreateDirectory(part);
            for (int i = 0; i < files.Length; i++) File.Copy(files[i], Path.Combine(part, i + ".apk"));
            Values v = new Values(); v["package"] = main.Package; v["title"] = main.Title.Replace("\n", " "); v["version"] = main.Version; v["editions"] = main.Package == Shop ? ForShop : main.Music && editions == Both ? Player : editions;
            v.Save(Path.Combine(part, About));
            App.Remove(to); Directory.Move(part, to);
            App.Log("app " + main.Package + " " + main.Version + ", " + files.Length + " files");
            return All().Find(delegate(PackApp a) { return a.Package == main.Package; });
        }
        public static void For(PackApp a, string editions) { a.Editions = editions; string f = Path.Combine(a.Dir, About); Values v = Values.Load(f); v["editions"] = editions; v.Save(f); }

        // The shop manages a phone only as the seller's own program of KosherPlay puts it in: what their site gives is an older one without
        // that. When that program is on this computer, its shop is taken from it, and again when it brings a newer one. The phone
        // checks who signed it. Nothing of it leaves this computer but into phones
        public static string Installer = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "Kosher Play Installer", "app");
        public static void FromInstaller()
        {
            string part = Path.Combine(App.Folder, "work", "shop.apk");
            try
            {
                if (!Directory.Exists(Installer) || Store.Settings["shop"] == "no") return;
                foreach (string f in Directory.GetFiles(Installer, "composeApp-*.jar"))
                {
                    FileInfo i = new FileInfo(f); string from = i.Name + " " + i.Length; if (Store.Settings["shop"] == from && Directory.Exists(Path.Combine(Home, Shop))) return;
                    using (System.IO.Compression.ZipArchive z = System.IO.Compression.ZipFile.OpenRead(f))
                        foreach (System.IO.Compression.ZipArchiveEntry e in z.Entries)
                            if (e.FullName.EndsWith("/files/kosherplay.apk"))
                            {
                                Directory.CreateDirectory(Path.GetDirectoryName(part));
                                using (Stream s = e.Open()) using (FileStream o = File.Create(part)) s.CopyTo(o);
                                if (Apk.Read(part).Package != Shop) { App.Log("another app in the program of KosherPlay"); return; }
                                Add(new string[] { part }, ForShop); Store.Keep("shop", from); App.Log("the shop comes from the program of KosherPlay"); return;
                            }
                }
            }
            catch (Trouble t) { App.Log("the program of KosherPlay: " + t.Title); }
            catch (InvalidDataException e) { App.Log("the program of KosherPlay: " + e.Message); }
            catch (IOException e) { App.Log("the program of KosherPlay: " + e.Message); }
            catch (UnauthorizedAccessException e) { App.Log("the program of KosherPlay: " + e.Message); }
            finally { App.Remove(part); }
        }
        public static void Drop(PackApp a) { App.Remove(a.Dir); if (a.Package == Shop) Store.Keep("shop", "no"); }      // and it does not come back by itself

        // ---------- the partition ----------
        public static long Write(string file) { return Write(file, All()); }
        public static long Write(string file, List<PackApp> all)
        {
            StringBuilder s = new StringBuilder("f25apps 1\n");
            Directory.CreateDirectory(Path.GetDirectoryName(file));
            using (FileStream o = new FileStream(file, FileMode.Create, FileAccess.ReadWrite))
            {
                o.Position = 512 + Index;
                byte[] b = new byte[1 << 20];
                foreach (PackApp a in all)
                    using (SHA256 h = SHA256.Create())
                    {
                        string[] f = a.Files;
                        for (int i = 0; i < f.Length; i++)
                            using (FileStream from = File.OpenRead(f[i]))
                            {
                                Head(o, a.Package + "/" + i + ".apk", from.Length); int n;
                                while ((n = from.Read(b, 0, b.Length)) > 0) { h.TransformBlock(b, 0, n, b, 0); o.Write(b, 0, n); }
                                o.Write(new byte[511], 0, (int)(511 - (from.Length + 511) % 512));
                            }
                        h.TransformFinalBlock(b, 0, 0);
                        s.Append(a.Editions).Append(' ').Append(a.Package).Append(' ').Append(App.Hex(h.Hash).Substring(0, 12)).Append('\n');
                    }
                o.Write(new byte[1024], 0, 1024);
                o.SetLength((o.Length + (1 << 20) - 1) >> 20 << 20);
                byte[] index = Encoding.ASCII.GetBytes(s.ToString());
                if (index.Length > Index) throw new Trouble("יש יותר מדי אפליקציות לטלפון כשר", "מסירים כמה מהן ומנסים שוב.");
                o.Position = 0; Head(o, "f25apps", Index); o.Write(index, 0, index.Length);
                return o.Length;
            }
        }
        // What there is room for in a phone that has little of it: a player first, then as many as go in, and KosherPlay's app last (that
        // edition fetches it by itself). The others go to "left"
        public static List<PackApp> Fit(List<PackApp> all, long room, List<PackApp> left)
        {
            List<PackApp> r = new List<PackApp>(), order = new List<PackApp>(all); long size = 512 + Index + 1024;
            order.Sort(delegate(PackApp a, PackApp b) { int x = Rank(a).CompareTo(Rank(b)); return x != 0 ? x : a.Size.CompareTo(b.Size); });
            foreach (PackApp a in order)
            {
                long more = 0; foreach (string f in a.Files) more += 512 + (new FileInfo(f).Length + 511) / 512 * 512;
                if ((size + more + (1 << 20) - 1) >> 20 << 20 <= room) { r.Add(a); size += more; } else left.Add(a);
            }
            return r;
        }
        static int Rank(PackApp a) { return a.Editions == Player ? 0 : a.Editions == ForShop ? 2 : 1; }
        static void Head(Stream o, string name, long size)
        {
            byte[] h = new byte[512]; Encoding.ASCII.GetBytes(name, 0, name.Length, h, 0);
            Put(h, 100, "0000600\0" + "0000000\0" + "0000000\0" + Convert.ToString(size, 8).PadLeft(11, '0') + "\0" + "00000000000\0" + "        " + "0"); Put(h, 257, "ustar\0" + "00");
            int sum = 0; foreach (byte x in h) sum += x;
            Put(h, 148, Convert.ToString(sum, 8).PadLeft(6, '0') + "\0 "); o.Write(h, 0, 512);
        }
        static void Put(byte[] h, int at, string s) { Encoding.ASCII.GetBytes(s, 0, s.Length, h, at); }

        // ---------- from a phone ----------
        static readonly string[] system = { "com.google.android.", "com.android.", "com.mediatek.", "org.f25.", "com.topjohnwu.magisk" };

        // the apps that were installed on it. said: how many of them were looked at; false stops
        public static List<PackApp> On(string serial, Func<int, int, bool> said)
        {
            List<PackApp> r = new List<PackApp>(); List<string[]> all = new List<string[]>();
            foreach (string l in Cli.Adb(40, "-s", serial, "shell", "pm list packages -3 -f").Text.Split('\n'))
            {
                int i = l.LastIndexOf('='); if (!l.StartsWith("package:/") || i < 0) continue;
                string p = l.Substring(i + 1).Trim(), f = l.Substring(8, i - 8);
                if (Known(p) && Regex.IsMatch(f, @"^/[A-Za-z0-9_.~=/+-]+\.apk$") && !Array.Exists(system, delegate(string x) { return p.StartsWith(x); })) all.Add(new string[] { p, f });
            }
            int done = 0; bool stop = false;
            Parallel.ForEach(all, new ParallelOptions { MaxDegreeOfParallelism = 4 }, delegate(string[] x, ParallelLoopState loop)
            {
                PackApp a = new PackApp { Package = x[0], Title = x[0] };
                try { byte[] m = Piece(serial, x[1], "AndroidManifest.xml"); if (m != null) { Apk k = Apk.Read(m, delegate { return Piece(serial, x[1], "resources.arsc"); }); a.Title = k.Title; a.Version = k.Version; } }
                catch (Trouble) { }
                lock (r) { r.Add(a); if (!said(++done, all.Count)) stop = true; }
                if (stop) loop.Stop();
            });
            if (stop) throw new OperationCanceledException();
            r.Sort(delegate(PackApp a, PackApp b) { return string.Compare(a.Title, b.Title, StringComparison.CurrentCulture); });
            return r;
        }
        static byte[] Piece(string serial, string file, string name)
        {
            Answer a = Cli.Adb(30, "-s", serial, "shell", "unzip -p '" + file + "' " + name + " | base64");
            try { return a.Ok && a.Text.Trim() != "" ? Convert.FromBase64String(a.Text) : null; } catch (FormatException) { return null; }
        }

        public static void Take(string serial, PackApp a)
        {
            string part = Path.Combine(App.Folder, "work", "app"); App.Remove(part); Directory.CreateDirectory(part);
            try
            {
                List<string> files = new List<string>();
                foreach (string l in Cli.Adb(30, "-s", serial, "shell", "pm path " + a.Package).Text.Split('\n'))
                {
                    if (!l.StartsWith("package:/")) continue;
                    string to = Path.Combine(part, files.Count + ".apk"); Answer r = Cli.Adb(600, "-s", serial, "pull", l.Substring(8).Trim(), to);
                    if (!r.Ok || !File.Exists(to)) { App.Log("pull: " + r.Text); throw new Trouble("האפליקציה „" + a.Title + "” לא הועתקה", "משאירים את הטלפון מחובר ודולק, ומנסים שוב."); }
                    files.Add(to);
                }
                if (files.Count == 0) throw new Trouble("האפליקציה „" + a.Title + "” לא נמצאה בטלפון", "בודקים שהיא עדיין מותקנת בו ומנסים שוב.");
                Add(files.ToArray(), Both);
            }
            finally { App.Remove(part); }
        }
    }
}
