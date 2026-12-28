// A phone in any state, the lock by itself, the full version of the maker, and the shop that manages phones.
using System;
using System.Collections.Generic;
using System.IO;
using System.IO.Compression;
using System.Linq;
using System.Windows.Controls;

namespace F25Flasher
{
    static partial class Tests
    {
        // what a phone shows over some time -> where it stands. "Mode*seconds", with how many times it began to start
        static string Stands(params string[] all)
        {
            Watch w = new Watch(); DateTime t = new DateTime(2026, 1, 1); Stage s = Stage.Waiting; int began = 0;
            foreach (string x in all)
            {
                string[] p = x.Split('*'); Phone n = new Phone { Mode = (Mode)Enum.Parse(typeof(Mode), p[0].Replace("Up", "")), Up = p[0].EndsWith("Up") };
                if (n.Mode == Mode.First) began++;
                for (int i = 0; i < int.Parse(p[1]); i++) { s = w.At(t, n, began); t = t.AddSeconds(1); }
            }
            return s.ToString();
        }

        const string Clean = "preloader=preloader.bin,super=super.img,boot_a=boot.img,logo=logo.bin,userdata=userdata.img", Off = "nvram,nvdata,proinfo,seccfg,frp,boot_b";
        static string MakeRom(string name, string platform, string project, string super, string writes = Clean, string not = Off)
        {
            string d = Path.Combine(work, "pc", "disk", "roms", name); App.Remove(d); Directory.CreateDirectory(d); int n = 0;
            string s = "############\n#  General Setting\n############\n- general: MTK_PLATFORM_CFG\n  info: \n    - config_version: V1.1.2\n      platform: " + platform + "\n      project: " + project + "\n      storage: EMMC\n      block_size: 0x20000\n############\n";
            Func<string, string, bool, string> part = delegate(string p, string f, bool on) { return "- partition_index: SYS" + n++ + "\n  partition_name: " + p + "\n  file_name: " + f + "\n  is_download: " + (on ? "true" : "false") + "\n  type: NORMAL_ROM\n  partition_size: 0x" + (p == "super" ? super : "100000") + "\n  region: EMMC_USER\n  operation_type: " + (on ? "UPDATE" : "PROTECTED") + "\n\n"; };
            foreach (string x in writes.Split(',')) { string[] p = x.Split('='); s += part(p[0], p[1], true); File.WriteAllBytes(Path.Combine(d, p[1]), p[0] == "super" ? Sparse(3, 0) : new byte[2000]); }
            foreach (string x in not.Split(',')) s += part(x, "NONE", false);
            File.WriteAllText(Path.Combine(d, platform + "_Android_scatter.txt"), s.Replace("\n", "\r\n")); return d;
        }
        static byte[] Sparse(int chunks, int less)
        {
            MemoryStream m = new MemoryStream(); BinaryWriter w = new BinaryWriter(m);
            w.Write(0xED26FF3A); w.Write((short)1); w.Write((short)0); w.Write((short)28); w.Write((short)12); w.Write(4096); w.Write(chunks); w.Write(chunks); w.Write(0);
            for (int i = 0; i < chunks; i++) { w.Write((ushort)0xCAC1); w.Write((short)0); w.Write(1); w.Write(12 + 4096); w.Write(new byte[4096]); }
            byte[] b = m.ToArray(); Array.Resize(ref b, b.Length - less); return b;
        }
        static string Sp { get { return Path.Combine(fake, "sp"); } }
        static void Plan(params string[] words) { File.WriteAllLines(Path.Combine(Sp, "sp.txt"), words); }

        static string Fix(string dir, out string seen, bool stops = false)
        {
            List<string> s = new List<string>(); bool touched = false; int at = -1; double last = 0; string r; DateTime end = DateTime.UtcNow.AddSeconds(3);
            try
            {
                Rom rom = Factory.Read(dir);
                Factory.Burn(rom, Sp, delegate { return stops && DateTime.UtcNow > end; }, delegate(int i, double part, string t) { if (i != at) { s.Add(i.ToString()); last = 0; } if (part < last - 0.001) s.Add("less"); at = i; last = part; }, delegate { touched = true; });
                r = "done";
            }
            catch (Trouble t) { r = t.Title; } catch (OperationCanceledException) { r = "stopped"; }
            seen = string.Join("", s); return r + (touched ? " (touched)" : "");
        }

