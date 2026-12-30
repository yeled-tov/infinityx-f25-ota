// The version that is on this computer, the newer one on the internet, and Google's tools.
using System;
using System.Collections.Generic;
using System.ComponentModel;
using System.Diagnostics;
using System.IO;
using System.IO.Compression;
using System.Security.Cryptography;

namespace F25Flasher
{
    public static class Store
    {
        static readonly string settingsFile = "settings.ini";
        public static Values Settings = new Values();

        public static void Open()
        {
            Directory.CreateDirectory(App.Folder);
            Settings = Values.Load(Path.Combine(App.Folder, settingsFile));
            Kind.Now = Kind.Of(Settings["phone"]);
        }
        public static void Keep(string name, string value) { Settings[name] = value; try { Settings.Save(Path.Combine(App.Folder, settingsFile)); } catch (IOException e) { App.Log(e.Message); } }

        // the large files: beside the rest, or on another drive when that one is full
        public static string Files { get { string f = Settings["files"]; return f != "" && Directory.Exists(Path.GetPathRoot(f)) ? f : App.Folder; } }

        static long Free(string dir) { try { return new DriveInfo(Path.GetPathRoot(dir)).AvailableFreeSpace; } catch (Exception e) { App.Log(dir + ": " + e.Message); return -1; } }

        public static void Room(long need, long here)
        {
            if (Free(Files) + here >= need) return;
            string best = null; long most = 0;
            foreach (DriveInfo d in DriveInfo.GetDrives())
                try { if (d.DriveType == DriveType.Fixed && d.IsReady && d.DriveFormat == "NTFS" && d.AvailableFreeSpace > most) { most = d.AvailableFreeSpace; best = d.Name; } }
                catch (IOException) { } catch (UnauthorizedAccessException) { }
            if (best != null && most >= need && !string.Equals(Path.GetPathRoot(Files), best, StringComparison.OrdinalIgnoreCase))
            {
                string dir = Path.Combine(best, "F25Flasher");
                try { Directory.CreateDirectory(dir); App.Log("the files go to " + dir); Keep("files", dir); return; }
                catch (UnauthorizedAccessException e) { App.Log(e.Message); } catch (IOException e) { App.Log(e.Message); }
            }
            throw new Trouble("אין מספיק מקום במחשב", "צריך " + App.Size(need) + " פנויים בכונן, ויש " + App.Size(Math.Max(0, Free(Files))) + ". מפנים מקום ומנסים שוב.");
        }

        // every phone has versions of its own
        static string Mine { get { return Path.Combine(Files, Kind.Now.Folder); } }
        static string Dir(int update) { return Path.Combine(Mine, "versions", update.ToString()); }

        // the newest version that is here and whole, or null
        public static SystemVersion Here()
        {
            SystemVersion best = null;
            string dir = Path.Combine(Mine, "versions");
            if (!Directory.Exists(dir)) return null;
            foreach (string d in Directory.GetDirectories(dir))
            {
                string info = Path.Combine(d, "info.txt"), image = Path.Combine(d, "system.img"), wrong;
                if (!File.Exists(info) || !File.Exists(image)) continue;
                SystemVersion v;
                try { v = SystemVersion.Parse(File.ReadAllText(info), out wrong); } catch (IOException) { continue; }
                if (v == null || new FileInfo(image).Length != v.ImageSize) continue;
                v.Image = image;
                if (best == null || v.Update > best.Update) best = v;
            }
            return best;
        }

        // the newest one that was published, or null when there is none
        public static SystemVersion Newest()
        {
            foreach (string s in App.Sources)
            {
                string t = Net.Text(s + Kind.Now.File), wrong;
                if (t == null) continue;
                SystemVersion v = SystemVersion.Parse(t, out wrong);
                if (v != null) { App.Log("published: " + v.Update + " at " + s); return v; }
                App.Log(s + ": " + wrong + " is wrong");
            }
            return null;
        }

        // a newer version of this program: { version, url, sha256, size }, or null
        public static Values NewProgram()
        {
            foreach (string s in App.Sources)
            {
                string t = Net.Text(s + "f25-flasher.txt");
                if (t == null) continue;
                Values v = Values.Parse(t); System.Version now, then;
                if (System.Version.TryParse(v["version"], out then) && System.Version.TryParse(App.Version, out now) && then > now && v["sha256"].Length == 64 && v.Number("size") > 0
                    && (v["url"].StartsWith("https://") || Net.Local(v["url"]))) return v;
                return null;
            }
            return null;
        }

