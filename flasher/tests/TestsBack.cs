// What was on the phone is kept on this computer while the phone is flashed, and goes back to it: with everything that can go wrong
using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;

namespace F25Flasher
{
    static partial class Tests
    {
        static readonly string LongName = "Movies/" + new string('ש', 40) + "/" + new string('b', 60) + ".mp4";

        // a phone of somebody: people, messages, pictures
        static void Fill(params string[] lines)
        {
            Phone(new string[] { "mode=device", "props=" + NewPhone }.Concat(lines).ToArray());
            foreach (string x in new string[] { "sd", "rows", "tmp" }) App.Remove(Path.Combine(fake, x));
            Random r = new Random(4);
            foreach (string x in new string[] { "DCIM/Camera/IMG 1.jpg=300000", "DCIM/Camera/תמונה.jpg=5", "Pictures/empty.png=0", LongName + "=70000", "Documents/מסמך.pdf=512", "התיקייה שלי/a.txt=1024", "Android/media/com.whatsapp/msgstore.db=40000", "Android/data/x/y=5" })
            {
                string f = Path.Combine(fake, "sd", x.Split('=')[0].Replace('/', '\\')); byte[] b = new byte[int.Parse(x.Split('=')[1])]; r.NextBytes(b); Directory.CreateDirectory(Path.GetDirectoryName(f)); File.WriteAllBytes(f, b);
            }
            Directory.CreateDirectory(Path.Combine(fake, "rows"));
            File.WriteAllLines(Path.Combine(fake, "rows", "contacts"), new string[] { "{\"a\":\"ישראל\"}", "{\"a\":\"0501234567\"}", "{\"a\":\"3\"}" }); File.WriteAllLines(Path.Combine(fake, "rows", "google"), new string[] { "{\"g\":1}" });
            File.WriteAllLines(Path.Combine(fake, "rows", "sms"), Enumerable.Range(0, 50).Select(x => "{\"s\":" + x + "}")); File.WriteAllLines(Path.Combine(fake, "rows", "calls"), new string[] { "{\"c\":1}" });
            File.WriteAllLines(Path.Combine(fake, "set.txt"), new string[] { "system font_scale=1.3", "system screen_off_timeout=60000", "secure android_id=abc", "secure ui_night_mode=2", "global device_name=somebody" });
        }
        static string Holds(string where)          // everything that is in it, as one word for each
        {
            string d = Path.Combine(fake, "sd"); if (!Directory.Exists(d)) return "";
            return string.Join("\n", Directory.GetFiles(d, "*", SearchOption.AllDirectories).Where(x => where == "" || !x.Contains("Android\\data")).Select(x => x.Substring(d.Length) + " " + App.Hash(x, null)).OrderBy(x => x, StringComparer.Ordinal));
        }
        static string Rows(string k) { string f = Path.Combine(fake, "rows", k); return File.Exists(f) ? string.Join("\n", File.ReadAllLines(f)) : ""; }
        static int Kept { get { return Directory.Exists(Back.Home) ? Directory.GetDirectories(Back.Home).Length : 0; } }

        static Flasher last;
        static string Keeping(bool erase, List<Part> keep, Backup kept, Func<Flasher, int, double, bool> look = null)
        {
            Phone p = Look.Now(); Look.Details(p); List<string> s = new List<string>(); int at = -1; bool stop = false;
            Flasher f = last = new Flasher(p, Version(), erase, delegate { return stop; }, keep, kept);
            f.Say = delegate(int i, double part, string t) { if (i != at) s.Add(i.ToString()); at = i; if (look != null && !look(f, i, part)) stop = true; };
            string r; try { f.Work(); r = f.NotBack == null ? "done" : "done, but: " + f.NotBack.Title; } catch (Trouble t) { r = t.Title + (f.Touched ? " (touched)" : ""); } catch (OperationCanceledException) { r = "stopped"; }
            return r + " " + string.Join("", s);
        }
        static List<Part> See() { return Back.See(Look.Now().Serial, delegate { return true; }); }

        static void Things()
        {
            Fill(); App.Remove(Back.Home); string was = Holds("x"), people = Rows("contacts"), letters = Rows("sms");
            List<Part> all = See();
            Is("what is on the phone", string.Join(" ", all.Select(x => x.Id + "=" + x.Count + (x.Folders != null ? "/" + x.Bytes : ""))), "contacts=3 google=1 sms=50 calls=1 pictures=4/370005 files=2/1536 whatsapp=1/40000 settings=3");
            Is("a folder of its own comes with the documents", string.Join(" ", all.Find(x => x.Id == "files").Folders.OrderBy(x => x, StringComparer.Ordinal)), "Documents התיקייה שלי");
            Is("nothing stays on the phone when it is only looked at and then kept", Keeping(true, all, null), "done 0123456789");
            Is("the files are back, all the same", Holds("x"), was); Is("the people too, with those of the account", Rows("contacts"), people + "\n{\"g\":1}"); Is("and the messages", Rows("sms"), letters);
            Is("the settings that mean the same", string.Join(" ", File.ReadAllLines(Path.Combine(fake, "set.txt"))), "system font_scale=1.3 system screen_off_timeout=60000 secure ui_night_mode=2");
            Is("the phone lets nobody in any more", Phones("back"), "over"); Is("and nothing stays here", Kept, 0); Yes("nor on the phone", !Directory.Exists(Path.Combine(fake, "tmp")), "");
            string[] c = Calls; Yes("they are kept before anything changes", Array.FindLastIndex(c, x => x.Contains("exec-out") || x.Contains("pull")) < Array.IndexOf(c, "adb reboot bootloader"), string.Join("\n", c));

            // only some of it
            Fill(); all = See(); foreach (Part x in all) x.On = x.Id == "contacts" || x.Id == "pictures";
            Is("only what was ticked", Keeping(true, all.FindAll(x => x.On), null), "done 0123456789"); Is("no messages then", Rows("sms"), ""); Is("nor documents", Directory.Exists(Path.Combine(fake, "sd", "Documents")), false);
            // nothing, and an update
            Fill(); Is("nothing to keep", Keeping(true, null, null), "done 1234567"); Is("then no computer is let in", Phones("key"), "0");
            Fill("locked=no"); Is("an update has nothing to keep", Keeping(false, all, null), "done 12567"); Is("the phone still has it", Holds("x"), was);
            // a phone that gives no calls
            Fill("hides=calls"); all = See(); Is("a phone that does not give its calls", all.Find(x => x.Id == "calls").Count + " " + all.Find(x => x.Id == "calls").On, "-1 False"); Is("keeps the rest", Keeping(true, all, null), "done 0123456789"); Is("back", Holds("x"), was);

        }