        static void DoctorEngine()
        {
            // where it stands
            Is("nothing is connected yet", Stands("None*10"), "Waiting"); Is("and still nothing", Stands("None*40"), "Nothing");
            Is("it has just been switched on", Stands("None*5", "First*3", "None*10"), "Starting"); Is("and is up, without debugging", Stands("First*3", "None*15", "NoDebugging*5"), "Closed");
            Is("it was switched on and nothing came of it", Stands("First*3", "None*60"), "Nothing");
            Is("it begins again and again", Stands("First*3", "None*12", "First*3", "None*12", "First*3", "None*2"), "Loop");
            Is("only its chip answers, and stays", Stands("None*3", "Chip*8"), "Chip"); Is("only its chip answers, for a moment every time", Stands("Chip*2", "None*5", "Chip*2", "None*5"), "Chip");
            Is("a chip that answers once on the way", Stands("Chip*1", "First*3", "None*4"), "Starting"); Is("a long while after that it is nothing", Stands("Chip*2", "None*5", "Chip*2", "None*60"), "Nothing");
            Is("Windows puts the port in", Stands("NoPort*3"), "Starting"); Is("Windows has none", Stands("NoPort*12"), "NoPort");
            Is("Android starts", Stands("Android*60"), "Rising"); Is("Android does not get to its end", Stands("Android*320"), "Stuck"); Is("Android is up", Stands("Android*60", "AndroidUp*3"), "Runs");
            foreach (string[] x in new string[][] { new string[] { "Fastboot", "Bootloader" }, new string[] { "Fastbootd", "Middle" }, new string[] { "Recovery", "Recovery" }, new string[] { "Unauthorized", "Asks" }, new string[] { "NoDriver", "NoDriver" }, new string[] { "Many", "Many" } }) Is("a phone in " + x[0], Stands("None*4", x[0] + "*3"), x[1]);
            Is("a loop that ended in fastboot", Stands("First*3", "None*9", "First*3", "None*9", "First*3", "Fastboot*2"), "Bootloader");

            // the lock by itself
            Phone("mode=device", "props=" + NewPhone); Phone p = Look.Now(); Look.Details(p); string got; List<string> wants = new List<string>(); Flasher f = new Flasher(p, null); f.Wants = delegate(Need n) { wants.Add(n.ToString()); };
            try { f.Work(); got = "done"; } catch (Trouble t) { got = t.Title; }
            Is("only the lock", got + " " + f.WasOpen + " " + string.Join(",", wants), "done False VolumeUp,Nothing"); Is("and nothing else happens to it", string.Join(",", Calls), "adb reboot bootloader,fastboot flashing get_unlock_ability,fastboot flashing unlock,fastboot reboot");
            Phone("mode=fastboot", "locked=no"); p = Look.Now(); Look.Details(p); f = new Flasher(p, null); f.Work(); Is("one that is open is not asked", f.WasOpen + " " + string.Join(",", Calls), "True fastboot reboot");
            Phone("mode=device", "props=" + NewPhone, "allowed=no"); p = Look.Now(); Look.Details(p); Is("one that does not allow it", TroubleOf(delegate { new Flasher(p, null).Work(); }), "צריך להרשות את הפתיחה בטלפון");
            Phone("mode=device", "props=" + NewPhone, "product=k68v1_64"); p = Look.Now(); Look.Details(p); Is("another phone", TroubleOf(delegate { new Flasher(p, null).Work(); }), "הטלפון הזה הוא לא F25"); Yes("is not unlocked", !string.Join(",", Calls).Contains("unlock"), "");

            // which folder is a version of the maker
            string f25 = MakeRom("F25 v2.0.7/image", "MT6768", "AGN_4313R_RD_MX12832_69U", "200000000"), f21 = MakeRom("ישן/F21 v1.0.8", "MT6761", "k61v1_64_bsp", "100000000"), red = MakeRom("F21 v3.0.2/image", "MT6761", "AGN_3224WPA_F21PRO_C3BW_MV3224_P0_V02", "e0000000");
            Rom r = Factory.Read(Path.GetDirectoryName(f25)); Is("the F25, found one folder deeper", r.Model.Id + " " + r.Title + " " + (r.Size > 12000), "f25 F25 v2.0.7 True");
            Is("the F21", Factory.Read(f21).Model.Id, "f21"); Is("the F21 with the red socket", Factory.Read(red).Model.Id, "f21-red");
            Is("one of them is not taken for the other", TroubleOf(delegate { Factory.Choose(red, Model.F21); }), "הגרסה הזאת היא של Qin F21 Pro, שקע אדום"); Is("nor this way", TroubleOf(delegate { Factory.Choose(f21, Model.Red); }), "הגרסה הזאת היא של Qin F21 Pro");
            Is("another phone with that chip", TroubleOf(delegate { Factory.Read(MakeRom("x", "MT6761", "k61v1_64_bsp", "c0000000")); }), "הגרסה הזאת היא של טלפון אחר"); Is("another chip", TroubleOf(delegate { Factory.Read(MakeRom("x", "MT6833", "k61v1_64_bsp", "100000000")); }), "הגרסה הזאת היא של טלפון אחר");
            foreach (string x in new string[] { "nvram", "nvdata", "proinfo", "seccfg", "frp", "protect1" }) Is("a copy of one phone, with its " + x, TroubleOf(delegate { Factory.Read(MakeRom("x", "MT6768", "AGN_4313R_RD_MX12832_69U", "200000000", Clean + "," + x + "=" + x + ".bin", "boot_b")); }), "זה גיבוי של טלפון אחד, ולא גרסת יצרן");
            string bare = Path.Combine(work, "pc", "disk", "roms", "bare"); Directory.CreateDirectory(bare); File.WriteAllText(Path.Combine(bare, "boot_a.bin"), "x"); Is("a folder of something else", TroubleOf(delegate { Factory.Read(bare); }), "זו לא תיקייה של גרסת יצרן");
            File.WriteAllText(Path.Combine(bare, "nvdata.bin"), "x"); Is("a copy of a phone without that file", TroubleOf(delegate { Factory.Read(bare); }), "זה גיבוי של טלפון אחד, ולא גרסת יצרן");
            Is("a folder with two versions", TroubleOf(delegate { Factory.Read(Path.Combine(work, "pc", "disk", "roms")); }), "יש כאן יותר מגרסה אחת");
            string half = MakeRom("half", "MT6768", "AGN_4313R_RD_MX12832_69U", "200000000"); File.Delete(Path.Combine(half, "logo.bin")); Is("a file is missing", TroubleOf(delegate { Factory.Read(half); }), "חסרים קבצים בגרסה");
            File.WriteAllBytes(Path.Combine(half, "logo-verified.bin"), new byte[10]); Is("its signed twin will do", Factory.Read(half).Model.Id, "f25"); File.WriteAllBytes(Path.Combine(half, "super.img"), Sparse(3, 100)); Is("half a file", TroubleOf(delegate { Factory.Read(half); }), "הקובץ super.img לא שלם");

            // the tool of the maker
            Is("no tool yet", Factory.Tool(null), null); Is("a folder without it", TroubleOf(delegate { Factory.ChooseTool(bare); }), "זו לא התיקייה של SP Flash Tool"); Is("the folder above it", Factory.ChooseTool(fake), Sp); Is("it is remembered", Factory.Tool(null), Sp);
            string near = Path.Combine(work, "pc", "disk", "roms", "SP_Flash_Tool_v5"); Directory.CreateDirectory(near); foreach (string x in Directory.GetFiles(Sp)) File.Copy(x, Path.Combine(near, Path.GetFileName(x))); Store.Keep("sptool", ""); Is("one that lies near the version is found", Factory.Tool(Factory.Read(f25)), near); App.Remove(near); Store.Keep("sptool", "");

            // writing it
            string seen; Phone("mode=none"); Plan("nobody", "nobody", "ok"); Is("it waits for the phone, and writes", Fix(f21, out seen), "done (touched)"); Is("step after step", seen, "0123");
            string call = Calls.Last(); Yes("only its parts, and never the numbers of the phone", call.Contains(" -c download ") && call.Contains("MT6761_Android_scatter.txt") && !call.Contains("format"), call); Is("asked again until the phone came", Calls.Length, 3);
            Plan("other"); Is("a phone with other parts", Fix(f21, out seen), "הגרסה לא מתאימה לטלפון הזה"); Plan("locked"); Is("a phone its maker locked", Fix(f25, out seen), "היצרן נעל את הטלפון הזה לצריבה כזאת"); Is("nothing goes around that", Calls.Length, 5);
            Plan("unsigned"); Is("files of somebody else", Fix(f25, out seen), "הטלפון לא קיבל את הקבצים (touched)"); Plan("cut"); Is("the cable", Fix(f25, out seen), "הצריבה של גרסת היצרן נקטעה (touched)");
            Plan("nobody", "nobody", "nobody", "nobody", "nobody", "nobody", "nobody", "nobody", "nobody", "nobody", "nobody", "nobody"); Is("somebody stops it", Fix(f25, out seen, true), "stopped"); Plan();
            Yes("the report names what the tool said", File.ReadAllText(App.LogFile).Contains("STATUS_SEC_IMG_HASH_VFY_FAIL") && !File.ReadAllText(App.LogFile).Contains("PMT for part_"), "");

            // one that the seller put on the internet
            Is("nothing is published for the F21", Factory.Published(Model.F21), null); App.Sources = new string[] { web + "none/", web + "23/" }; Values v = Factory.Published(Model.F25); Yes("a version for the F25", v != null, "");
            r = Factory.Fetch(Model.F25, v, delegate { return true; }); Is("it is brought, and ready", r.Model.Id + " " + Factory.Here(Model.F25).Title + " " + Factory.Downloaded(Model.F25), "f25 F25 v2 True"); Is("the tool of the maker comes with it", Factory.Tool(r), Path.Combine(App.Folder, "factory", "f25", "SP_Flash_Tool")); Is("with nothing of another phone", Directory.GetFiles(Path.Combine(App.Folder, "factory"), "*", SearchOption.AllDirectories).Length, 7); Store.Keep("sptool", "");
            Is("nothing is left of the packed file", Directory.GetFiles(Path.Combine(App.Folder, "factory")).Length, 0);
            Yes("the button that removes it is only for that one", Factory.Brought(r), ""); Factory.Drop(Model.F25); Is("and it can go", Factory.Here(Model.F25), null); Yes("a folder of the seller has no such button", !Factory.Brought(Factory.Choose(f25, Model.F25)), ""); Factory.Drop(Model.F25); Yes("but never a folder of the seller", File.Exists(Path.Combine(f25, "boot.img")) && Factory.Here(Model.F25) != null, "");

            // the shop that manages phones, from the seller's program of KosherPlay
            Is("no program of KosherPlay, no shop", Pack.All().Count, 0); Directory.CreateDirectory(Pack.Installer); string jar = Path.Combine(Pack.Installer, "composeApp-jvm-1.jar");
            Action<string, string> made = delegate(string file, string inside) { App.Remove(file); using (ZipArchive z = ZipFile.Open(file, ZipArchiveMode.Create)) { z.CreateEntry("a/b.txt"); if (inside != null) z.CreateEntryFromFile(Sample(inside), "composeResources/k.generated.resources/files/kosherplay.apk"); } };
            made(jar, "siddur.apk"); Pack.FromInstaller(); Is("another app is not taken for it", Pack.All().Count, 0);
            made(jar, "shop.apk"); Pack.FromInstaller(); Is("the shop comes from it, for its own edition", string.Join(",", Pack.All().Select(x => x.Package + " " + x.Version + " " + x.Editions)), "com.shapsplus.kmarket 7.9 6");
            Pack.For(Pack.All()[0], Pack.Both); Is("and only for that one", Pack.All()[0].Editions, "6"); string tar = Path.Combine(work, "shop.tar"); Pack.Write(tar); Yes("the phone is told so", System.Text.Encoding.ASCII.GetString(File.ReadAllBytes(tar), 512, 200).Contains("\n6 com.shapsplus.kmarket "), "");
            File.Delete(jar); made(Path.Combine(Pack.Installer, "composeApp-jvm-22.jar"), "shop-new.apk"); Pack.FromInstaller(); Is("a newer one takes its place", Pack.All()[0].Version, "8.0");
            Pack.Drop(Pack.All()[0]); Pack.FromInstaller(); Is("one that was removed does not come back by itself", Pack.All().Count, 0); Is("a damaged program is no trouble", TroubleOf(delegate { Store.Keep("shop", ""); foreach (string x in Directory.GetFiles(Pack.Installer)) File.WriteAllText(x, "no zip"); Pack.FromInstaller(); }), "");
        }

