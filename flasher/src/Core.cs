// What all parts of the program use: its folder, its log, its settings, and files that say what is in a version.
using System;
using System.Collections.Generic;
using System.Globalization;
using System.IO;
using System.Security.Cryptography;
using System.Text;

namespace F25Flasher
{
    // Something the person can be told as it is: a title, what happened, and what to do
    public sealed class Trouble : Exception
    {
        public readonly string Title, Help;
        public Trouble(string title, string help) : base(title) { Title = title; Help = help; }
        public Trouble(string title, string help, Exception inner) : base(title, inner) { Title = title; Help = help; }
    }

    public static class App
    {
        public const string Version = "1.4.0";
        public const string Name = "F25 צורב";
        public static string Folder = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "F25Flasher");
        public static string Beside = AppDomain.CurrentDomain.BaseDirectory;
        // where the versions are published; the first that has one is used
        public static string[] Sources =
        {
            "https://github.com/yeled-tov/f25-updates/releases/latest/download/",
            "https://github.com/yeled-tov/infinityx-f25-ota/releases/latest/download/"
        };

        static readonly object gate = new object();
        static string logFile;
        public static string LogFile { get { return logFile; } }

        public static void StartLog()
        {
            string dir = Path.Combine(Folder, "logs");
            Directory.CreateDirectory(dir);
            string[] old = Directory.GetFiles(dir, "*.txt");
            Array.Sort(old, StringComparer.Ordinal);
            for (int i = 0; i < old.Length - 30; i++) try { File.Delete(old[i]); } catch (IOException) { } catch (UnauthorizedAccessException) { }
            logFile = Path.Combine(dir, DateTime.Now.ToString("yyyy-MM-dd HH-mm-ss", CultureInfo.InvariantCulture) + ".txt");
            Log("F25Flasher " + Version + ", Windows " + Environment.OSVersion.Version + (Environment.Is64BitOperatingSystem ? " 64" : " 32") + ", " + Environment.ProcessorCount + " processors");
        }

        // what never appears in a report: the serial numbers of phones
        static readonly System.Collections.Generic.HashSet<string> hidden = new System.Collections.Generic.HashSet<string>();
        public static void Hide(string s) { if (s != null && s.Length > 4) lock (gate) hidden.Add(s); }

        public static void Log(string line)
        {
            lock (gate)
            {
                if (logFile == null) return;
                foreach (string s in hidden) line = line.Replace(s, "****");
                try { File.AppendAllText(logFile, DateTime.Now.ToString("HH:mm:ss.f ", CultureInfo.InvariantCulture) + line.TrimEnd() + Environment.NewLine, Encoding.UTF8); }
                catch (IOException) { } catch (UnauthorizedAccessException) { }
            }
        }

        // (the marks keep "1.2 GB" in its order inside Hebrew)
        public static string Size(long bytes) { return "\u200E" + Plain(bytes) + "\u200E"; }
        static string Plain(long bytes)
        {
            if (bytes >= 1L << 30) return (bytes / (double)(1L << 30)).ToString("0.0", CultureInfo.InvariantCulture) + " GB";
            return Math.Max(1, bytes >> 20) + " MB";
        }

        public static string Time(double seconds)
        {
            if (seconds < 50) return "פחות מדקה";
            int m = (int)Math.Ceiling(seconds / 60);
            if (m == 1) return "כדקה";
            if (m == 2) return "כשתי דקות";
            if (m < 90) return "כ־" + m + " דקות";
            return "יותר משעה";
        }

        public static string Hash(string file, Func<long, bool> done)
        {
            using (SHA256 h = SHA256.Create())
            using (FileStream f = new FileStream(file, FileMode.Open, FileAccess.Read, FileShare.Read, 1 << 20, FileOptions.SequentialScan))
            {
                byte[] b = new byte[1 << 20]; int n; long at = 0;
                while ((n = f.Read(b, 0, b.Length)) > 0)
                {
                    h.TransformBlock(b, 0, n, b, 0); at += n;
                    if (done != null && !done(at)) throw new OperationCanceledException();
                }
                h.TransformFinalBlock(b, 0, 0);
                return Hex(h.Hash);
            }
        }

