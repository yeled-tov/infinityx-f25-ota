// The full version of the maker, for a phone that does not start any more, or whose first programs are damaged. It is written by the
// maker's own way: MediaTek's SP Flash Tool, which the seller already has, in its "Download Only". That one leaves alone the parts
// that belong to one phone only: its numbers, the tuning of its radio, and whether it is unlocked. The tool does what it does for the
// seller by hand; a phone that asks it for a permission of the maker is not flashed.
using System;
using System.Collections.Generic;
using System.Globalization;
using System.IO;
using System.IO.Compression;
using System.Text;
using System.Text.RegularExpressions;

namespace F25Flasher
{
    // the phones as their maker tells them apart: both F21 have the same chip, and a version of one makes the other useless
    public sealed class Model
    {
        public string Id, Title, Platform; public Kind Kind;
        public static readonly Model F25 = new Model { Id = "f25", Title = "Qin F25", Platform = "MT6768", Kind = Kind.F25 };
        public static readonly Model F21 = new Model { Id = "f21", Title = "Qin F21 Pro", Platform = "MT6761", Kind = Kind.F21 };
        public static readonly Model Red = new Model { Id = "f21-red", Title = "Qin F21 Pro, שקע אדום", Platform = "MT6761" };      // there is no version of ours for it
        public static readonly Model[] All = { F25, F21, Red };

        public static Model Of(string platform, string project, string super)
        {
            string p = project.ToUpperInvariant();
            if (platform == F25.Platform) return p.StartsWith("AGN_4313R") ? F25 : null;
            if (platform != F21.Platform) return null;
            return Kind.Newer(p, super) ? Red : p == Kind.CommonBoard && super == "100000000" ? F21 : null;
        }
        public static Model Of(Phone p) { return p == null || p.Is == null ? null : p.Newer ? Red : p.Is == Kind.F25 ? F25 : F21; }
        public static Model Named(string id) { foreach (Model m in All) if (m.Id == id) return m; return null; }
    }

    public sealed class Rom
    {
        public string Scatter, Title; public Model Model; public long Size;
        public string Dir { get { return Path.GetDirectoryName(Scatter); } }
    }

    public static class Factory
    {
        // ---------- a folder with a version of the maker ----------
        // what belongs to one phone. A folder that has these is a copy of a phone, and would give its numbers to another one
        static readonly string[] personal = { "nvram", "nvdata", "nvcfg", "proinfo", "protect1", "protect2", "persist", "seccfg", "frp", "metadata", "otp", "flashinfo" };
        static readonly Trouble copy = new Trouble("זה גיבוי של טלפון אחד, ולא גרסת יצרן", "בתיקייה הזאת נמצאים גם המספרים האישיים והכיול של הטלפון שממנו היא הועתקה. בטלפון אחר היא הייתה מחליפה את המספרים שלו ופוגעת בקליטה, ולכן התוכנה לא צורבת אותה. צריך את התיקייה שהגיעה מהיצרן.");

        static List<string> Scatters(string dir, int deep)
        {
            List<string> r = new List<string>();
            try
            {
                r.AddRange(Directory.GetFiles(dir, "*scatter*.txt"));
                if (r.Count == 0 && deep > 0) foreach (string d in Directory.GetDirectories(dir)) r.AddRange(Scatters(d, deep - 1));
            }
            catch (UnauthorizedAccessException) { } catch (IOException) { }
            return r;
        }