        // the same, pressed in the window
        static void NoPhone() { Phone("mode=none"); Pump(1500); }
        static void StateWindow()
        {
            shot = 120; string starts = Path.Combine(fake, "starts.txt"), usb = Path.Combine(fake, "usb.txt"); App.Sources = new string[] { web + "23/" }; Open();
            Says("צריך להוריד פעם אחת", 30); Shot("repair-first"); Press("doctor"); Says("מחברים את הטלפון למחשב"); Shot("doctor-waiting");
            File.WriteAllText(usb, "NoDebugging"); Says("ועוד לא מדבר עם המחשב"); Shot("doctor-closed");
            File.WriteAllText(usb, "Chip"); Says("תוכנת ההפעלה של הטלפון חסרה או פגומה", 20); Shot("doctor-chip"); File.WriteAllText(usb, "NoPort"); Says("אין חיבור לתוכנת ההפעלה", 20); Shot("doctor-port"); File.Delete(usb);
            Phone("mode=device", "battery=71", "props=" + NewPhone); Says("הטלפון עולה עכשיו"); Shot("doctor-rising"); Phone("mode=device", "battery=71", "props=" + NewPhone + ";sys.boot_completed=1"); Says("Qin F25 דולק ועובד"); Says("סוללה 71%"); Shot("doctor-runs");
            NoPhone(); Phone("mode=fastboot", "product=k61v1_64_bsp", F21Super, F21Keys); Says("Qin F21 Pro במצב צריבה"); Says("נעול בידי היצרן"); Shot("doctor-fastboot"); NoPhone(); Phone("mode=fastboot", "product=AGN_3224WPA_F21PRO_C3BW_MV3224_P0_V02"); Says("עם שקע אדום במצב צריבה"); Says("לפתוח מכאן"); Shot("doctor-red"); Yes("ours is not offered to it", Find("ours") == null, "");
            NoPhone(); Phone("mode=fastboot", "locked=no", "product=AGN_3224WPA_F21PRO_C3BW_MV3224_P0_V02"); Says("עם שקע אדום במצב צריבה"); Says("פתוח לצריבה"); Shot("doctor-red-open"); Yes("to an open one it is", Find("ours") != null, "");
            NoPhone(); Phone("mode=fastboot", "product=k68v1_64"); Says("טלפון לא מוכר במצב צריבה"); Yes("nothing is written to another phone", Find("ours") == null && Find("maker") == null, ""); Shot("doctor-other"); NoPhone(); Phone("mode=fastbootd", "locked=no"); Says("צריבה קודמת נקטעה באמצע"); Phone("mode=none");
            // again and again
            for (int i = 0; i < 3; i++) { File.WriteAllText(starts, ""); Pump(250); File.Delete(starts); Pump(250); }
            Says("מתחיל ונופל, שוב ושוב", 20); Shot("doctor-loop"); Press("catch"); Says("מחכה לרגע שבו הטלפון מתעורר"); Shot("doctor-catch"); File.WriteAllText(starts, ""); Yes("it is caught at its next start", Until(delegate { return !File.Exists(starts); }, 10), ""); Phone("mode=fastboot", "locked=no"); Says("Qin F25 במצב צריבה"); Says("פתוח לצריבה");
            w.Close();
        }

