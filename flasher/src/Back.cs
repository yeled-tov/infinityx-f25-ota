// What is on a phone, kept on this computer while the phone is flashed, and put back when it is done: people, messages, calls,
// pictures, documents, a few settings. Afterwards it is deleted here. The program never shows and never writes down what is in it.
using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Globalization;
using System.IO;
using System.Reflection;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading;

namespace F25Flasher
{
    // one kind of things
    public sealed class Part
    {
        public string Id, Title, Hint = ""; public string[] Folders;      // Folders: of the storage; null for what is no file
        public long Count, Bytes; public bool On = true, Returned;
        public bool Rows { get { return Folders == null && Id != "settings"; } }
        public string Amount
        {
            get
            {
                string n = Count.ToString("N0", CultureInfo.InvariantCulture);
                return Folders != null ? (Count == 1 ? "קובץ אחד" : n + " קבצים") + ", " + App.Size(Bytes) : n;
            }
        }
    }

    public sealed class Backup
    {
        // Owner: which phone it is from (Back.Owner)
        public string Dir = "", Phone = "", Owner = ""; public DateTime When; public List<Part> Parts = new List<Part>();
        public long Bytes { get { long n = 0; foreach (Part p in Parts) if (p.On) n += p.Bytes; return n; } }
        public string Names(bool left) { string s = ""; foreach (Part p in Parts) if (p.On && !(left && p.Returned)) s += (s == "" ? "" : ", ") + p.Title; return s; }
    }

    public static class Back
    {
        public static string Home { get { return Path.Combine(App.Folder, "back"); } }
        const string About = "about.txt", There = "/data/local/tmp/f25back";             // on the phone (flasher/phone/back.sh)
        public delegate bool Step(double part, string text);      // false stops

        // what each kind is. The folders that no kind has come with the documents
        static List<Part> Kinds()
        {
            return new List<Part>
            {
                new Part { Id = "contacts", Title = "אנשי קשר" },
                new Part { Id = "google", Title = "אנשי קשר מחשבון גוגל", Hint = "חוזרים גם לבד, אם מחברים אחר כך את אותו חשבון" },
                new Part { Id = "sms", Title = "הודעות SMS" },
                new Part { Id = "calls", Title = "יומן השיחות" },
                new Part { Id = "pictures", Title = "תמונות וסרטונים", Folders = new string[] { "DCIM", "Pictures", "Movies" } },
                new Part { Id = "music", Title = "מוזיקה והקלטות", Folders = new string[] { "Music", "Ringtones", "Notifications", "Alarms", "Podcasts", "Audiobooks", "Recordings" } },
                new Part { Id = "files", Title = "מסמכים והורדות", Folders = new string[] { "Documents", "Download" } },
                new Part { Id = "whatsapp", Title = "הגיבוי של WhatsApp", Hint = "השיחות חוזרות כשמתקינים WhatsApp עם אותו מספר", Folders = new string[] { "Android/media/com.whatsapp", "Android/media/com.whatsapp.w4b" } },
                new Part { Id = "settings", Title = "הגדרות תצוגה וצליל", Hint = "גודל הטקסט, זמן כיבוי המסך, מצב כהה, עוצמות ועוד" }
            };
        }

        // the settings that mean the same in every phone
        static readonly string[] settings =
        {
            "system font_scale", "system screen_off_timeout", "system screen_brightness_mode", "system time_12_24", "system accelerometer_rotation", "system haptic_feedback_enabled",
            "system sound_effects_enabled", "system dtmf_tone", "system lockscreen_sounds_enabled", "system vibrate_when_ringing", "system volume_ring", "system volume_ring_speaker",
            "system volume_music_speaker", "system volume_alarm", "system volume_alarm_speaker", "system volume_notification", "system volume_notification_speaker",
            "secure ui_night_mode", "secure long_press_timeout", "secure lock_screen_show_notifications", "secure lock_screen_allow_private_notifications", "global auto_time", "global auto_time_zone"
        };

        static Answer Sh(string serial, int seconds, string line) { return Cli.Adb(seconds, "-s", serial, "shell", line); }
        static Answer Ask(string serial, int seconds, string what, Action<string> heard = null) { return Cli.Tool(Tools.Adb, seconds, heard, null, "-s", serial, "shell", "sh " + There + "/back.sh " + what); }

