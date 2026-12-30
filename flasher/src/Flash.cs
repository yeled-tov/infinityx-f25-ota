// The work itself, in the order that keeps a phone safe: first who it is, then the unlocking its maker offers, then erasing,
// and the system last. Until the erasing nothing on the phone changes; after it, a phone that was cut off can always start again.
using System;
using System.Collections.Generic;
using System.Globalization;
using System.IO;
using System.IO.Compression;
using System.Reflection;
using System.Text.RegularExpressions;
using System.Threading;

namespace F25Flasher
{
    public enum Need { Nothing, VolumeUp, Keys }

    public sealed class Flasher
    {
        public static readonly string[] Steps = { "שומר במחשב את מה שסומן", "מעביר את הטלפון למצב צריבה", "מוודא שזה הטלפון הנכון", "פותח את נעילת היצרן", "מוחק את מה שהיה בטלפון", "מכין את הטלפון למערכת החדשה", "צורב את המערכת", "מפעיל את הטלפון", "מחכה שהטלפון יעלה", "מחזיר לטלפון את מה שנשמר" };
        public const int Keep = 0, Reboot = 1, Identify = 2, Unlock = 3, Erase = 4, Prepare = 5, System = 6, Start = 7, Wake = 8, Return = 9;
        // how long each takes, more or less, in seconds
        public readonly double[] Weight = { 0, 15, 5, 20, 20, 30, 330, 5, 0, 0 };

        readonly List<Part> keep;                                    // what has to be kept from this phone; null: nothing
        public Backup Kept;                                          // what goes back to it: from this time, or from one that was cut off
        public bool Later;                                           // somebody does not wait for the phone to take it back
        public Trouble NotBack;                                      // the phone is flashed, and this went wrong afterwards

        readonly SystemVersion version; readonly bool erase; readonly Kind kind = Kind.Now; Phone phone;
        readonly bool only;                                          // open its lock, and nothing else
        public bool WasOpen;                                         // it was open already
        Func<bool> stop;
        public Action<int, double, string> Say = delegate { };       // step, how much of it (0 to 1), a word about it
        public Action<Need> Wants = delegate { };                    // the person has to press something on the phone
        public bool Touched;                                         // something on the phone was already changed
        public List<PackApp> Left = new List<PackApp>();             // those that this phone has no room for
        public bool? Packed;                                         // the apps for a blocked phone are in it; null: there are none

        public Flasher(Phone p, SystemVersion v, bool erase, Func<bool> stop, List<Part> keep = null, Backup kept = null)
        {
            phone = p; version = v; this.erase = erase; this.stop = stop; this.keep = erase && keep != null && keep.Count > 0 ? keep : null; Kept = erase ? kept : null;
            if (this.keep != null) { Kept = null; Weight[Keep] = Back.Seconds(this.keep, false); }
            if (this.keep != null || Kept != null) { Weight[Wake] = kind == Kind.F21 ? 420 : 240; Weight[Return] = Back.Seconds(this.keep ?? Kept.Parts, true); }
        }

        // the lock of the maker, by itself: the phone keeps the system that it has
        public Flasher(Phone p, Func<bool> stop) : this(p, null, true, stop) { only = true; }

        public bool Skipped(int step)
        {
            if (only) return step != Reboot && step != Identify && step != Unlock && step != Start;
            if (step == Keep) return keep == null;
            if (step == Wake || step == Return) return keep == null && Kept == null;
            return !erase && (step == Unlock || step == Erase);
        }

        void Rest() { if (stop != null && stop()) throw new OperationCanceledException(); }

        Answer Do(int seconds, params string[] a) { return Do(seconds, null, a); }
        Answer Do(int seconds, Action<string> heard, params string[] a)
        {
            string[] all = new string[a.Length + 2]; all[0] = "-s"; all[1] = phone.Serial; a.CopyTo(all, 2);
            bool gone = false;
            Answer r = Cli.Tool(Tools.Fastboot, seconds, delegate(string x) { if (x.Contains("< waiting for")) gone = true; if (heard != null) heard(x); }, delegate { return gone; }, all);
            App.Log("fastboot " + string.Join(" ", a) + " -> " + (r.TimedOut ? gone ? "the phone is gone" : "no answer" : r.Code.ToString()) + "\r\n    " + r.Text.Trim().Replace("\n", "\r\n    "));
            if (gone) r.Text += "\nstatus read failed (the phone is gone)";
            return r;
        }