        static void RepairWindow()
        {
            shot = 150; string after = Path.Combine(fake, "after.txt"); App.Sources = new string[] { web + "23/" };
            string rom = MakeRom("F25 v2.0.7/image", "MT6768", "AGN_4313R_RD_MX12832_69U", "200000000"), old = MakeRom("F21 v1.0.8", "MT6761", "k61v1_64_bsp", "100000000"), copy = MakeRom("copy", "MT6761", "k61v1_64_bsp", "100000000", Clean + ",nvram=nvram.bin", "boot_b"); Open();
            // the version of the maker
            Says("צריך להוריד פעם אחת", 30); NoPhone(); Press("doctor"); Says("מחברים את הטלפון למחשב"); Press("maker"); Says("תיקון עם גרסת היצרן"); Says("עוד לא במחשב"); Shot("maker-published"); Press("model-f21"); Says("הפס שבפנים לא אדום"); Says("עוד אין כאן גרסה של היצרן ל־Qin F21 Pro"); Shot("maker-none");
            w.UseRom(copy); Says("זה גיבוי של טלפון אחד"); Shot("maker-copy"); Press("back"); w.UseRom(rom); Says("הגרסה הזאת היא של Qin F25"); Press("back"); w.UseRom(old); Says("נמצאת במחשב, שלמה, ומתאימה"); Says("צריך גם את SP Flash Tool"); Shot("maker-no-tool"); Yes("not without the tool", !Find("next").IsEnabled, "");
            w.UseSp(fake); Until(delegate { Control n = Find("next"); return n != null && n.IsEnabled; }, 10); Shot("maker-ready"); Press("next"); Says("בדקתי את הפס שבשקע הטעינה"); Yes("not before all three", !Find("go").IsEnabled, ""); Press("agree-1"); Press("agree-2"); Press("agree-3"); Shot("maker-agree");
            Plan("slow"); File.WriteAllLines(after, new string[] { "mode=fastboot", "locked=no", "slot=b", "product=k61v1_64_bsp", F21Super, F21Keys, F21Parts }); Press("go"); Says("מחברים אותו כבוי למחשב"); Shot("maker-wait"); Says("לא מנתקים את הכבל", 20); Pump(900); Shot("maker-writing");
            Says("הטלפון חזר לגרסת היצרן", 60); Says("הטלפון פתוח לצריבה"); Shot("maker-done"); Yes("back to the first half", Calls.Contains("fastboot set_active a"), string.Join(",", Calls));
            Press("ours"); Says("צריבת Qin F21 Pro", 30); Is("it goes on with the F21", Kind.Now, Kind.F21); Press("download"); Says("הטלפון נמצא", 40); Says("במצב צריבה"); NoPhone(); Press("look-again"); Press("back"); w.Close();
        }