        static Trouble Cut(string what, Answer a)
        {
            if (a != null) App.Log(what + " -> " + (a.TimedOut ? "no answer" : a.Code.ToString()) + " " + Quiet(a.Text));
            return new Trouble("החיבור לטלפון נקטע", "משאירים את הטלפון מחובר, דולק ופתוח, ומנסים שוב. עדיף ליציאת USB שמאחורי המחשב ולא דרך מפצל.");
        }
        // nothing of a person into the report: only our own words
        static string Quiet(string s)
        {
            StringBuilder r = new StringBuilder(); foreach (string l in s.Split('\n')) if (Regex.IsMatch(l, @"^(wrong |ok \d+$|[a-z]+=-?\d+$|adb: |error: )")) r.Append(Regex.Replace(l, @"'[^']*'", "'…'")).Append(" | ");
            return r.ToString();
        }

        static void Bring(string serial)
        {
            string work = Path.Combine(App.Folder, "work", "back"); App.Remove(work); Directory.CreateDirectory(work);
            foreach (string f in new string[] { "back.apk", "back.sh" }) using (Stream s = Assembly.GetExecutingAssembly().GetManifestResourceStream(f)) using (FileStream o = File.Create(Path.Combine(work, f))) s.CopyTo(o);
            Answer a = Sh(serial, 20, "rm -rf " + There + "; mkdir -p " + There); if (!a.Ok) throw Cut("mkdir", a);
            foreach (string f in new string[] { "back.apk", "back.sh" }) { a = Cli.Adb(60, "-s", serial, "push", Path.Combine(work, f), There + "/" + f); if (!a.Ok) throw Cut("push " + f, a); }
            App.Remove(work);
        }
        static void Clean(string serial) { Sh(serial, 20, "rm -rf " + There); }

        static void Lists(string serial, List<Part> parts)
        {
            foreach (Part p in parts)
            {
                if (p.Folders == null) continue;
                string f = Path.Combine(App.Folder, "work", p.Id + ".list"); Directory.CreateDirectory(Path.GetDirectoryName(f)); File.WriteAllText(f, string.Join("\n", p.Folders) + "\n", new UTF8Encoding(false));
                Answer a = Cli.Adb(30, "-s", serial, "push", f, There + "/" + p.Id + ".list"); App.Remove(f); if (!a.Ok) throw Cut("push list", a);
            }
        }

        static void Measure(string serial, Part p, out long count, out long bytes)
        {
            Answer a = Ask(serial, 240, "size " + p.Id); count = 0; bytes = 0;
            if (!a.Ok || !a.Text.TrimEnd().EndsWith("end")) throw Cut("size " + p.Id, a);
            foreach (string l in a.Text.Split('\n')) { long n; if (long.TryParse(l.Trim(), NumberStyles.None, CultureInfo.InvariantCulture, out n)) { count++; bytes += n; } }
        }

        // ---------- what is on it ----------
        public static List<Part> See(string serial, Step said)
        {
            List<Part> all = Kinds(), r = new List<Part>();
            if (!said(0, "")) throw new OperationCanceledException();
            Bring(serial);
            Answer a = Ask(serial, 150, "look"); Dictionary<string, long> n = new Dictionary<string, long>();
            foreach (Match m in Regex.Matches(a.Text, @"^([a-z]+)=(-?\d+)$", RegexOptions.Multiline)) n[m.Groups[1].Value] = long.Parse(m.Groups[2].Value, CultureInfo.InvariantCulture);
            App.Log("on the phone: " + Quiet(a.Text));
            if (n.Count == 0 && !a.Ok) throw Cut("look", null);
            a = Ask(serial, 30, "dirs"); if (!a.Ok) throw Cut("dirs", a);
            List<string> dirs = new List<string>(); foreach (string l in a.Text.Split('\n')) if (l.Trim() != "") dirs.Add(l.TrimEnd('\r'));
            List<string> free = new List<string>(dirs);
            foreach (Part p in all) if (p.Folders != null) { p.Folders = Array.FindAll(p.Folders, delegate(string x) { return dirs.Contains(x); }); foreach (string x in p.Folders) free.Remove(x); }
            foreach (Part p in all) if (p.Id == "files") { List<string> f = new List<string>(p.Folders); f.AddRange(free); p.Folders = f.ToArray(); }
            Lists(serial, all);
            int done = 0;
            foreach (Part p in all)
            {
                if (!said(++done / (double)all.Count, p.Title)) throw new OperationCanceledException();
                if (p.Rows) { long c; p.Count = n.TryGetValue(p.Id, out c) ? c : -1; p.Bytes = p.Count * 600; }
                else if (p.Folders != null) { if (p.Folders.Length > 0) Measure(serial, p, out p.Count, out p.Bytes); }
                else p.Count = Settings(serial).Count;
                if (p.Count != 0) r.Add(p);
                if (p.Count < 0) p.On = false;                // the phone does not give them
            }
            string s = ""; foreach (Part p in r) s += " " + p.Id + "=" + p.Count + (p.Folders != null ? "/" + p.Bytes : ""); App.Log("to keep:" + s);
            return r;
        }