        static void Things2()
        {
            Fill(); App.Remove(Back.Home); string was = Holds("x"), letters = Rows("sms"); List<Part> all;
            // trouble while it is kept: nothing on the phone was changed
            foreach (string[] x in new string[][] { new string[] { "cutsave=200000", "החיבור לטלפון נקטע 0" }, new string[] { "unread=IMG 1", "חלק מהקבצים לא נקראו 0" } })
            {
                Fill(x[0]); all = See(); Is("trouble while it is kept: " + x[0], Keeping(true, all, null), x[1]);
                Yes("then nothing is erased", !string.Join("\n", Calls).Contains("fastboot") && Holds("x") == was, string.Join(",", Calls)); Is("and no half of it stays here", Kept, 0);
            }
            Fill(); all = See(); Is("somebody stops it", Keeping(true, all, null, delegate(Flasher f, int i, double part) { return !(i == 0 && part > 0.3); }), "stopped 0"); Is("no half of it stays here", Kept, 0); Is("the phone still has it", Holds("x"), was);

            // the cable, while the system is written: it is all here, and goes back after the next time
            Fill("cut=5"); all = See(); Is("the cable, while the system is written", Keeping(true, all, null), "החיבור לטלפון נקטע (touched) 0123456"); Is("it is on this computer", Kept, 1); Is("and not on the phone", Holds("x"), "");
            Backup b = Back.Of("F25TEST00001"); Is("it is known whose it is", b == null ? "" : b.Phone + " " + b.Parts.Count, "F25 8"); Is("nobody else's", Back.Of("OTHER"), null);
            Set("mode", "fastbootd"); Is("the next time it goes back", Keeping(true, null, b), "done 12456789"); Is("all of it", Holds("x"), was); Is("the messages too", Rows("sms"), letters); Is("and is not here any more", Kept, 0);

            Discreet();
        }

        static void Things3()
        {
            Fill(); App.Remove(Back.Home); string was = Holds("x"), letters = Rows("sms"); List<Part> all;
            // the phone does not come back by itself
            bool pressed = false; Fill("comes=no"); all = See(); Is("somebody does not wait for the phone", Keeping(true, all, null, delegate(Flasher f, int i, double part) { if (i == 8 && !pressed) f.Later = pressed = true; return true; }), "done, but: מה שנשמר עוד לא חזר לטלפון 012345678"); Is("it is still here", Kept, 1);
            Set("mode", "device"); Set("back", "ready"); last.Later = false; last.GiveBack(); Is("and goes back later", (last.NotBack == null) + " " + Kept + " " + (Holds("x") == was), "True 0 True");
            Fill("comes=no"); all = See(); Keeping(true, all, null, delegate(Flasher f, int i, double part) { if (i == 8) { Set("mode", "device"); Set("back", "over"); } return true; }); Is("somebody at the phone went on without it", last.NotBack == null ? "" : last.NotBack.Title, "בטלפון בחרו להמשיך בלי לחכות"); Is("it is here", Kept, 1); Back.Forget(Back.Left()[0]);
            Discreet();
        }

        static void Things4()
        {
            Fill(); App.Remove(Back.Home); string was = Holds("x"), letters = Rows("sms"); List<Part> all; Backup b;
            // the cable, while it goes back; and a kind that does not go back whole
            Fill("cutput=200000"); all = See(); Is("the cable, while it goes back", Keeping(true, all, null).StartsWith("done, but: "), true); Is("it is still here", Kept, 1); Yes("half of it was there", Holds("x") != was && Rows("sms") == letters, "");
            Set("mode", "device"); last.GiveBack(); Is("the second time all of it", (last.NotBack == null) + " " + Kept + " " + (Holds("x") == was) + " " + (Rows("sms") == letters), "True 0 True True");
            Fill("badput=sms"); all = See(); Is("a kind that is not taken", Keeping(true, all, null), "done, but: לא הכול חזר: הודעות SMS 0123456789"); b = Back.Of("F25TEST00001"); Is("only that one is left to do", b == null ? "" : b.Names(true), "הודעות SMS"); Is("the rest is there", Holds("x"), was);
            last.GiveUp(); Is("the phone goes on without it", Phones("back"), "over"); Is("it stays here", Kept, 1); Back.Forget(b); Is("until it is deleted", Kept, 0);
            Discreet();
        }

        static void Discreet()
        {
            string log = File.ReadAllText(App.LogFile); foreach (string x in new string[] { "ישראל", "0501234567", "תמונה", "IMG 1", "התיקייה שלי", "F25TEST00001", "somebody" }) Yes("the report does not have " + x, !log.Contains(x), "");
        }
    }
}