        // a phone that is locked, one that does not work, and a version from the internet
        static void RepairMore()
        {
            shot = 170; string after = Path.Combine(fake, "after.txt"); App.Sources = new string[] { web + "23/" }; NoPhone(); Store.Keep("phone", "f21"); Kind.Now = Kind.F21;
            Factory.Choose(MakeRom("F21 v1.0.8", "MT6761", "k61v1_64_bsp", "100000000"), Model.F21); Factory.UseTool(Sp); Open();
            File.WriteAllLines(after, new string[] { "mode=fastboot", "product=k61v1_64_bsp", F21Super, F21Keys, F21Parts }); Press("doctor"); Press("maker"); Press("next"); foreach (string x in new string[] { "agree-1", "agree-2", "agree-3", "go" }) Press(x);
            Says("הטלפון חזר לגרסת היצרן", 60); Says("הטלפון עולה עכשיו עם גרסת היצרן"); Shot("maker-done-locked"); Yes("a locked one goes on by itself", Calls.Contains("fastboot reboot"), string.Join(",", Calls)); File.Delete(after); Press("home");
            Plan("cut"); Press("doctor"); Press("maker"); Press("next"); foreach (string x in new string[] { "agree-1", "agree-2", "agree-3", "go" }) Press(x); Says("הצריבה של גרסת היצרן נקטעה", 30); Says("אפשר לחזור על זה כמה פעמים שצריך"); Shot("maker-cut"); Yes("the window may be closed", Find("again") != null, ""); Press("other-rom");
            // from the internet, and away again
            Press("model-f25"); Says("עוד לא במחשב"); Press("rom-download"); Says("נמצאת במחשב, שלמה", 40); Shot("maker-downloaded"); Press("rom-drop"); Says("ואפשר להוריד אותה שוב"); Press("drop-yes"); Says("עוד לא במחשב"); Press("back"); Press("back");

            w.Close();
        }