        public static Rom Read(string dir)
        {
            List<string> all = Scatters(dir, 2);
            if (all.Count > 1) throw new Trouble("יש כאן יותר מגרסה אחת", "בוחרים את התיקייה של הגרסה עצמה, זו שיש בה קובץ ששמו מסתיים ב־scatter.txt.");
            if (all.Count == 0)
            {
                foreach (string x in personal) if (Directory.Exists(dir) && Directory.GetFiles(dir, x + ".*").Length > 0) throw copy;
                throw new Trouble("זו לא תיקייה של גרסת יצרן", "בתיקייה הנכונה יש קובץ ששמו מסתיים ב־scatter.txt, זה שטוענים ב־SP Flash Tool, ולידו הקבצים של הגרסה.");
            }
            string file = all[0], text = File.ReadAllText(file, Encoding.UTF8), here = Path.GetDirectoryName(file);
            Func<string, string> head = delegate(string k) { Match m = Regex.Match(text, @"^\s+(?:- )?" + k + @"\s*:\s*(\S+)", RegexOptions.Multiline); return m.Success ? m.Groups[1].Value : ""; };
            string super = ""; long size = 0; int many = 0; List<string> missing = new List<string>();
            foreach (string part in Regex.Split(text, @"^(?=- partition_index)", RegexOptions.Multiline))
            {
                Func<string, string> g = delegate(string k) { Match m = Regex.Match(part, @"^\s*" + k + @"\s*:[ \t]*(.*?)\s*$", RegexOptions.Multiline); return m.Success ? m.Groups[1].Value : ""; };
                string name = g("partition_name"), f = g("file_name"); if (name == "") continue;
                if (name == "super") super = g("partition_size").ToLowerInvariant().Replace("0x", "").TrimStart('0');
                if (g("is_download") != "true") continue;
                if (Array.IndexOf(personal, name) >= 0) throw copy;
                string at = Named(here, f); if (at == null) { missing.Add(f); continue; }
                long bytes = new FileInfo(at).Length; if (bytes == 0) { missing.Add(f); continue; }
                Whole(at); size += bytes; many++;
            }
            Model model = Model.Of(head("platform"), head("project"), super);
            App.Log("a version of the maker: " + head("platform") + " " + head("project") + " super=" + super + " files=" + many + " is " + (model == null ? "?" : model.Id));
            if (model == null) throw new Trouble("הגרסה הזאת היא של טלפון אחר", "היא מיועדת ל־" + head("platform") + " " + head("project") + ". התוכנה צורבת רק גרסאות של Qin F25 ושל Qin F21 Pro.");
            if (missing.Count > 0) throw new Trouble("חסרים קבצים בגרסה", "לא נמצאו: " + string.Join(", ", missing.ToArray()) + ". מעתיקים שוב את כל התיקייה, או מחלצים שוב את הקובץ שהגיע מהיצרן.");
            string title = Path.GetFileName(here); if (title.ToLowerInvariant() == "image" || title == "") title = Path.GetFileName(Path.GetDirectoryName(here));
            return new Rom { Scatter = file, Title = title, Model = model, Size = size };
        }

        // signed files have another name, which the maker's tool prefers too
        static string Named(string dir, string f)
        {
            if (f == "" || f == "NONE" || f.IndexOfAny(Path.GetInvalidFileNameChars()) >= 0) return null;
            string signed = Path.Combine(dir, Path.GetFileNameWithoutExtension(f) + "-verified" + Path.GetExtension(f)), plain = Path.Combine(dir, f);
            return File.Exists(signed) ? signed : File.Exists(plain) ? plain : null;
        }

        // a packed image says how many pieces it has: half a file is found before anything is written. And a file that OneDrive keeps
        // on the internet only is not here at all
        static void Whole(string file)
        {
            if (((int)File.GetAttributes(file) & 0x401000) != 0)
                throw new Trouble("הגרסה עוד לא ירדה מ־OneDrive", "הקבצים שלה נמצאים בינתיים רק באינטרנט. לוחצים על התיקייה בכפתור הימני, בוחרים „שמור תמיד במכשיר זה”, מחכים שזה ייגמר ומנסים שוב.");
            using (FileStream f = new FileStream(file, FileMode.Open, FileAccess.Read, FileShare.Read, 4096))
            {
                byte[] h = new byte[28]; if (f.Read(h, 0, 28) < 28 || BitConverter.ToUInt32(h, 0) != 0xED26FF3A) return;
                int top = BitConverter.ToUInt16(h, 8), each = BitConverter.ToUInt16(h, 10); uint chunks = BitConverter.ToUInt32(h, 20); f.Position = top;
                for (uint i = 0; i < chunks; i++)
                {
                    if (f.Read(h, 0, 12) < 12) { chunks = 0; break; }
                    uint whole = BitConverter.ToUInt32(h, 8); f.Position += (long)whole - 12; if (whole < each || f.Position > f.Length) { chunks = 0; break; }
                }
                if (chunks == 0) { App.Log(Path.GetFileName(file) + " ends in the middle"); throw new Trouble("הקובץ " + Path.GetFileName(file) + " לא שלם", "כנראה ההעתקה שלו נקטעה באמצע. מעתיקים שוב את כל התיקייה, או מחלצים שוב את הקובץ שהגיע מהיצרן."); }
            }
        }