        public delegate bool Step(string what, double part, string more);      // part: 0 to 1

        public static Progress Loading(string what, double from, double to, Step p)
        {
            return delegate(long have, long all, double speed)
            {
                string more = App.Size(have) + " מתוך " + App.Size(all);
                if (speed > 1) more += "  ·  " + (speed / (1 << 20)).ToString("0.0", System.Globalization.CultureInfo.InvariantCulture) + " MB לשנייה  ·  נשאר " + App.Time((all - have) / speed);
                return p(what, from + (to - from) * have / all, more);
            };
        }

        // downloads a version and makes it ready; the ones before it are deleted when it is
        public static SystemVersion Fetch(SystemVersion v, Step p)
        {
            string packed = Path.Combine(Mine, "download", "update-" + v.Update + ".img.xz");
            long have = File.Exists(packed) ? v.Size : File.Exists(packed + ".part") ? new FileInfo(packed + ".part").Length : 0;
            Room(v.Size + v.ImageSize + (200L << 20), have);
            packed = Path.Combine(Mine, "download", "update-" + v.Update + ".img.xz");
            string down = Path.GetDirectoryName(packed); Directory.CreateDirectory(down);
            foreach (string f in Directory.GetFiles(down)) if (!f.StartsWith(packed, StringComparison.OrdinalIgnoreCase)) App.Remove(f);      // of a version nobody wants any more
            App.Log("downloading " + v.Url);
            Net.Get(v.Url, packed, v.Size, v.Sha, Loading("מוריד את " + v.Title, 0, 0.8, p));
            string dir = Dir(v.Update), image = Path.Combine(dir, "system.img");
            Unpack(packed, image, v.ImageSize, v.ImageSha, "מכין את הקובץ לצריבה", 0.8, p);
            File.WriteAllText(Path.Combine(dir, "info.txt"), v.Text);
            v.Image = image; Checked = image;
            App.Remove(packed);
            foreach (string d in Directory.GetDirectories(Path.Combine(Mine, "versions")))
                if (!string.Equals(Path.GetFullPath(d), Path.GetFullPath(dir), StringComparison.OrdinalIgnoreCase)) { App.Log("deleting the version before: " + d); App.Remove(d); }
            return v;
        }

        // sha: empty when nobody knows it
        static string Unpack(string packed, string image, long size, string sha, string what, double from, Step p)
        {
            Directory.CreateDirectory(Path.GetDirectoryName(image));
            string part = image + ".part"; long all = new FileInfo(packed).Length, wrote = 0;
            string got;
            try
            {
                using (SHA256 h = SHA256.Create())
                using (FileStream o = new FileStream(part, FileMode.Create, FileAccess.Write, FileShare.None, 1 << 20))
                {
                    if (size > 0) o.SetLength(size);
                    XzReader.Unpack(packed, delegate(byte[] b, int n) { if (size > 0 && wrote + n > size) throw new InvalidDataException("larger than it should be"); o.Write(b, 0, n); h.TransformBlock(b, 0, n, b, 0); wrote += n; },
                        delegate(long at) { return p(what, from + (1 - from) * at / all, "עוד מעט מוכן. זה קורה פעם אחת לכל גרסה."); });
                    h.TransformFinalBlock(new byte[0], 0, 0); got = App.Hex(h.Hash);
                }
            }
            catch (InvalidDataException e) { App.Log("unpack: " + e.Message); App.Remove(part); App.Remove(packed.StartsWith(Files) ? packed : part); throw new Trouble("הקובץ לא תקין", "הקובץ פגום ולכן לא ישמש לצריבה. מנסים שוב, או מורידים אותו מחדש.", e); }
            catch (EndOfStreamException e) { App.Log("unpack: " + e.Message); App.Remove(part); throw new Trouble("הקובץ לא שלם", "כנראה ההורדה שלו נקטעה באמצע. מורידים אותו מחדש.", e); }
            catch (IOException e) { App.Remove(part); if (Net.Full(e)) throw new Trouble("אין מקום פנוי בכונן", "מפנים מקום במחשב ומנסים שוב.", e); throw; }
            catch (OperationCanceledException) { App.Remove(part); throw; }
            if (sha != "" && got != sha) { App.Remove(part); App.Remove(packed.StartsWith(Files) ? packed : part); throw new Trouble("הקובץ לא תקין", "הבדיקה של הקובץ נכשלה ולכן הוא לא ישמש לצריבה. מורידים אותו מחדש."); }
            App.Remove(image); File.Move(part, image);
            return got;
        }