        static Dictionary<string, string> Settings(string serial)
        {
            Dictionary<string, string> r = new Dictionary<string, string>();
            foreach (string t in new string[] { "system", "secure", "global" })
                foreach (string l in Sh(serial, 30, "settings list " + t).Text.Split('\n'))
                {
                    int i = l.IndexOf('='); if (i < 1) continue;
                    string k = t + " " + l.Substring(0, i), v = l.Substring(i + 1).Trim();
                    if (Array.IndexOf(settings, k) >= 0 && Regex.IsMatch(v, @"^-?[0-9.]{1,12}$")) r[k] = v;
                }
            return r;
        }

        public static long Fixed = -1;                         // only for the tests
        public static long Room { get { if (Fixed >= 0) return Fixed; try { return new DriveInfo(Path.GetPathRoot(Path.GetFullPath(App.Folder))).AvailableFreeSpace; } catch (IOException) { return long.MaxValue; } } }
        public static long Needs(List<Part> parts) { long n = 200L << 20; foreach (Part p in parts) if (p.On) n += p.Bytes + p.Count * 1024; return n; }

        // which phone it was, without writing its number down: things of one person never go to the phone of another by themselves
        public static string Owner(string serial) { using (System.Security.Cryptography.SHA256 h = System.Security.Cryptography.SHA256.Create()) return App.Hex(h.ComputeHash(Encoding.UTF8.GetBytes("f25 back " + serial))).Substring(0, 16); }
        public static Backup Of(string serial) { string o = Owner(serial); return Left().Find(delegate(Backup x) { return x.Owner == o; }); }

        // ---------- keeping ----------
        public static Backup Save(string serial, string phone, List<Part> parts, Step said)
        {
            Backup b = new Backup { Phone = phone, Owner = Owner(serial), When = DateTime.Now, Parts = parts.FindAll(delegate(Part p) { return p.On && p.Count > 0; }) };
            b.Dir = Path.Combine(Home, b.When.ToString("yyyy-MM-dd HH-mm-ss", CultureInfo.InvariantCulture)); Directory.CreateDirectory(b.Dir);
            bool whole = false;
            try
            {
                double sum = 1, at = 0; foreach (Part p in b.Parts) sum += Cost(p, false);
                Lists(serial, b.Parts);
                foreach (Part p in b.Parts)
                {
                    double from = at, mine = Cost(p, false); Part q = p;
                    Func<double, bool> on = delegate(double x) { return said((from + mine * Math.Min(1, x)) / sum, "שומר: " + q.Title); };
                    if (!on(0)) throw new OperationCanceledException();
                    if (p.Folders != null) SaveFiles(serial, b, p, on);
                    else if (p.Rows) SaveRows(serial, b, p);
                    else
                    {
                        Values v = new Values(); foreach (KeyValuePair<string, string> x in Settings(serial)) v[x.Key] = x.Value;
                        v.Save(Path.Combine(b.Dir, p.Id + ".txt"));
                    }
                    at += mine;
                }
                // the phone is erased after this: everything has to be on the disk, and not only on its way there
                foreach (string f in Directory.GetFiles(b.Dir)) using (FileStream d = new FileStream(f, FileMode.Open, FileAccess.ReadWrite)) d.Flush(true);
                Write(b); using (FileStream d = new FileStream(Path.Combine(b.Dir, About), FileMode.Open, FileAccess.ReadWrite)) d.Flush(true);
                whole = true;
                App.Log("kept: " + b.Parts.Count + " kinds, " + b.Bytes + " bytes");
                return b;
            }
            catch (IOException e) { if (Net.Full(e)) throw new Trouble("אין מקום פנוי בכונן", "מפנים מקום במחשב, או מסמנים פחות דברים, ומנסים שוב. שום דבר לא נמחק מהטלפון.", e); throw; }
            finally { if (!whole) App.Remove(b.Dir); Clean(serial); }
        }
        // seconds, more or less
        public static double Seconds(List<Part> parts, bool put) { double s = 5; foreach (Part p in parts) if (p.On && !(put && p.Returned)) s += Cost(p, put); return s; }
        static double Cost(Part p, bool put) { return p.Folders != null ? p.Bytes / 25e6 + p.Count * (put ? 0.015 : 0.002) + 1 : 3 + Math.Max(0, p.Count) * (put ? 0.03 : 0.002); }