        void Must(Answer a, string title)
        {
            if (a.Ok && !Regex.IsMatch(a.Text, @"^FAILED|\bFAILED \(", RegexOptions.Multiline)) return;
            throw Explain(a, title);
        }

        public static Trouble Explain(Answer a, string title)
        {
            string t = a.Text.ToLowerInvariant();
            if (t.Contains("status read failed") || t.Contains("write to device failed") || t.Contains("no link") || t.Contains("usb_") || t.Contains("no such device") || t.Contains("data transfer failure") || t.Contains("command write failed") || t.Contains("remote: '' (") || a.TimedOut)
                return new Trouble("החיבור לטלפון נקטע", "מחברים את הכבל היטב, עדיף ליציאת USB שמאחורי המחשב ולא דרך מפצל, או מחליפים כבל. אחר כך לוחצים „ניסיון נוסף”.");
            if (t.Contains("cannot load") || t.Contains("failed to read") || t.Contains("failed to identify"))
                return new Trouble("אי אפשר לקרוא את הקובץ של המערכת", "ייתכן שתוכנה אחרת במחשב חוסמת אותו. סוגרים את התוכנה, פותחים שוב ומנסים.");
            if (t.Contains("not enough space") || t.Contains("no space") || t.Contains("insufficient"))
                return new Trouble("אין בטלפון מקום למערכת", "לוחצים „ניסיון נוסף” ובוחרים בצריבה עם מחיקה.");
            if (t.Contains("not allowed in lock") || t.Contains("locked state") || t.Contains("is locked"))
                return new Trouble("הטלפון עדיין נעול", "מתחילים מההתחלה עם מחיקה, ומאשרים בטלפון את הפתיחה בכפתור הגברת העוצמה.");
            return new Trouble(title, "לוחצים „ניסיון נוסף”. אם זה חוזר, שומרים את הדוח ושולחים אותו לתמיכה.");
        }

        // waits until the phone is in this mode. keys: say after a while how to bring it there by hand
        void Await(Mode want, int seconds, int step, string text, bool keys)
        {
            bool over = false;
            try { Await(want, seconds, step, text, keys, delegate { return !over; }); } finally { over = true; }
        }

        void Await(Mode want, int seconds, int step, string text, bool keys, Func<bool> waiting)
        {
            DateTime from = DateTime.UtcNow; bool told = false; string serial = phone.Serial;
            while (true)
            {
                Rest();
                double t = (DateTime.UtcNow - from).TotalSeconds;
                Say(step, Math.Min(0.95, t / (seconds * 0.6)), text);
                Phone n = Look.Now();
                if (n.Mode == Mode.Fastboot || n.Mode == Mode.Fastbootd)
                {
                    Look.Details(n);
                    if (n.Mode == want) { if (n.Serial != serial) App.Log("another serial number: a different phone, or it calls itself something else here"); phone = n; if (told) Wants(Need.Nothing); return; }
                }
                if (n.Mode == Mode.NoDriver) throw new Trouble("לווינדוס חסר מנהל ההתקן", "לוחצים „ניסיון נוסף”: התוכנה תתקין אותו ותמשיך מאותו מקום.");
                if (n.Mode == Mode.Many) throw new Trouble("מחובר יותר מטלפון אחד", "משאירים מחובר רק את הטלפון שצורבים.");
                if (keys && !told && t > 25) { told = true; Wants(Need.Keys); FirstSeconds.Listen(waiting); }
                if (t > (told ? seconds + 180 : seconds))
                    throw new Trouble("הטלפון לא נכנס למצב צריבה", "מנתקים ומחברים את הכבל, או מחליפים כבל או יציאת USB. " + (kind == Kind.F21 ? "אחר כך לוחצים „ניסיון נוסף”, בוחרים „טלפון שכבר נצרב, או שלא נדלק” ועושים מה שכתוב שם." : "אפשר גם להכניס אותו ביד: מכבים, מחזיקים הגברת עוצמה יחד עם כפתור ההפעלה, ובתפריט בוחרים Fastboot Mode."));
                Thread.Sleep(Tools.Fixed != null ? 50 : 1000);
            }
        }