        // The image is read whole once every time the program runs: a disk can fail, and nobody should flash half a file.
        public static string Checked;
        public static void Check(SystemVersion v, Step p)
        {
            if (Checked == v.Image) return;
            if (!File.Exists(v.Image)) throw new Trouble("הקובץ של הגרסה חסר", "מורידים את הגרסה שוב במסך הראשון.");
            if (v.ImageSha != "")
            {
                string got = App.Hash(v.Image, delegate(long at) { return p("בודק שהקובץ שלם", (double)at / v.ImageSize, ""); });
                if (got != v.ImageSha) { App.Log("the image changed: " + got); if (!v.Own) App.Remove(Path.GetDirectoryName(v.Image)); throw new Trouble("הקובץ במחשב נפגם", "הקובץ השתנה מאז שירד ולכן הוא נמחק. מורידים את הגרסה שוב."); }
            }
            Checked = v.Image;
        }

        // a file the person has: .img or .img.xz. If it is a version that was published, its SHA-256 is known
        public static SystemVersion Own(string file, SystemVersion known, Step p)
        {
            long size = new FileInfo(file).Length;
            SystemVersion v = new SystemVersion { Own = true, Date = File.GetLastWriteTime(file).ToString("dd.MM.yyyy") };
            if (file.EndsWith(".xz", StringComparison.OrdinalIgnoreCase))
            {
                Room(size * 5 / 2, 0);
                string image = Path.Combine(Mine, "own", "system.img");
                bool same = known != null && known.Size == size;
                v.ImageSha = Unpack(file, image, 0, "", "מכין את הקובץ לצריבה", 0, p);
                if (same && v.ImageSha == known.ImageSha) { v.Update = known.Update; v.Android = known.Android; v.Date = known.Date; v.Back = known.Back; }
                v.Image = image;
            }
            else { v.Image = file; v.ImageSha = App.Hash(file, delegate(long at) { return p("בודק את הקובץ", (double)at / size, ""); }); }
            v.ImageSize = new FileInfo(v.Image).Length;
            byte[] b = new byte[2048];
            using (FileStream f = File.OpenRead(v.Image)) f.Read(b, 0, b.Length);
            bool ext4 = b[1080] == 0x53 && b[1081] == 0xEF;
            long blocks = BitConverter.ToUInt32(b, 1028), each = 1024L << b[1048];
            if (!ext4 || blocks * each > v.ImageSize || v.ImageSize < 1L << 30 && !Testing)
                throw new Trouble("זה לא קובץ של המערכת", "בוחרים את הקובץ שמסתיים ב־.img.xz או ב־.img, בדיוק כמו שהורד מאתר העדכונים.");
            // the image of the F21 is never bigger than this, and that of the F25 always is (scripts/make_f21.sh)
            if ((v.ImageSize <= 3268L << 20) != (Kind.Now == Kind.F21) && !Testing)
                throw new Trouble("הקובץ הזה הוא לא של " + Kind.Now.Id, "לכל טלפון יש קובץ משלו. בוחרים את הקובץ של " + Kind.Now.Id + ", או מחליפים את הטלפון במסך הראשון.");
            Checked = v.Image;
            return v;
        }
        public static bool Testing;
    }

    // adb, fastboot and the driver come from Google's own address. The SHA-256 of each file is known in advance.
    public static class Tools
    {
        const string From = "https://dl.google.com/android/repository/";
        public static string Mirror = From;                   // the tests
        struct Pack { public string File, Sha; public long Size; }
        static readonly Pack platform = new Pack { File = "platform-tools_r36.0.0-win.zip", Sha = "12c2841f354e92a0eb2fd7bf6f0f9bf8538abce7bd6b060ac8349d6f6a61107c", Size = 7138784 };
        static readonly Pack driver = new Pack { File = "usb_driver_r13-windows.zip", Sha = "360b01d3dfb6c41621a3a64ae570dfac2c9a40cca1b5a1f136ae90d02f5e9e0b", Size = 8682039 };