        // ---------- the maker's tool ----------
        public static bool IsTool(string dir) { return dir != "" && File.Exists(Path.Combine(dir, "flash_tool.exe")) && File.Exists(Path.Combine(dir, "MTK_AllInOne_DA.bin")) && File.Exists(Path.Combine(dir, "console_mode.xsd")); }

        // the one that was used last, or one that lies near the version
        public static string Tool(Rom near)
        {
            string kept = Store.Settings["sptool"]; if (IsTool(kept)) return kept;
            if (near == null) return null;
            DirectoryInfo d = new DirectoryInfo(near.Dir);
            for (int up = 0; up < 4 && d != null && d.Parent != null; up++, d = d.Parent) { string f = Search(d.FullName, 3); if (f != null) { UseTool(f); return f; } }
            return null;
        }
        static string Search(string dir, int deep)
        {
            if (IsTool(dir)) return dir; if (deep == 0) return null;
            try { foreach (string d in Directory.GetDirectories(dir)) if (deep < 3 || Regex.IsMatch(Path.GetFileName(d), "flash|tool", RegexOptions.IgnoreCase)) { string f = Search(d, deep - 1); if (f != null) return f; } }
            catch (UnauthorizedAccessException) { } catch (IOException) { }
            return null;
        }
        public static void UseTool(string dir) { Store.Keep("sptool", dir); }
        public static string ChooseTool(string dir)
        {
            string f = IsTool(dir) ? dir : Search(dir, 2);
            if (f == null) throw new Trouble("זו לא התיקייה של SP Flash Tool", "בתיקייה הנכונה נמצאים הקבצים flash_tool.exe ו־MTK_AllInOne_DA.bin. צריך גרסה 5 של התוכנה.");
            UseTool(f); return f;
        }

        // ---------- the versions that are here ----------
        static string Home { get { return Path.Combine(Store.Files, "factory"); } }
        static string Mine(Model m) { return Path.Combine(Home, m.Id); }
        public static bool Downloaded(Model m) { return Directory.Exists(Mine(m)); }
        public static bool Brought(Rom r) { return r.Dir.StartsWith(Mine(r.Model) + Path.DirectorySeparatorChar, StringComparison.OrdinalIgnoreCase); }


        // the one that was chosen last for this phone or was downloaded, or null
        public static Rom Here(Model m)
        {
            foreach (string d in new string[] { Store.Settings["rom-" + m.Id], Mine(m) })
                if (d != "" && Directory.Exists(d)) try { Rom r = Read(d); if (r.Model == m) return r; } catch (Trouble t) { App.Log(d + ": " + t.Title); } catch (IOException e) { App.Log(d + ": " + e.Message); }
            return null;
        }
        public static Rom Choose(string dir, Model m)
        {
            Rom r = Read(dir);
            if (r.Model != m) throw new Trouble("הגרסה הזאת היא של " + r.Model.Title, "נבחר כאן " + m.Title + ". גרסה של דגם אחר עלולה להשבית את הטלפון, ולכן מחליפים את הדגם במסך הקודם או בוחרים תיקייה אחרת.");
            Store.Keep("rom-" + m.Id, dir); return r;
        }
        public static void Drop(Model m) { App.Remove(Mine(m)); }                      // only what this program brought