        static void UnlockWindow()
        {
            shot = 180; App.Sources = new string[] { web + "23/" }; NoPhone(); Open(); Says("צריך להוריד פעם אחת", 30); Press("phone-f21"); Says("צריבת Qin F21 Pro");
            Press("phone-f25"); Says("צריבת Qin F25"); Press("unlock"); Says("רק פתיחת הנעילה של היצרן"); Shot("unlock-connect"); Phone("mode=device", "battery=83", "press=2500", "props=" + NewPhone); Says("בודקים שאפשר לפתוח את הנעילה"); Shot("unlock-found"); Press("next"); Says("הפתיחה מוחקת את כל מה שיש בטלפון"); Yes("not before both", !Find("go").IsEnabled, ""); Press("agree-1"); Press("agree-2"); Shot("unlock-agree");
            Press("go"); Says("לוחצים פעם אחת על כפתור הגברת העוצמה"); Shot("unlock-press"); Says("הנעילה של היצרן נפתחה", 30); Shot("unlock-done"); Yes("no version was written", !string.Join(",", Calls).Contains("flash "), string.Join(",", Calls)); Is("it is not counted as a flashed phone", Store.Settings["flashed"], "");
            Phone("mode=fastboot", "locked=no"); Press("another"); Says("הטלפון הזה כבר פתוח", 20); Shot("unlock-was-open"); Press("ours"); Says("צריך להוריד פעם אחת", 20);
            w.Close(); Yes("it closes", !w.IsVisible, "");
        }
    }
}