        public static string Fixed;                           // the tests: a folder with stand-ins
        static string Folder { get { return Fixed ?? Path.Combine(App.Folder, "tools"); } }
        public static string Adb { get { return Path.Combine(Folder, "adb.exe"); } }
        public static string Fastboot { get { return Path.Combine(Folder, "fastboot.exe"); } }
        static string Inf { get { return Path.Combine(App.Folder, "driver", "usb_driver", "android_winusb.inf"); } }
        static readonly string[] files = { "adb.exe", "fastboot.exe", "AdbWinApi.dll", "AdbWinUsbApi.dll", "libwinpthread-1.dll", "NOTICE.txt", "source.properties" };

        public static bool Ready { get { return File.Exists(Adb) && File.Exists(Fastboot) && (Fixed != null || File.Exists(Path.Combine(Folder, "source.properties")) && File.Exists(Inf)); } }

        public static void Fetch(Store.Step p)
        {
            if (Ready) return;
            Load(platform, delegate(string zip)
            {
                Directory.CreateDirectory(Folder);
                using (ZipArchive z = ZipFile.OpenRead(zip))
                    foreach (string n in files)                // source.properties last: with it the folder is whole
                    {
                        ZipArchiveEntry e = z.GetEntry("platform-tools/" + n);
                        if (e != null) e.ExtractToFile(Path.Combine(Folder, n), true);
                        else if (n.EndsWith(".exe") || n.EndsWith("Api.dll")) throw new InvalidDataException(n + " is not in the file");
                    }
            }, "מוריד את כלי הצריבה של גוגל", 0, 0.6, p);
            Load(driver, delegate(string zip)
            {
                string to = Path.GetDirectoryName(Path.GetDirectoryName(Inf));
                App.Remove(to); Directory.CreateDirectory(to);
                ZipFile.ExtractToDirectory(zip, to);
            }, "מוריד את מנהל ההתקן של גוגל", 0.6, 1, p);
        }

        static void Load(Pack x, Action<string> open, string what, double from, double to, Store.Step p)
        {
            string zip = Path.Combine(App.Folder, "download-tools", x.File);
            Net.Get(Mirror + x.File, zip, x.Size, x.Sha, delegate(long have, long all, double speed) { return p(what, from + (to - from) * have / all, App.Size(have) + " מתוך " + App.Size(all)); });
            try { open(zip); }
            catch (InvalidDataException e) { throw new Trouble("הכלים של גוגל לא נפתחו", "מנסים שוב.", e); }
            App.Remove(zip);
        }

        // Windows keeps every driver it accepted here
        public static bool DriverHere
        {
            get
            {
                if (Fixed != null) return !File.Exists(Path.Combine(Fixed, "no-driver"));
                try { return Directory.GetDirectories(Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.Windows), "System32", "DriverStore", "FileRepository"), "android_winusb.inf_*").Length > 0; }
                catch (UnauthorizedAccessException) { return false; } catch (IOException) { return false; }
            }
        }

        // asks Windows for permission. false: the person said no
        public static bool InstallDriver()
        {
            if (Fixed != null) { App.Remove(Path.Combine(Fixed, "no-driver")); return true; }
            string system = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.Windows), Environment.Is64BitOperatingSystem && !Environment.Is64BitProcess ? "Sysnative" : "System32");
            ProcessStartInfo i = new ProcessStartInfo(Path.Combine(system, "pnputil.exe"), "/add-driver \"" + Inf + "\" /install") { Verb = "runas", UseShellExecute = true, WindowStyle = ProcessWindowStyle.Hidden };
            try
            {
                using (Process w = Process.Start(i))
                {
                    w.WaitForExit(600000);                     // Windows may ask, and wait for the answer
                    App.Log("pnputil: " + (w.HasExited ? w.ExitCode.ToString() : "still running"));
                }
            }
            catch (Win32Exception e) { App.Log("pnputil: " + e.Message); return false; }
            if (!DriverHere) throw new Trouble("מנהל ההתקן לא הותקן", "מפעילים את המחשב מחדש ומנסים שוב. אם זה חוזר, מפעילים את Windows Update ומתקינים עדכונים.");
            return true;
        }
    }
}
