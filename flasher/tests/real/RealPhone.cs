// The computer's half (src/Back.cs) against a real Android, with Google's real adb: everything is kept, the phone is emptied, and it
// goes back. usage: RealPhone FOLDER_WITH_ADB SERIAL WORK_DIR     (it runs after phone.py, which leaves people, messages and files)
using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;

namespace F25Flasher
{
    static class Ui { public static string En(string s) { return s; } }      // the only word that the parts without a window take from it
    static class RealPhone
    {
        static int bad; static string serial;
        static void Is(string what, object got, object want) { bool ok = Equals(got, want); if (!ok) bad++; Console.WriteLine((ok ? "ok   " : "FAIL ") + what + (ok ? "" : ": \"" + got + "\" instead of \"" + want + "\"")); }
        static string Sh(string line) { return Cli.Adb(120, "-s", serial, "shell", line).Text.Trim(); }
        static string Told(List<Part> l) { return string.Join(" ", l.Where(x => x.Id != "settings").Select(x => x.Id + "=" + x.Count + (x.Folders != null ? "/" + x.Bytes : ""))); }

        static int Main(string[] a)
        {
            Tools.Fixed = Path.GetFullPath(a[0]); serial = a[1]; App.Folder = Path.GetFullPath(a[2]); Directory.CreateDirectory(App.Folder); App.StartLog();
            Console.WriteLine("Android " + Sh("getprop ro.build.version.release"));
            // the person of an account that phone.py leaves has no name yet
            string id = System.Text.RegularExpressions.Regex.Match(Sh("content query --uri content://com.android.contacts/raw_contacts --projection _id:account_type | grep com.google"), @"_id=(\d+)").Groups[1].Value;
            Sh("content insert --uri content://com.android.contacts/data --bind raw_contact_id:i:" + id + " --bind mimetype:s:vnd.android.cursor.item/name --bind data1:s:Someone");
            Sh("settings put system font_scale 1.15; settings put system screen_off_timeout 120000");
            Is("the key of this computer", System.Text.RegularExpressions.Regex.IsMatch(Back.Key(), "^[A-Za-z0-9+/=]{700} shop$"), true);
            Back.Step quiet = delegate { return true; }; DateTime t = DateTime.UtcNow;
            List<Part> all = Back.See(serial, quiet); string was = Told(all); Console.WriteLine("     " + was + ", " + (int)(DateTime.UtcNow - t).TotalSeconds + " s");
            Is("it sees people, messages, calls and files", all.Count(x => x.Count > 0 && x.On) >= 6, true);
            double most = 0; bool less = false; t = DateTime.UtcNow;
            Backup b = Back.Save(serial, "F25", all, delegate(double part, string text) { if (part < most - 1e-9) less = true; most = part; return true; });
            Console.WriteLine("     kept: " + b.Bytes + " bytes, " + (int)(DateTime.UtcNow - t).TotalSeconds + " s"); Is("the bar only grows", less, false); Is("nothing stays on the phone", Sh("ls /data/local/tmp | grep f25back; pm list packages | grep org.f25"), "");
            // like a phone that was erased
            Sh("settings put system font_scale 1.0; settings put system screen_off_timeout 60000");
            Sh("pm clear com.android.providers.contacts"); Sh("pm clear com.android.providers.telephony"); string db = "/data/user_de/0/com.android.providers.telephony/databases/mmssms.db";
            Sh("su 0 rm -f " + db + " " + db + "-journal " + db + "-wal " + db + "-shm"); Sh("su 0 kill $(pidof com.android.phone)"); Sh("sleep 8");
            Sh("cd /sdcard && for d in *; do [ \\\"$d\\\" = Android ] || rm -rf \\\"$d\\\"; done; rm -rf Android/media/com.whatsapp; sleep 5");
            string now = Told(Back.See(serial, quiet)); Is("the phone is empty", now, "");
            List<Backup> left = Back.Left(); Is("it is on this computer", left.Count == 1 && left[0].Names(false) == b.Names(false), true);
            most = 0; t = DateTime.UtcNow; Trouble no = Back.Put(serial, left[0], delegate(double part, string text) { if (part < most - 1e-9) less = true; most = part; return true; });
            Console.WriteLine("     back: " + (int)(DateTime.UtcNow - t).TotalSeconds + " s"); Is("the bar only grows here too", less, false);
            Is("everything went back", no == null ? "" : no.Title, "");
            // those of an account are now of the phone itself, until the account is there again
            was = was.Replace("contacts=400 google=1", "contacts=401");
            Is("the phone is as it was", Told(Back.See(serial, quiet)), was);
            Is("its settings too", Sh("settings get system font_scale; settings get system screen_off_timeout").Replace("\n", " "), "1.15 120000");
            foreach (Backup x in Back.Left()) Back.Forget(x); Is("and it is not on this computer any more", Back.Left().Count, 0);
            string log = File.ReadAllText(App.LogFile); Is("the report has nothing of a person", log.Contains("ישראל") || log.Contains("0500000") || log.Contains("example.com") || log.Contains("חשוב"), false);
            Console.WriteLine(string.Join("\n", log.Split('\n').Where(x => x.Contains("put ") || x.Contains("save ") || x.Contains("not back")).Select(x => "     " + x.Trim())));
            Console.WriteLine(bad + " failed"); return bad == 0 ? 0 : 1;
        }
    }
}