        // one that the seller put on the internet: a file f25-factory.txt beside the updates says where it is. null: there is none
        public static Values Published(Model m)
        {
            foreach (string s in App.Sources)
            {
                string t; try { t = Net.Text(s + m.Id + "-factory.txt"); } catch (Trouble) { return null; }
                if (t == null) continue;
                Values v = Values.Parse(t); if (v["sha256"].Length == 64 && v.Number("size") > 0 && (v["url"].StartsWith("https://") || Net.Local(v["url"]))) return v;
                App.Log(s + ": the file about the version of the maker is wrong");
            }
            return null;
        }
        public static Rom Fetch(Model m, Values v, Store.Step p)
        {
            long size = v.Number("size"), full = Math.Max(size, v.Number("full")); Store.Room(size + full + (200L << 20), File.Exists(Path.Combine(Home, m.Id + ".zip")) ? size : 0);        // (it may choose another drive)
            string zip = Path.Combine(Home, m.Id + ".zip"), part = Mine(m) + ".new";
            Net.Get(v["url"], zip, size, v["sha256"].ToLowerInvariant(), Store.Loading("מוריד את גרסת היצרן", 0, 0.8, p));
            App.Remove(part); Directory.CreateDirectory(part); long done = 0; string root = Path.GetFullPath(part) + Path.DirectorySeparatorChar;
            try
            {
                using (ZipArchive z = ZipFile.OpenRead(zip))
                {
                    long all = 1; foreach (ZipArchiveEntry e in z.Entries) all += e.Length;
                    byte[] b = new byte[1 << 20];
                    foreach (ZipArchiveEntry e in z.Entries)
                    {
                        string to = Path.GetFullPath(Path.Combine(part, e.FullName)); if (!to.StartsWith(root, StringComparison.OrdinalIgnoreCase)) throw new InvalidDataException("a name that leads out: " + e.FullName);
                        if (e.FullName.EndsWith("/")) { Directory.CreateDirectory(to); continue; }
                        Directory.CreateDirectory(Path.GetDirectoryName(to));
                        using (Stream i = e.Open()) using (FileStream o = File.Create(to))
                        { int n; while ((n = i.Read(b, 0, b.Length)) > 0) { o.Write(b, 0, n); done += n; if (!p("פותח את הקבצים", 0.8 + 0.2 * done / all, "עוד מעט מוכן.")) throw new OperationCanceledException(); } }
                    }
                }
                Rom r = Read(part); if (r.Model != m) throw new Trouble("הגרסה שירדה היא של " + r.Model.Title, "הקובץ שפורסם לא מתאים לטלפון שנבחר. בוחרים תיקייה מהמחשב.");
            }
            catch (InvalidDataException e) { App.Log("unzip: " + e.Message); App.Remove(part); App.Remove(zip); throw new Trouble("הקובץ לא תקין", "הקובץ שירד פגום ולכן נמחק. מורידים אותו מחדש.", e); }
            catch (IOException e) { App.Remove(part); if (Net.Full(e)) throw new Trouble("אין מקום פנוי בכונן", "מפנים מקום במחשב ומנסים שוב.", e); throw; }
            catch { App.Remove(part); throw; }
            App.Remove(Mine(m)); Directory.Move(part, Mine(m)); App.Remove(zip); Store.Keep("rom-" + m.Id, Mine(m));
            return Read(Mine(m));
        }

        // ---------- writing it ----------
        public const int Wait = 0, Meet = 1, Write = 2, End = 3;
        public static readonly string[] Steps = { "מחכה לטלפון כבוי", "מתחבר לתוכנת הצריבה של היצרן", "צורב את גרסת היצרן", "מפעיל את הטלפון" };

        // touched: something was already written. Say: step, how much of it, a word about it
        public static void Burn(Rom r, string tool, Func<bool> stop, Action<int, double, string> say, Action touched)
        {
            App.Log("the version of the maker: " + r.Model.Id + " " + r.Title);
            while (true)
            {
                if (stop()) throw new OperationCanceledException();
                int step = Wait; string rest = ""; bool wrote = false; say(Wait, 0, "");
                Answer a = Cli.Tool(Path.Combine(tool, "flash_tool.exe"), 300, delegate(string x)
                {
                    rest += x;
                    if (step == Wait && Regex.IsMatch(rest, "USB port detected|BROM connected")) { step = Meet; say(Meet, 0, ""); }
                    foreach (Match m in Regex.Matches(rest, @"(\d+)% of (DA|bootloader|image data|flash) has been (?:sent|formatted)"))
                    {
                        double part = int.Parse(m.Groups[1].Value, CultureInfo.InvariantCulture) / 100.0;
                        if (m.Groups[2].Value == "DA") { step = Meet; say(Meet, part, ""); continue; }
                        if (!wrote) { wrote = true; touched(); }
                        step = Write; if (m.Groups[2].Value == "image data") say(Write, part, "");
                    }
                    if (rest.Contains("All command exec done!")) { step = End; say(End, 0.5, ""); }
                    int cut = Math.Max(rest.LastIndexOf('\n'), rest.LastIndexOf('\r')); if (cut >= 0) rest = rest.Substring(cut + 1);
                }, stop, "-r", "-b", "-c", "download", "-d", Path.Combine(tool, "MTK_AllInOne_DA.bin"), "-s", r.Scatter);
                if (stop()) throw new OperationCanceledException();
                App.Log("flash_tool -> " + (a.TimedOut ? "no answer" : a.Code.ToString()) + "\r\n    " + Short(a.Text));
                if (a.Text.Contains("All command exec done!") && !Regex.IsMatch(a.Text, @"ERROR ?: ?\S")) { say(End, 1, ""); return; }
                if (step == Wait && a.Text.Contains("Failed to find USB port")) continue;      // nobody came in two minutes: it waits again
                throw Explain(a, wrote);
            }
        }
        // (the percents are most of what it says, and the names of the parts none of what is needed)
        static string Short(string t)
        {
            StringBuilder s = new StringBuilder(); string was = "";
            foreach (string l in t.Split('\n', '\r')) { string x = Regex.Replace(l.Trim(), @"\\\\\?\\usb#(vid_\w+&pid_\w+)#\S*", "$1"); if (x == "" || Regex.IsMatch(x, @"^\d+% |^PMT (for|no) ") || x == was) continue; was = x; s.Append(x).Append("\r\n    "); if (s.Length > 6000) break; }
            return s.ToString().TrimEnd();
        }