        static void SaveRows(string serial, Backup b, Part p)
        {
            string there = There + "/" + p.Id, here = Path.Combine(b.Dir, p.Id + ".json");
            Answer a = Ask(serial, 300, "save-rows " + p.Id); App.Log("save " + p.Id + ": " + Quiet(a.Text));
            Match m = Regex.Match(a.Text, @"^ok (\d+)$", RegexOptions.Multiline);
            if (!m.Success) throw new Trouble("אי אפשר לשמור: " + p.Title, "הטלפון לא מוסר אותם. חוזרים, מורידים את הסימון שלהם ומעבירים אותם בדרך אחרת. שום דבר לא נמחק.");
            Answer g = Cli.Adb(300, "-s", serial, "pull", there, here); if (!g.Ok || !File.Exists(here)) throw Cut("pull", g);
            long n = 0; using (StreamReader r = new StreamReader(here, Encoding.UTF8)) while (r.ReadLine() != null) n++;
            p.Count = long.Parse(m.Groups[1].Value, CultureInfo.InvariantCulture); p.Bytes = new FileInfo(here).Length;
            if (n != p.Count) { App.Log("saved " + p.Count + ", here " + n); throw Cut("count", null); }
        }

        static Process Start(string line, bool toPhone)
        {
            ProcessStartInfo i = new ProcessStartInfo(Tools.Adb, line) { UseShellExecute = false, CreateNoWindow = true, RedirectStandardOutput = true, RedirectStandardInput = true, RedirectStandardError = true, WorkingDirectory = Path.GetDirectoryName(Tools.Adb) };
            Process p = new Process { StartInfo = i }; p.Start(); Cli.Mine(p, true);
            p.ErrorDataReceived += delegate { }; p.BeginErrorReadLine();
            if (toPhone) { p.OutputDataReceived += delegate { }; p.BeginOutputReadLine(); } else p.StandardInput.Close();
            return p;
        }
        static void End(Process p) { Cli.Mine(p, false); try { if (!p.HasExited) p.Kill(); } catch (InvalidOperationException) { } catch (System.ComponentModel.Win32Exception) { } p.Dispose(); }

        // the end that the phone's own tar tells
        static string Result(string serial, int seconds)
        {
            for (DateTime from = DateTime.UtcNow; ; Thread.Sleep(Tools.Fixed != null ? 30 : 500))
            {
                string r = Sh(serial, 20, "cat " + There + "/rc 2> /dev/null").Text.Trim(); bool said = Regex.IsMatch(r, @"^\d+$");
                if (said || r != "" || (DateTime.UtcNow - from).TotalSeconds > seconds) return said ? r : "";      // other words: the phone is not there
            }
        }