        public static string Hex(byte[] b)
        {
            StringBuilder s = new StringBuilder();
            foreach (byte x in b) s.Append(x.ToString("x2"));
            return s.ToString();
        }

        public static void Remove(string path)
        {
            try
            {
                if (File.Exists(path)) File.Delete(path);
                else if (Directory.Exists(path)) Directory.Delete(path, true);
            }
            catch (IOException e) { Log("not removed: " + path + ": " + e.Message); }
            catch (UnauthorizedAccessException e) { Log("not removed: " + path + ": " + e.Message); }
        }
    }

    // "name=value" lines: f25-update.txt, f21-update.txt, and the settings of the program
    public sealed class Values
    {
        readonly Dictionary<string, string> v = new Dictionary<string, string>();
        public static Values Parse(string text)
        {
            Values r = new Values();
            foreach (string line in text.Split('\n'))
            {
                int i = line.IndexOf('=');
                if (i > 0) r.v[line.Substring(0, i).Trim()] = line.Substring(i + 1).Trim();
            }
            return r;
        }
        public static Values Load(string file)
        {
            try { return File.Exists(file) ? Parse(File.ReadAllText(file, Encoding.UTF8)) : new Values(); }
            catch (IOException) { return new Values(); }
        }
        public void Save(string file)
        {
            Directory.CreateDirectory(Path.GetDirectoryName(file));
            File.WriteAllText(file, ToString(), new UTF8Encoding(false));
        }
        public override string ToString()
        {
            StringBuilder s = new StringBuilder();
            foreach (KeyValuePair<string, string> x in v) s.Append(x.Key).Append('=').Append(x.Value).Append('\n');
            return s.ToString();
        }
        public string this[string k]
        {
            get { string r; return v.TryGetValue(k, out r) ? r : ""; }
            set { v[k] = value; }
        }
        public long Number(string k) { long n; return long.TryParse(this[k], NumberStyles.None, CultureInfo.InvariantCulture, out n) ? n : 0; }
    }

    // One version of the system, as f25-update.txt or f21-update.txt describes it
    public sealed class SystemVersion
    {
        public int Update; public string Android = "", Date = "", Url = "", Sha = "", ImageSha = ""; public long Size, ImageSize; public string Text = "";
        public string Image;                                  // the file that is flashed, when it is here
        public bool Own;                                      // a file the person chose, not one that was downloaded
        public bool Back;                                     // at its first start it lets the computer put back what was kept (Back.cs)

        // says why it cannot be used, or null
        public static SystemVersion Parse(string text, out string wrong)
        {
            Values v = Values.Parse(text);
            SystemVersion r = new SystemVersion { Text = text, Update = (int)v.Number("update"), Android = v["version"], Date = v["date"], Url = v["url"], Sha = v["sha256"].ToLowerInvariant(),
                                                  Size = v.Number("size"), ImageSize = v.Number("img_size"), ImageSha = v["img_sha256"].ToLowerInvariant(), Back = v.Number("back") > 0 };
            wrong = r.Update <= 0 ? "update" : r.Sha.Length != 64 ? "sha256" : r.ImageSha.Length != 64 ? "img_sha256" : r.Size < 1 ? "size" : r.ImageSize < 1 ? "img_size"
                : !Uri.IsWellFormedUriString(r.Url, UriKind.Absolute) || !(r.Url.StartsWith("https://") || Net.Local(r.Url)) ? "url" : null;
            return wrong == null ? r : null;
        }

        public string Title { get { return Update > 0 ? "עדכון " + Update : "הקובץ שלי"; } }
    }
}