        public void Work()
        {
            App.Log(only ? "unlocking " + kind.Id : "flashing " + kind.Id + " " + version.Title + ", erase=" + erase);
            // the apps for a blocked phone, before anything happens to it
            string pack = Path.Combine(App.Folder, "work", "apps.tar"); long packed = 0;
            if (!only && Pack.All().Count > 0)
                try { packed = Pack.Write(pack); App.Log("apps: " + packed); }
                catch (IOException e) { if (Net.Full(e)) throw new Trouble("אין מקום פנוי בכונן", "מפנים מקום במחשב ומנסים שוב.", e); throw; }
            string key = keep != null || Kept != null ? Back.Key() : "";
            if (keep != null) Kept = Back.Save(phone.Serial, kind.Id, keep, delegate(double x, string text) { Rest(); Say(Keep, x, text); return true; });
            // 1. the bootloader
            Say(Reboot, 0, "");
            if (phone.Mode == Mode.Android || phone.Mode == Mode.Recovery) { Answer a = Cli.Adb(20, "-s", phone.Serial, "reboot", "bootloader"); App.Log("adb reboot bootloader -> " + a.Code + " " + a.Text.Trim()); }
            else if (phone.Mode == Mode.Fastbootd) Do(30, "reboot", "bootloader");
            Await(Mode.Fastboot, 90, Reboot, "הטלפון מופעל מחדש. על המסך שלו תופיע המילה FASTBOOT.", true);

            // 2. is it the right phone?
            Say(Identify, 0, "");
            if (phone.Newer && phone.Unlocked != true) { Do(20, "reboot"); throw new Trouble(F25Flasher.Phone.NewerTitle, F25Flasher.Phone.NewerText + " שום דבר לא נכתב אליו, והוא מופעל מחדש כרגיל."); }
            if (phone.Is != kind)
            {
                App.Log("not an " + kind.Id + ": \"" + phone.Product + "\"");
                Do(20, "reboot");
                throw new Trouble("הטלפון הזה הוא לא " + kind.Id, "הטלפון " + (phone.Is != null ? "הוא " + phone.Is.Name : "מזדהה בשם „" + (phone.Product == "" ? "לא ידוע" : phone.Product) + "”")
                    + ". שום דבר לא נכתב אליו והוא מופעל מחדש כרגיל. " + (phone.Is != null ? "לוחצים „להתחלה” ובוחרים שם " + phone.Is.Id + "." : "במסך הראשון נבחר " + kind.Name + "."));
            }
            if (phone.BatteryGood == false) { Do(20, "reboot"); throw new Trouble("הסוללה חלשה מדי", "שום דבר לא נכתב לטלפון. טוענים אותו לפחות לחצי ומנסים שוב."); }

            // 3. what the maker offers in the developer options
            if (phone.Unlocked != true)
            {
                if (!erase) { Do(20, "reboot"); throw new Trouble("הטלפון נעול", "עדכון בלי מחיקה אפשרי רק בטלפון שכבר נצרב. בטלפון חדש בוחרים בצריבה עם מחיקה."); }
                Say(Unlock, 0, "");
                Trouble closed = new Trouble("צריך להרשות את הפתיחה בטלפון", "הטלפון מופעל מחדש. בהגדרות ← מערכת ← אפשרויות למפתחים מדליקים „ביטול נעילה של OEM” (OEM unlocking), ואז לוחצים „ניסיון נוסף”. שום דבר לא נמחק.");
                if (Regex.IsMatch(Do(20, "flashing", "get_unlock_ability").Text, @"ability\s*[=:]\s*0\b")) { Do(20, "reboot"); throw closed; }
                Touched = true;
                Wants(Need.VolumeUp);
                Answer a = Do(150, "flashing", "unlock");
                Wants(Need.Nothing);
                if (a.Text.ToLowerInvariant().Contains("not allowed")) { Touched = false; Do(20, "reboot"); throw closed; }
                Say(Unlock, 0.7, "");
                Await(Mode.Fastboot, 60, Unlock, "הטלפון פותח את הנעילה", true);
                if (phone.Unlocked != true) { Touched = false; throw new Trouble("הפתיחה לא אושרה בטלפון", "כשמופיעה בטלפון השאלה Unlock bootloader לוחצים על " + (kind == Kind.F21 ? "המקש למעלה (▲). בטלפון כתוב Volume UP, וב־F21 זה המקש הזה" : "כפתור הגברת העוצמה (Volume Up)") + ". לוחצים „ניסיון נוסף” והשאלה תופיע שוב."); }
            }
            else WasOpen = true;
            if (only) { Say(Start, 0.2, ""); Must(Do(30, "reboot"), "ההפעלה מחדש נכשלה"); App.Log("done"); Say(Start, 1, ""); return; }
            string slot = phone.Slot == "b" ? "b" : "a";
            if (phone.Newer)
            {
                long room = Fits(slot);
                if (packed > 0)
                {
                    List<PackApp> all = Pack.Fit(Pack.All(), room, Left); packed = all.Count > 0 ? Pack.Write(pack, all) : 0;
                    App.Log("apps: " + packed + " in " + room + ", without " + Left.Count); if (packed == 0) Packed = false;
                }
            }

            if (erase)
            {
                // 4. the checks of the maker's system, and everything that was on the phone
                Touched = true;
                Say(Erase, 0, "");
                string work = Path.Combine(App.Folder, "work"); Directory.CreateDirectory(work);
                string vbmeta = Piece("vbmeta.gz", Path.Combine(work, "vbmeta.img")), fresh = Piece("fresh.gz", Path.Combine(work, "fresh.img"));
                if (Kept != null) Back.Word(fresh, key);
                Must(Do(60, "--disable-verity", "--disable-verification", "flash", "vbmeta", vbmeta), "ההכנה של הטלפון נכשלה");
                Say(Erase, 0.2, "");
                Must(Do(180, "erase", "userdata"), "המחיקה נכשלה");
                Say(Erase, 0.7, "");
                // the keys of what was erased; and in their place a word to the new system: this phone starts afresh
                if (!Good(Do(60, "erase", "md_udc"))) App.Log("the keys stay");
                // (it has to be written: with this partition empty the phone starts once, keeps the key of its storage in memory only,
                // and at the next start stands in its recovery)
                Answer word = Do(60, "flash", "md_udc", fresh);
                for (int again = 0; again < 2 && !Good(word); again++) { App.Log("no word to the new system, once more"); word = Do(60, "flash", "md_udc", fresh); }
                Must(word, "ההכנה של הטלפון נכשלה");
            }

            // 5. the part of the phone that can change the sizes of its partitions
            Touched = true;
            Say(Prepare, 0, "");
            // (this command waits by itself for the phone to come back; we wait too, and say something meanwhile)
            Answer over = Do(30, "reboot", "fastboot");
            if (!over.Text.Contains("(the phone is gone)")) Must(over, "המעבר למצב fastbootd נכשל");
            Await(Mode.Fastbootd, 150, Prepare, "הטלפון מופעל מחדש. על המסך שלו יופיע fastbootd.", false);
            string snap = Look.Var(phone, "snapshot-update-status");
            if (snap != "" && snap != "none") Do(60, "snapshot-update", "cancel");
            foreach (string x in new string[] { "product", "system_ext" }) if (Look.Var(phone, "is-logical:" + x + "_" + slot) == "yes") Do(60, "delete-logical-partition", x + "_" + slot);
            // the F21 has room for one system only: what is left of another goes too
            if (kind == Kind.F21) foreach (string x in new string[] { "product", "system_ext", "system" })
                    { string n = x + (slot == "a" ? "_b" : "_a"); if (Look.Var(phone, "is-logical:" + n) == "yes") Do(60, "delete-logical-partition", n); }

            // the apps of the time before make room. (With none on this computer, those that a phone has stay in it, unless it is erased)
            bool had = (packed > 0 || erase) && Look.Var(phone, "is-logical:" + Pack.Partition) == "yes";
            if (had) Do(60, "delete-logical-partition", Pack.Partition);

            // 6. the system
            Say(System, 0, "הטלפון חייב להישאר מחובר");
            int part = 0, parts = 1; bool writing = false; string heard = "";
            DateTime from = DateTime.UtcNow;
            Must(Do(240, delegate(string x)
            {
                heard += x;
                foreach (Match m in Regex.Matches(heard, @"(Sending|Writing)(?: sparse)? '[^']*'(?: (\d+)/(\d+))?"))
                {
                    if (m.Groups[1].Value == "Writing") writing = true;
                    else { writing = false; if (m.Groups[3].Success) { part = int.Parse(m.Groups[2].Value, CultureInfo.InvariantCulture); parts = int.Parse(m.Groups[3].Value, CultureInfo.InvariantCulture); } else { part = 1; parts = 1; } }
                }
                int cut = heard.LastIndexOf('\n'); if (cut >= 0) heard = heard.Substring(cut + 1);
                if (part == 0) return;
                double done = Math.Min(0.99, (part - 1 + (writing ? 0.6 : 0.1)) / parts), t = (DateTime.UtcNow - from).TotalSeconds;
                Say(System, done, part > 2 ? "נשאר " + App.Time(t / done * (1 - done)) : "הטלפון חייב להישאר מחובר");
            }, "flash", "system", version.Image), "הצריבה נכשלה");
            Say(System, 0.99, "");
            if (packed > 0) Packed = Apps(pack, packed);
            // room for the updates that come after this one
            foreach (long size in kind.Room)
                if (size <= version.ImageSize || Good(Do(60, "resize-logical-partition", "system_" + slot, size.ToString(CultureInfo.InvariantCulture)))) break;

            // 7.
            Say(Start, 0.2, "");
            Must(Do(30, "reboot"), "ההפעלה מחדש נכשלה");
            App.Log("done");
            Say(Start, 1, "");
            if (Kept != null) GiveBack();
        }