        static void SaveFiles(string serial, Backup b, Part p, Func<double, bool> on)
        {
            string here = Path.Combine(b.Dir, p.Id + ".tar"); TarCount tar = new TarCount(); long all = 0; DateTime last = DateTime.UtcNow; bool stopped = false;
            Process x = Start("-s " + serial + " exec-out \"sh " + There + "/back.sh save " + p.Id + "\"", false);
            // a phone that is gone says nothing any more, and the reading would wait for it
            Timer dog = new Timer(delegate { if ((DateTime.UtcNow - last).TotalSeconds > 45) try { x.Kill(); } catch (InvalidOperationException) { } catch (System.ComponentModel.Win32Exception) { } }, null, 5000, 5000);
            try
            {
                using (FileStream f = new FileStream(here, FileMode.Create, FileAccess.Write, FileShare.None, 1 << 20))
                {
                    Stream s = x.StandardOutput.BaseStream; byte[] d = new byte[1 << 18]; int n;
                    while ((n = s.Read(d, 0, d.Length)) > 0) { last = DateTime.UtcNow; f.Write(d, 0, n); tar.Take(d, n); all += n; if (!on(all / (double)(p.Bytes + p.Count * 1024 + 1))) { stopped = true; break; } }
                }
            }
            finally { dog.Dispose(); End(x); }
            if (stopped) throw new OperationCanceledException();
            string rc = tar.Whole ? Result(serial, 15) : "";
            App.Log("save " + p.Id + ": " + rc + ", " + tar.Files + " files of " + p.Count + ", " + tar.Bytes + " bytes of " + p.Bytes + (tar.Whole ? "" : ", cut off"));
            if (!tar.Whole || rc == "") throw Cut("tar", null);
            if (tar.Files < p.Count) throw new Trouble("חלק מהקבצים לא נקראו", "ב„" + p.Title + "” נקראו " + tar.Files + " קבצים מתוך " + p.Count + ". מנסים שוב, או מעתיקים אותם ביד ומורידים את הסימון. שום דבר לא נמחק מהטלפון.");
            p.Count = tar.Files; p.Bytes = tar.Bytes;
        }

        static void Write(Backup b)
        {
            Values v = new Values(); v["phone"] = b.Phone; v["owner"] = b.Owner; v["when"] = b.When.Ticks.ToString(CultureInfo.InvariantCulture);
            foreach (Part p in b.Parts)
            {
                v[p.Id] = p.Count + " " + p.Bytes + (p.Returned ? " returned" : "");
                if (p.Folders != null) v[p.Id + ".folders"] = string.Join("/|", p.Folders);
            }
            v["whole"] = "1"; string f = Path.Combine(b.Dir, About); v.Save(f + ".new"); if (File.Exists(f)) File.Replace(f + ".new", f, null); else File.Move(f + ".new", f);
        }

        // what was kept and has not gone back yet. What was left in the middle of keeping is of no use: the phone still had it
        public static List<Backup> Left()
        {
            List<Backup> r = new List<Backup>(); if (!Directory.Exists(Home)) return r;
            foreach (string d in Directory.GetDirectories(Home))
            {
                Values v = Values.Load(Path.Combine(d, About)); if (v["whole"] != "1") { App.Remove(d); continue; }
                Backup b = new Backup { Dir = d, Phone = v["phone"], Owner = v["owner"], When = new DateTime(v.Number("when")) };
                foreach (Part p in Kinds())
                {
                    string[] x = v[p.Id].Split(' '); if (x.Length < 2) continue;
                    p.Count = long.Parse(x[0], CultureInfo.InvariantCulture); p.Bytes = long.Parse(x[1], CultureInfo.InvariantCulture); p.Returned = x.Length > 2;
                    if (p.Folders != null) p.Folders = v[p.Id + ".folders"].Split(new string[] { "/|" }, StringSplitOptions.None);
                    b.Parts.Add(p);
                }
                r.Add(b);
            }
            r.Sort(delegate(Backup x, Backup y) { return y.When.CompareTo(x.When); }); return r;
        }

        public static void Forget(Backup b) { App.Remove(b.Dir); App.Log("deleted from this computer: " + !Directory.Exists(b.Dir)); }