        static Trouble Explain(Answer a, bool wrote)
        {
            // (its hints speak of many things that did not happen: only the names of the errors count)
            string t = "", after = wrote ? " הטלפון לא יעלה עד שהצריבה תסתיים, ואפשר להתחיל אותה שוב מיד." : " שום דבר לא נכתב לטלפון.";
            foreach (Match m in Regex.Matches(a.Text, @"\b(?:S|STATUS)_[A-Z0-9_]+|PMT changed|COM_PORT_OPEN_FAIL|file not found|LoadRomFile failed")) t += m.Value + " ";
            if (Regex.IsMatch(t, "PMT changed|INVALID_PMT|CHIP_TYPE_NOT_MATCH|CHIP_ID_MISMATCH|STORAGE_NOT_MATCH|STORAGE_MISMATCH|DRAM_SETTING_FAIL|SETUP_DRAM|ENABLE_DRAM|PMT_ERR"))
                return new Trouble("הגרסה לא מתאימה לטלפון הזה", "החלוקה או החלקים שבפנים אחרים ממה שהגרסה מצפה לו, כנראה זה דגם אחר." + (wrote ? after : " שום דבר לא נכתב לטלפון.") + " בודקים את הדגם ובוחרים את הגרסה שלו.");
            if (Regex.IsMatch(t, "AUTH|SLA|DAA|DL_FORBIDDEN|SECURE_USB_DL|_FORBIDDEN"))
                return new Trouble("היצרן נעל את הטלפון הזה לצריבה כזאת", "הטלפון דורש אישור שיש רק ליצרן, והתוכנה לא עוקפת אותו." + after + " פונים לספק של הטלפון.");
            if (Regex.IsMatch(t, "HASH_VFY|IMG_VFY|SIG_|CERT|ANTI_ROLLBACK|VER_NOT_SYNC"))
                return new Trouble("הטלפון לא קיבל את הקבצים", "הקבצים בתיקייה לא חתומים בידי היצרן עבור הטלפון הזה, או שהם ישנים ממה שיש בו." + after + " צריך את הגרסה המקורית של היצרן לדגם הזה.");
            if (Regex.IsMatch(t, "file not found|FILEPATH|LoadRomFile|_FILE_"))
                return new Trouble("אי אפשר לקרוא את הקבצים של הגרסה", "ייתכן שתוכנה אחרת חוסמת אותם, או שהתיקייה הועברה." + after + " בוחרים את התיקייה שוב.");
            if (t.Contains("COM_PORT_OPEN_FAIL"))
                return new Trouble("תוכנה אחרת תופסת את החיבור לטלפון", "סוגרים את SP Flash Tool ותוכנות צריבה אחרות, מכבים את הטלפון ומנסים שוב." + after);
            return new Trouble("הצריבה של גרסת היצרן נקטעה", "מנתקים את הכבל, מכבים את הטלפון (או מוציאים ומחזירים את הסוללה), ומנסים שוב עם כבל אחר או עם יציאת USB שמאחורי המחשב. סוללה ריקה עוצרת גם היא: מטעינים חצי שעה." + after);
        }
    }
}