        // The phone is ready without this too: nothing that goes wrong here is a trouble of the flashing. What did not go back is still
        // on this computer, and this can be called again
        public void GiveBack(Func<bool> stopped) { stop = stopped; Later = false; GiveBack(); }      // from another page than that of the flashing
        void Wait() { if (Later) throw new Trouble("מה שנשמר עוד לא חזר לטלפון", "הוא נשאר במחשב הזה. כל עוד לא נבחרה גרסה בטלפון, אפשר לחבר אותו וללחוץ „להחזיר עכשיו”."); }
        public void GiveBack()
        {
            NotBack = null; DateTime from = DateTime.UtcNow; string serial = "";
            try
            {
                while (true)
                {
                    Rest(); double t = (DateTime.UtcNow - from).TotalSeconds;
                    Wait();
                    Say(Wake, Math.Min(0.95, t / Math.Max(60, Weight[Wake] * 1.3)), "ההפעלה הראשונה לוקחת כמה דקות. הכבל נשאר מחובר.");
                    Phone n = Look.Now(); int up = n.Mode == Mode.Android ? Back.Awake(n.Serial) : 0;
                    if (up == 2) { serial = n.Serial; break; }
                    if (up == 3) throw new Trouble("בטלפון בחרו להמשיך בלי לחכות", "מה שנשמר נשאר במחשב הזה. אפשר להחזיר אותו מהמסך הראשון של התוכנה, כשניפוי באגים דולק בטלפון.");
                    if (t > 1500) throw new Trouble("הטלפון לא התחבר בחזרה", "מה שנשמר נשאר במחשב הזה. מנתקים ומחברים את הכבל, מחכים שהטלפון יעלה, ולוחצים „להחזיר עכשיו”.");
                    Thread.Sleep(Tools.Fixed != null ? 50 : 2000);
                }
                Say(Return, 0, "");
                Trouble bad = Back.Put(serial, Kept, delegate(double part, string text) { Rest(); Wait(); Say(Return, part, text); return true; });
                if (bad != null) throw bad;
                Back.Done(serial); Back.Forget(Kept); Say(Return, 1, "");
            }
            catch (Trouble t) { App.Log("not back: " + t.Message); NotBack = t; }
            catch (IOException e) { App.Log("not back: " + e); NotBack = new Trouble("מה שנשמר עוד לא חזר לטלפון", "הוא נשאר במחשב הזה. לוחצים „להחזיר עכשיו” ומנסים שוב.", e); }
        }
        // the phone goes on without what was kept
        public void GiveUp() { Phone n = Look.Now(); if (n.Mode == Mode.Android) Back.Done(n.Serial); }