        // ---------- the way back ----------
        const string Mark = "F25-KEY:";
        // the word to a phone that is flashed (flasher/data/make_fresh.sh), with the key of this computer: it lets us in at its first start
        public static void Word(string image, string key)
        {
            byte[] b = File.ReadAllBytes(image), m = Encoding.ASCII.GetBytes(Mark + "--------"); int at = -1;
            for (int i = 0; i + 4096 <= b.Length && at < 0; i += 4096) { int k = 0; while (k < m.Length && b[i + k] == m[k]) k++; if (k == m.Length) at = i; }
            if (at < 0) throw new InvalidDataException("no place for the key");
            byte[] w = Encoding.ASCII.GetBytes(key + "\n"); if (w.Length > 1000) throw new InvalidDataException("the key is " + w.Length + " bytes");
            w.CopyTo(b, at); File.WriteAllBytes(image, b);
        }
        // the one adb shows to phones: the public half of it
        public static string Key()
        {
            string home = Environment.GetEnvironmentVariable("ANDROID_USER_HOME") ?? "", dir = home != "" ? home : Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.UserProfile), ".android");
            string f = Tools.Fixed != null ? Path.Combine(Tools.Fixed, "adbkey") : Path.Combine(dir, "adbkey"), t = "";
            Answer a = Cli.Adb(20, "pubkey", f); foreach (string l in a.Text.Split('\n')) if (Regex.IsMatch(l, @"^[A-Za-z0-9+/]{600,900}={0,2}( |\r?$)")) t = l;
            if (t == "" && File.Exists(f + ".pub")) t = File.ReadAllText(f + ".pub");
            t = t.Trim().Split(' ')[0]; if (!Regex.IsMatch(t, @"^[A-Za-z0-9+/]{600,900}={0,2}$")) throw new Trouble("אי אפשר להחזיר את מה שנשמר", "כלי הצריבה לא יצר את המפתח שלו במחשב הזה. סוגרים את התוכנה, פותחים שוב ומנסים. שום דבר לא נמחק מהטלפון.");
            return t + " shop";
        }

        // waits for a phone that was just flashed. How far it is: 0 not seen, 1 it is there and starts, 2 it can take things
        public static int Awake(string serial)
        {
            string r = Sh(serial, 15, "getprop sys.boot_completed; getprop debug.f25.back; getprop ro.f25.update").Text.Replace("\n", " ").Trim();
            if (r.Contains("over")) return 3;                 // somebody at the phone went on without it
            return r.Contains("ready") ? 2 : r != "" ? 1 : 0;
        }

        // Puts back what has not gone back yet. A kind that fails does not stop the others; the last trouble is told at the end
        public static Trouble Put(string serial, Backup b, Step said)
        {
            Trouble bad = null; Bring(serial); Lists(serial, b.Parts);
            double sum = 1, at = 0; foreach (Part p in b.Parts) if (!p.Returned) sum += Cost(p, true);
            foreach (Part p in b.Parts)
            {
                if (p.Returned) continue;
                double from = at, mine = Cost(p, true); Part q = p;
                Func<double, bool> on = delegate(double x) { return said((from + mine * Math.Min(1, x)) / sum, "מחזיר: " + q.Title); };
                if (!on(0)) throw new OperationCanceledException();
                try
                {
                    if (p.Folders != null) PutFiles(serial, b, p, on); else if (p.Rows) PutRows(serial, b, p, on); else PutSettings(serial, b, p);
                    p.Returned = true; Write(b);
                }
                catch (Trouble t) { App.Log("not back: " + p.Id + ": " + t.Message); bad = t; if (Sh(serial, 15, "echo here").Text.Trim() != "here") throw; }
                at += mine;
            }
            // so that the pictures are seen at once, and not only after the next start
            Sh(serial, 60, "content call --uri content://media --method scan_volume --arg external_primary > /dev/null 2>&1");
            Clean(serial); return bad;
        }
        // nobody is let in any more; the phone goes on to the choice
        public static void Done(string serial) { Sh(serial, 15, "setprop debug.f25.back done"); }

        static void PutRows(string serial, Backup b, Part p, Func<double, bool> on)
        {
            string there = There + "/" + p.Id;
            Answer a = Cli.Adb(300, "-s", serial, "push", Path.Combine(b.Dir, p.Id + ".json"), there); if (!a.Ok) throw Cut("push", a);
            a = Ask(serial, 300, "put-rows " + p.Id, delegate(string s) { Match m = Regex.Match(s, @"at (\d+)"); if (m.Success) on(long.Parse(m.Groups[1].Value, CultureInfo.InvariantCulture) / (double)Math.Max(1, p.Count)); });
            App.Log("put " + p.Id + ": " + Quiet(a.Text));
            if (!Regex.IsMatch(a.Text, "^ok " + p.Count + "$", RegexOptions.Multiline)) throw new Trouble("לא הכול חזר: " + p.Title, "הם עדיין שמורים במחשב, ואפשר לנסות שוב.");
        }

        static void PutFiles(string serial, Backup b, Part p, Func<double, bool> on)
        {
            Process x = Start("-s " + serial + " exec-in \"sh " + There + "/back.sh put " + p.Id + "\"", true); DateTime last = DateTime.UtcNow; bool stopped = false, broken = false;
            Timer dog = new Timer(delegate { if ((DateTime.UtcNow - last).TotalSeconds > 60) try { x.Kill(); } catch (InvalidOperationException) { } catch (System.ComponentModel.Win32Exception) { } }, null, 5000, 5000);
            try
            {
                using (FileStream f = File.OpenRead(Path.Combine(b.Dir, p.Id + ".tar")))
                {
                    Stream s = x.StandardInput.BaseStream; byte[] d = new byte[1 << 18]; int n; long all = 0;
                    try
                    {
                        // .NET writes the mark of UTF-8 in front, where that is the language of the computer: a line of its own, which back.sh skips
                        s.Write(new byte[] { (byte)'f', (byte)'2', (byte)'5', 10 }, 0, 4);
                        while ((n = f.Read(d, 0, d.Length)) > 0) { s.Write(d, 0, n); last = DateTime.UtcNow; all += n; if (!on(0.97 * all / f.Length)) { stopped = true; break; } }
                        s.Flush(); s.Close();
                    }
                    catch (IOException e) { App.Log("the way to the phone broke: " + e.GetType().Name); broken = true; }
                }
                if (!stopped && !broken) { dog.Dispose(); x.WaitForExit(300000); }      // the last small files
            }
            finally { dog.Dispose(); End(x); }
            if (stopped) throw new OperationCanceledException();
            string rc = broken ? "" : Result(serial, 300); long count = 0, bytes = 0;
            // Android 11 goes on for a moment telling that a folder is not there, when somebody asked for it just before it came
            for (int i = 0; i < 12; i++) { Measure(serial, p, out count, out bytes); if (rc == "" || count >= p.Count && bytes >= p.Bytes) break; Thread.Sleep(Tools.Fixed != null ? 100 : 1000); }
            App.Log("put " + p.Id + ": " + rc + ", " + count + " files of " + p.Count + ", " + bytes + " bytes of " + p.Bytes);
            if (rc == "" || count < p.Count || bytes < p.Bytes) throw new Trouble("לא הכול חזר: " + p.Title, "חזרו " + Math.Min(count, p.Count) + " קבצים מתוך " + p.Count + ". הם עדיין שמורים במחשב, ואפשר לנסות שוב.");
        }

        static void PutSettings(string serial, Backup b, Part p)
        {
            Values v = Values.Load(Path.Combine(b.Dir, p.Id + ".txt")); string line = "";
            foreach (string k in settings) if (Regex.IsMatch(v[k], @"^-?[0-9.]{1,12}$")) line += "settings put " + k + " " + v[k] + "; ";
            if (v["secure ui_night_mode"] == "2") line += "cmd uimode night yes; "; else if (v["secure ui_night_mode"] == "1") line += "cmd uimode night no; ";
            Answer a = Sh(serial, 60, line + "echo put"); if (!a.Text.Contains("put")) throw Cut("settings", a);
        }
    }

    // Counts the files of a tar while it passes by, and sees whether its end came
    public sealed class TarCount
    {
        public long Files, Bytes; public bool Whole;
        readonly byte[] head = new byte[512]; int have; long skip;
        public void Take(byte[] b, int n)
        {
            for (int i = 0; i < n && !Whole; )
            {
                if (skip > 0) { int k = (int)Math.Min(skip, n - i); skip -= k; i += k; continue; }
                int c = Math.Min(512 - have, n - i); Array.Copy(b, i, head, have, c); have += c; i += c; if (have < 512) continue;
                have = 0; bool empty = true; foreach (byte x in head) if (x != 0) { empty = false; break; }
                if (empty) { Whole = true; return; }
                long size = 0;
                if ((head[124] & 0x80) != 0) for (int k = 125; k < 136; k++) size = size << 8 | head[k];
                else for (int k = 124; k < 136; k++) if (head[k] >= '0' && head[k] <= '7') size = size * 8 + head[k] - '0';
                if (head[156] == '0' || head[156] == 0) { Files++; Bytes += size; }
                if (head[156] != '5' && head[156] != '1' && head[156] != '2') skip = (size + 511) / 512 * 512;
            }
        }
    }
}