        // a partition of its own, where f25ed.sh looks for them. A phone without room for them works as before
        bool Apps(string file, long size)
        {
            Say(System, 0.99, "מוסיף את האפליקציות לטלפון כשר");
            if (!Good(Do(60, "create-logical-partition", Pack.Partition, size.ToString(CultureInfo.InvariantCulture)))) { App.Log("no room for the apps"); return false; }
            Answer a = Do(240, "flash", Pack.Partition, file);
            if (Good(a)) return true;
            Trouble t = Explain(a, "");
            if (t.Title != "" && t.Title != "אין בטלפון מקום למערכת") throw t;       // the cable
            Do(60, "delete-logical-partition", Pack.Partition); return false;
        }

        // The F21 with the red strip has half a gigabyte less, and some of the maker's versions for it leave no room for the system.
        // It is asked before anything is erased; only the part that can change the sizes of partitions knows it
        long Fits(string slot)
        {
            Answer over = Do(30, "reboot", "fastboot");
            if (!over.Text.Contains("(the phone is gone)")) Must(over, "המעבר למצב fastbootd נכשל");
            Await(Mode.Fastbootd, 150, Identify, "בודק שיש בטלפון מקום. על המסך שלו יופיע fastbootd.", false);
            long vendor = Size("vendor_" + slot); bool room = Enough(vendor, version.ImageSize);
            App.Log("room: the maker's part " + vendor + ", the system " + version.ImageSize + ", all " + F25Flasher.Phone.NewerRoom + " -> " + room);
            if (room) Do(30, "reboot", "bootloader"); else Do(30, "reboot");
            if (!room) throw new Trouble(F25Flasher.Phone.NewerFull, F25Flasher.Phone.NewerFullText + " שום דבר לא נמחק.");
            Await(Mode.Fastboot, 90, Identify, "הטלפון מופעל מחדש. על המסך שלו תופיע המילה FASTBOOT.", true);
            return Room(vendor, version.ImageSize);
        }
        // every part begins at a whole megabyte
        public static long Room(long vendor, long image) { const long mb = 1048576; return F25Flasher.Phone.NewerRoom - (vendor + mb - 1) / mb * mb - (image + mb - 1) / mb * mb; }
        public static bool Enough(long vendor, long image) { return vendor > 0 && Room(vendor, image) >= 0; }
        long Size(string part)
        {
            string s = Look.Var(phone, "partition-size:" + part).Trim(); if (s.StartsWith("0x")) s = s.Substring(2);
            long n; return long.TryParse(s, NumberStyles.HexNumber, CultureInfo.InvariantCulture, out n) ? n : 0;
        }

        static bool Good(Answer a) { return a.Ok && !a.Text.Contains("FAILED"); }

        // small files the program carries
        static string Piece(string name, string to)
        {
            using (Stream s = Assembly.GetExecutingAssembly().GetManifestResourceStream(name))
            using (GZipStream z = new GZipStream(s, CompressionMode.Decompress))
            using (FileStream f = new FileStream(to, FileMode.Create, FileAccess.Write)) z.CopyTo(f);
            return to;
        }
    }
}
